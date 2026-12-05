package app.yandemobile.client.core.util

import app.yandemobile.client.core.database.entity.FavoriteEntity
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.ImageUrls
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.Rating

/**
 * Favourite rows are a flattened snapshot of a [Post]; these conversions keep the
 * denormalised column list in one place so adding a field does not mean touching the DAO,
 * the repository and the UI separately.
 */
object FavoriteMappers {

    fun Post.toFavoriteEntity(
        savedAt: Long,
        folderId: Long = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
    ): FavoriteEntity = FavoriteEntity(
        postId = id,
        previewUrl = urls.preview,
        sampleUrl = urls.sample,
        jpegUrl = urls.jpeg,
        originalUrl = urls.original,
        width = width,
        height = height,
        rating = rating.apiValue,
        score = score,
        // Tags are stored space separated; the empty string means "no tags", which parses
        // back to an empty list without a special case.
        tags = tags.joinToString(" "),
        fileExtension = fileExtension,
        source = source,
        md5 = md5,
        author = author,
        createdAt = createdAt,
        savedAt = savedAt,
        folderId = folderId,
    )

    fun FavoriteEntity.toPost(): Post = Post(
        id = postId,
        tags = if (tags.isBlank()) emptyList() else tags.split(' '),
        rating = Rating.fromApiValue(rating),
        score = score,
        width = width,
        height = height,
        // Not persisted: the size is only ever shown on the detail screen, and a
        // favourited post is offline anyway.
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
}
