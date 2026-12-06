package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.DownloadDao
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadKey
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.core.model.Post
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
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
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /**
     * Every download, newest first.
     *
     * There is no per-collection query: the default collection lists all of them and a
     * custom collection narrows that list in memory, exactly like favourites folders. One
     * observed flow keeps the badges, the list and the counts reading the same rows.
     */
    fun observeDownloads(): Flow<List<DownloadEntity>> = dao.observeAll()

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
     * @return false when the post is already queued or already downloaded.
     */
    suspend fun enqueue(
        post: Post,
        collectionId: Long = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
    ): Boolean = queue.enqueue(post, collectionId)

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
     * Removes the row.
     *
     * Only the local record is removed; the file in the gallery is left alone because
     * deleting user-visible media behind someone's back is more surprising than helpful.
     * A row that is still running is cancelled first so the queue does not write a stale
     * status back over the deleted row.
     */
    suspend fun removeRecord(key: DownloadKey) = withContext(ioDispatcher) {
        val status = dao.statusOf(key.postId)?.let(DownloadStatus::fromStorage)
        if (status != null && !status.isTerminal) {
            queue.cancel(key)
        }
        dao.delete(key.postId)
    }
}
