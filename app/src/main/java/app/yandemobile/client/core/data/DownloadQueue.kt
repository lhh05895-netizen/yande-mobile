package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.DownloadDao
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadKey
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.ImageDownloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Serial-ish download queue.
 *
 * Why not WorkManager: these are short, user-initiated tasks the user waits for. WorkManager
 * would add a dependency and a DataStore round-trip per progress tick, and its durable
 * scheduling only pays off for work that must survive the process dying — which is the case
 * this queue intentionally does not optimise for. A plain in-memory queue keeps ordering,
 * cancellation and progress trivial.
 *
 * Concurrency is capped by [CONCURRENCY] so a burst of taps does not saturate the radio and
 * make every download slow. Cancellation is per-item: the job map holds each download's
 * coroutine, so cancelling one does not disturb the rest.
 *
 * **One download per post.** The collection in a [DownloadKey] decides which gallery album
 * the bytes land in; it does not make a second copy of the same image. Asking for a post
 * that is already queued or already downloaded is refused, exactly as re-favouriting
 * something is a no-op.
 */
class DownloadQueue(
    private val dao: DownloadDao,
    private val downloader: ImageDownloader,
    private val collections: DownloadCollectionRepository,
    private val scope: CoroutineScope,
    /**
     * Notified once a transfer has actually reached DONE.
     *
     * Held here rather than in each ViewModel because the queue is application-scoped and
     * outlives every screen: the exclusive rule says a finished download un-favourites the
     * post, and that has to happen even if the user navigated away while it ran. Wiring it
     * as a callback keeps this class free of any knowledge of what the hook does.
     */
    private val onDownloadSucceeded: suspend (postId: Long) -> Unit = {},
) {

    /** One slot per concurrent download; extra requests wait rather than pile up. */
    private val permits = Semaphore(CONCURRENCY)

    /** Live jobs, keyed by post id, so a cancel can target one download. */
    private val jobs = ConcurrentHashMap<Long, Job>()

    /** Last reported progress per post, used to throttle database writes. */
    private val lastReported = ConcurrentHashMap<Long, Int>()

    /** Terminal outcomes, so the screen that started a download can report it. */
    private val events = Channel<Event>(Channel.BUFFERED)

    sealed interface Event {
        data class Finished(val key: DownloadKey, val fileName: String) : Event
        data class Failed(val key: DownloadKey, val message: String) : Event
        data class Cancelled(val key: DownloadKey) : Event
    }

    /**
     * Accepts a post into the queue.
     *
     * @param collectionId which gallery album to write into. Ignored (as a destination) if
     *   the post is already downloaded — the row keeps its existing collection.
     * @return false when the post is already queued or already downloaded.
     */
    suspend fun enqueue(post: Post, collectionId: Long): Boolean {
        val existing = dao.statusOf(post.id)
        if (existing != null) {
            val status = DownloadStatus.fromStorage(existing)
            // Failed and cancelled rows may be retried; anything else is already handled.
            if (status != DownloadStatus.FAILED && status != DownloadStatus.CANCELLED) {
                return false
            }
        }

        val key = DownloadKey(post.id, collectionId)
        dao.insert(
            DownloadEntity(
                postId = post.id,
                collectionId = collectionId,
                fileName = ImageDownloader.fileNameFor(post.id, post.fileExtension),
                uri = "",
                previewUrl = post.urls.preview,
                sourceUrl = post.imageUrl(ImageQuality.ORIGINAL),
                width = post.width,
                height = post.height,
                savedAt = System.currentTimeMillis(),
                status = DownloadStatus.PENDING.name,
                progress = 0,
            )
        )

        // The row always records a download, but if the row is immediately started by
        // start() the state may already be RUNNING when the caller observes it.
        start(key)
        return true
    }

    /** Cancels a queued or running download. Terminal rows are left alone. */
    fun cancel(key: DownloadKey) {
        jobs.remove(key.postId)?.cancel()
        lastReported.remove(key.postId)
        scope.launch {
            val current = dao.statusOf(key.postId)?.let(DownloadStatus::fromStorage)
            if (current != null && !current.isTerminal) {
                dao.finish(
                    postId = key.postId,
                    status = DownloadStatus.CANCELLED,
                    progress = 0,
                    error = "已取消",
                )
                events.send(Event.Cancelled(key))
            }
        }
    }

    /** Re-queues a failed or cancelled row. */
    suspend fun retry(key: DownloadKey) {
        val current = dao.statusOf(key.postId)?.let(DownloadStatus::fromStorage) ?: return
        if (current != DownloadStatus.FAILED && current != DownloadStatus.CANCELLED) return

        dao.requeue(key.postId)
        start(key)
    }

    /** Suspends until one download reaches a terminal state. */
    suspend fun nextEvent(): Event = events.receive()

    /**
     * Re-adopts rows left behind by a previous process.
     *
     * A row still marked RUNNING has no job attached after a restart, so it would otherwise
     * sit in the queue forever. Marking it PENDING and starting it again is what a user
     * expects after the app was killed mid-download.
     */
    suspend fun resumePending() {
        dao.pending().forEach { row ->
            if (row.downloadStatus == DownloadStatus.RUNNING) {
                dao.requeue(row.postId)
            }
            start(row.key)
        }
    }

    private fun start(key: DownloadKey) {
        if (jobs.containsKey(key.postId)) return

        jobs[key.postId] = scope.launch {
            permits.withPermit {
                runDownload(key)
            }
        }
    }

    private suspend fun runDownload(key: DownloadKey) {
        // The row is the source of truth: the Post object is not kept in memory between the
        // tap and the job running.
        val row = dao.pending().firstOrNull { it.postId == key.postId } ?: run {
            jobs.remove(key.postId)
            return
        }

        dao.finish(key.postId, DownloadStatus.RUNNING, progress = 0)

        // Resolved at write time rather than stored on the row: a collection renamed between
        // enqueue and completion should file the bytes under its current name, and one that
        // was deleted should fall back to the default album instead of a folder nothing owns.
        val album = collections.storageNameOf(row.collectionId)

        val outcome = downloader.downloadWithProgress(
            url = row.sourceUrl,
            fileName = row.fileName,
            album = album,
        ) { percent ->
            // Throttled twice over: percentages are already deduplicated by the downloader,
            // and this only writes at 5% steps, so a file costs ~20 database writes instead
            // of one per buffer read. The write itself is launched because the callback is
            // not suspending.
            val last = lastReported[key.postId] ?: -PROGRESS_STEP
            if (percent - last >= PROGRESS_STEP || percent == 100) {
                lastReported[key.postId] = percent
                scope.launch { dao.updateProgress(key.postId, percent) }
            }
        }

        when (outcome) {
            is ImageDownloader.ProgressResult.Success -> {
                dao.finish(
                    postId = key.postId,
                    status = DownloadStatus.DONE,
                    progress = 100,
                    uri = outcome.uri,
                )
                // The row is DONE before this runs, so the hook can safely treat the post
                // as downloaded. It is called *after* the write and before the event, which
                // is the only ordering that satisfies both "cancel the favourite once the
                // file is on disk" and "never cancel it optimistically".
                onDownloadSucceeded(key.postId)
                events.send(Event.Finished(key, outcome.displayName))
            }

            is ImageDownloader.ProgressResult.Failure -> {
                dao.finish(
                    postId = key.postId,
                    status = DownloadStatus.FAILED,
                    progress = 0,
                    error = outcome.message,
                )
                events.send(Event.Failed(key, outcome.message))
            }

            ImageDownloader.ProgressResult.Cancelled -> {
                dao.finish(
                    postId = key.postId,
                    status = DownloadStatus.CANCELLED,
                    progress = 0,
                    error = "已取消",
                )
                events.send(Event.Cancelled(key))
            }
        }

        lastReported.remove(key.postId)
        jobs.remove(key.postId)
    }

    companion object {
        /**
         * Two at a time.
         *
         * One is needlessly slow when several images are queued; three or more makes each
         * individual download finish later without improving total throughput on a mobile
         * connection.
         */
        private const val CONCURRENCY = 2

        /** Report progress at 5% steps rather than per byte. */
        private const val PROGRESS_STEP = 5
    }
}
