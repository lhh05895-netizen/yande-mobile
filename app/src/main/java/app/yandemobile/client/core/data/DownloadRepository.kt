package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.DownloadDao
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.core.model.Post
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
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

    /** Newest first. Observed so the screen reacts the moment a row changes. */
    fun observeDownloads(): Flow<List<DownloadEntity>> = dao.observeAll()

    suspend fun isDownloaded(postId: Long): Boolean = withContext(ioDispatcher) {
        val status = dao.statusOf(postId)?.let(DownloadStatus::fromStorage)
        status == DownloadStatus.DONE
    }

    /** @return false when the post is already queued or already downloaded. */
    suspend fun enqueue(post: Post): Boolean = queue.enqueue(post)

    fun cancel(postId: Long) = queue.cancel(postId)

    suspend fun retry(postId: Long) = queue.retry(postId)

    suspend fun nextEvent(): DownloadQueue.Event = queue.nextEvent()

    suspend fun resumePending() = queue.resumePending()

    /**
     * Removes the row.
     *
     * Only the local record is removed; the file in the gallery is left alone because
     * deleting user-visible media behind someone's back is more surprising than helpful.
     * A row that is still running is cancelled first so the queue does not write a stale
     * status back over the deleted row.
     */
    suspend fun removeRecord(postId: Long) = withContext(ioDispatcher) {
        val status = dao.statusOf(postId)?.let(DownloadStatus::fromStorage)
        if (status != null && !status.isTerminal) {
            queue.cancel(postId)
        }
        dao.delete(postId)
    }
}
