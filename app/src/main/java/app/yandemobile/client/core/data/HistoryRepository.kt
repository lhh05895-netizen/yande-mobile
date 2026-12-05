package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.HistoryDao
import app.yandemobile.client.core.database.entity.HistoryEntity
import app.yandemobile.client.core.model.ImageUrls
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.Rating
import app.yandemobile.client.core.util.Mappers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Recently viewed posts.
 *
 * Records every post the detail screen lands on. Revisiting an existing post refreshes its
 * timestamp rather than adding a row, so the table is bounded by distinct posts and then
 * trimmed to [MAX_ENTRIES] after each write.
 */
class HistoryRepository(
    private val dao: HistoryDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    fun observeRecent(): Flow<List<Post>> =
        dao.observeRecent(MAX_ENTRIES).map { rows -> rows.map { it.toPost() } }

    suspend fun record(post: Post) = withContext(ioDispatcher) {
        dao.record(post.toEntity(System.currentTimeMillis()))
        // Trim in the same call as the insert: history only grows when something is viewed,
        // so this is the one moment the table can exceed the cap.
        dao.trimTo(MAX_ENTRIES)
    }

    suspend fun remove(postId: Long) = withContext(ioDispatcher) {
        dao.delete(postId)
    }

    suspend fun clear() = withContext(ioDispatcher) {
        dao.clear()
    }

    private fun Post.toEntity(viewedAt: Long) = HistoryEntity(
        postId = id,
        previewUrl = urls.preview,
        sampleUrl = urls.sample,
        jpegUrl = urls.jpeg,
        originalUrl = urls.original,
        width = width,
        height = height,
        rating = rating.apiValue,
        score = score,
        tags = tags.joinToString(" "),
        fileExtension = fileExtension,
        source = source,
        md5 = md5,
        author = author,
        createdAt = createdAt,
        viewedAt = viewedAt,
    )

    private fun HistoryEntity.toPost() = Post(
        id = postId,
        tags = Mappers.parseTags(tags),
        rating = Rating.fromApiValue(rating),
        score = score,
        width = width,
        height = height,
        // Not persisted: the size only appears on the detail screen, and history rows are
        // a shortcut rather than an offline copy.
        fileSize = 0L,
        fileExtension = fileExtension,
        source = source,
        md5 = md5,
        author = author,
        createdAt = createdAt,
        hasChildren = false,
        parentId = null,
        urls = ImageUrls(
            preview = previewUrl,
            sample = sampleUrl,
            jpeg = jpegUrl,
            original = originalUrl,
        ),
    )

    companion object {
        /**
         * Cap on stored rows.
         *
         * Large enough to be a useful trail, small enough that the table (and its
         * thumbnails' URLs) stays trivial next to the favourites table.
         */
        const val MAX_ENTRIES = 300
    }
}
