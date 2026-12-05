package app.yandemobile.client.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A locally saved post.
 *
 * The image URLs and dimensions are denormalised on purpose: favourites must be viewable
 * offline and after the post disappears from the server feed, so the row stores everything
 * needed to render a thumbnail rather than just the id.
 *
 * There is no cap on this table, so the two read paths that touch every row are indexed:
 * the grid's `ORDER BY savedAt DESC` and the folder tabs' `GROUP BY folderId`. Without the
 * first, SQLite sorts the whole table on each emission; without the second, every folder
 * count is a full scan. Index size is a few tens of bytes per row, far cheaper than either.
 */
@Entity(
    tableName = "favorites",
    indices = [
        Index(value = ["savedAt"]),
        Index(value = ["folderId"]),
    ],
)
data class FavoriteEntity(
    @PrimaryKey val postId: Long,
    val previewUrl: String,
    val sampleUrl: String,
    val jpegUrl: String,
    val originalUrl: String,
    val width: Int,
    val height: Int,
    val rating: String,
    val score: Int,
    val tags: String,
    val fileExtension: String,
    val source: String?,
    val md5: String,
    val author: String,
    val createdAt: Long,
    /** When the user favourited it; used for newest-first ordering. */
    val savedAt: Long,
    /**
     * Which folder this favourite is filed under.
     *
     * [FavoriteFolderEntity.DEFAULT_FOLDER_ID] means "not in a custom folder", which is
     * what every pre-existing row migrates to. A single favourite lives in exactly one
     * folder — a many-to-many join table would be more flexible, but the extra query cost
     * buys nothing for a personal collection of this size.
     */
    val folderId: Long = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
)
