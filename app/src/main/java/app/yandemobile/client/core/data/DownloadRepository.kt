package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.DownloadDao
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadFlag
import app.yandemobile.client.core.database.entity.DownloadKey
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.DownloadedFileStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Read side of the downloads table plus the queue's control surface.
 *
 * The actual transfer lives in [DownloadQueue]; this class exists so the UI has one
 * dependency for "what have I downloaded" and "start/cancel/retry", without also holding a
 * reference to the downloader or the scheduler.
 */
class DownloadRepository(
    private val dao: DownloadDao,
    private val queue: DownloadQueue,
    private val files: DownloadedFileStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /**
     * Every download, newest first.
     *
     * There is no per-collection query: the default collection lists all of them and a
     * custom collection narrows that list in memory, exactly like favourites folders. One
     * observed flow keeps the badges, the list and the counts reading the same rows.
     *
     * Full rows, because the downloads screen draws progress and error text. The browsing
     * grids want [observeDownloadFlags] instead - reading whole rows for a two-bit badge was
     * the single most expensive subscription in the app.
     */
    fun observeDownloads(): Flow<List<DownloadEntity>> = dao.observeAll()

    /**
     * Just the (postId, status) pairs a browsing grid needs for its download badge.
     *
     * Four screens observe this instead of [observeDownloads]. The difference is not the
     * column count but *when it emits*: the queue writes progress about twenty times per
     * file, and a `SELECT *` re-emits the whole table on every one of those writes - so
     * every grid rebuilt a map of every download while nothing it displayed had changed.
     * A projection that omits `progress` produces an identical list on those ticks, and
     * `distinctUntilChanged` turns them into no emission at all.
     *
     * `distinctUntilChanged` needs the projected type to compare by value, which a data
     * class does; the list is small (one entry per downloaded post) so the comparison is
     * far cheaper than the re-map it prevents.
     */
    fun observeDownloadFlags(): Flow<List<DownloadFlag>> =
        dao.observeFlags().distinctUntilChanged()

    suspend fun isDownloaded(postId: Long): Boolean = withContext(ioDispatcher) {
        dao.statusOf(postId)?.let(DownloadStatus::fromStorage) == DownloadStatus.DONE
    }

    /**
     * One post's download status, observed.
     *
     * Emits null when there is no row, which is the state a post returns to after its
     * record is removed — that is what lets the detail screen's button fall back to idle
     * without a page change. Room re-runs the query on any write to the table, so a delete
     * on the downloads screen reaches a pager sitting on the same post.
     */
    fun observeStatus(postId: Long): Flow<DownloadStatus?> =
        dao.observeStatusOf(postId).map { raw -> raw?.let(DownloadStatus::fromStorage) }

    /** Collection a downloaded post is filed under; null when it is not downloaded. */
    suspend fun collectionOf(postId: Long): Long? = withContext(ioDispatcher) {
        dao.collectionOf(postId)
    }

    /**
     * @param collectionId which gallery album to write into.
     * @param quality which rendition to save; the caller reads it from settings.
     * @return false when the post is already queued or already downloaded.
     */
    suspend fun enqueue(
        post: Post,
        collectionId: Long = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
        quality: ImageQuality = ImageQuality.ORIGINAL,
    ): Boolean = queue.enqueue(post, collectionId, quality)

    fun cancel(key: DownloadKey) = queue.cancel(key)

    suspend fun retry(key: DownloadKey) = queue.retry(key)

    suspend fun nextEvent(): DownloadQueue.Event = queue.nextEvent()

    suspend fun resumePending() = queue.resumePending()

    /**
     * Re-files a download into another collection.
     *
     * Only the record moves; the file stays in the album it was written to. That is the same
     * contract favourites folders have, and moving bytes would mean rewriting a MediaStore
     * row for a change the user sees as a grouping anyway.
     */
    suspend fun moveToCollection(postId: Long, collectionId: Long) = withContext(ioDispatcher) {
        dao.moveToCollection(postId, collectionId)
    }

    /**
     * Deletes a download: the row **and** the image on the device.
     *
     * The two are removed together because a "delete download" that leaves the image in the
     * gallery is not a delete, it is a list edit — and the separate "remove from list"
     * affordance this replaces was the single most misread button on the screen.
     *
     * Ordering matters and is deliberate:
     * 1. A running transfer is cancelled first, so the queue cannot finish writing bytes
     *    for a file that is about to be deleted (or worse, resurrect the row we delete).
     * 2. The file is removed while the row still exists, because the row is what names the
     *    file. A row deleted first would orphan the image with no way to find it again.
     * 3. The row goes last, whatever the file delete reported: a row standing for bytes
     *    that are gone (or that we may not remove) is worse than no row at all.
     *
     * @return what happened to the file, so the caller can word its message honestly.
     */
    suspend fun deleteDownload(entity: DownloadEntity): DownloadedFileStore.DeleteOutcome =
        withContext(ioDispatcher) {
            if (!entity.downloadStatus.isTerminal) {
                queue.cancel(entity.key)
            }

            val outcome = files.delete(entity)
            dao.delete(entity.postId)
            outcome
        }

    /**
     * Drops rows whose file is no longer on the device.
     *
     * The other half of the two-way sync: an image deleted from the phone's gallery app
     * must stop appearing here. Android has no deletion callback, so this reconciles on
     * demand — called when the downloads screen opens, which is the only moment the
     * discrepancy is visible anyway.
     *
     * Only DONE rows are probed: pending, running, failed and cancelled rows never wrote a
     * file, so checking them would be work with a foregone conclusion.
     *
     * Favourites are deliberately left alone. The exclusive rule means a downloaded post is
     * usually not favourited anyway, and re-favouriting on the user's behalf would fabricate
     * a save they never made.
     *
     * @return how many stale rows were removed.
     */
    suspend fun reconcileWithDevice(): Int = withContext(ioDispatcher) {
        val done = dao.getAll().filter { it.downloadStatus == DownloadStatus.DONE }
        if (done.isEmpty()) return@withContext 0

        var removed = 0
        done.forEach { entity ->
            // A row already cleaned up by a concurrent delete answers "gone" and would be
            // counted twice; the delete is idempotent so only the count is at stake, and
            // it is checked against the row still existing.
            if (!files.isStillPresent(entity) && dao.exists(entity.postId)) {
                dao.delete(entity.postId)
                removed++
            }
        }
        removed
    }
}
