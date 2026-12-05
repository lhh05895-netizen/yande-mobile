package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.DownloadDao
import app.yandemobile.client.core.database.entity.DownloadEntity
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
 */
class DownloadQueue(
    private val dao: DownloadDao,
    private val downloader: ImageDownloader,
    private val scope: CoroutineScope,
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
        data class Finished(val postId: Long, val fileName: String) : Event
        data class Failed(val postId: Long, val message: String) : Event
        data class Cancelled(val postId: Long) : Event
    }

    /**
     * Accepts a post into the queue.
     *
     * Re-enqueuing a post that is already pending, running or done is a no-op: the row is
     * keyed by post id, so a second tap would otherwise create a second job for the same file.
     *
     * @return false when the post is already queued or already downloaded.
     */
    suspend fun enqueue(post: Post): Boolean {
        val existing = dao.statusOf(post.id)
        if (existing != null) {
            val status = DownloadStatus.fromStorage(existing)
            // Failed and cancelled rows may be retried; anything else is already handled.
            if (status != DownloadStatus.FAILED && status != DownloadStatus.CANCELLED) {
                return false
            }
        }

        dao.insert(
            DownloadEntity(
                postId = post.id,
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
        start(post.id)
        return true
    }

    /** Cancels a queued or running download. Terminal rows are left alone. */
    fun cancel(postId: Long) {
        jobs.remove(postId)?.cancel()
        lastReported.remove(postId)
        scope.launch {
            val current = dao.statusOf(postId)?.let(DownloadStatus::fromStorage)
            if (current != null && !current.isTerminal) {
                dao.finish(
                    postId = postId,
                    status = DownloadStatus.CANCELLED,
                    progress = 0,
                    error = "已取消",
                )
                events.send(Event.Cancelled(postId))
            }
        }
    }

    /** Re-queues a failed or cancelled row. */
    suspend fun retry(postId: Long) {
        val current = dao.statusOf(postId)?.let(DownloadStatus::fromStorage) ?: return
        if (current != DownloadStatus.FAILED && current != DownloadStatus.CANCELLED) return

        dao.requeue(postId)
        start(postId)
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
            start(row.postId)
        }
    }

    private fun start(postId: Long) {
        if (jobs.containsKey(postId)) return

        jobs[postId] = scope.launch {
            permits.withPermit {
                runDownload(postId)
            }
        }
    }

    private suspend fun runDownload(postId: Long) {
        // The row is the source of truth: the Post object is not kept in memory between the
        // tap and the job running.
        val row = dao.pending().firstOrNull { it.postId == postId } ?: run {
            jobs.remove(postId)
            return
        }

        dao.finish(postId, DownloadStatus.RUNNING, progress = 0)

        val outcome = downloader.downloadWithProgress(
            url = row.sourceUrl,
            fileName = row.fileName,
        ) { percent ->
            // Throttled twice over: percentages are already deduplicated by the downloader,
            // and this only writes at 5% steps, so a file costs ~20 database writes instead
            // of one per buffer read. The write itself is launched because the callback is
            // not suspending.
            val last = lastReported[postId] ?: -PROGRESS_STEP
            if (percent - last >= PROGRESS_STEP || percent == 100) {
                lastReported[postId] = percent
                scope.launch { dao.updateProgress(postId, percent) }
            }
        }

        when (outcome) {
            is ImageDownloader.ProgressResult.Success -> {
                dao.finish(
                    postId = postId,
                    status = DownloadStatus.DONE,
                    progress = 100,
                    uri = outcome.uri,
                )
                events.send(Event.Finished(postId, outcome.displayName))
            }

            is ImageDownloader.ProgressResult.Failure -> {
                dao.finish(
                    postId = postId,
                    status = DownloadStatus.FAILED,
                    progress = 0,
                    error = outcome.message,
                )
                events.send(Event.Failed(postId, outcome.message))
            }

            ImageDownloader.ProgressResult.Cancelled -> {
                dao.finish(
                    postId = postId,
                    status = DownloadStatus.CANCELLED,
                    progress = 0,
                    error = "已取消",
                )
                events.send(Event.Cancelled(postId))
            }
        }

        lastReported.remove(postId)
        jobs.remove(postId)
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
