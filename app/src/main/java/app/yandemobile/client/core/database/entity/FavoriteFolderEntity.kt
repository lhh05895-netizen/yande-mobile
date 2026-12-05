package app.yandemobile.client.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A user-created favourites folder.
 *
 * The default folder is not a row here; it is represented by
 * [FavoriteEntity.folderId] being [DEFAULT_FOLDER_ID]. Materialising it as a row would make
 * it renameable and deletable, and deleting it would orphan every favourite that has never
 * been filed.
 */
@Entity(tableName = "favorite_folders")
data class FavoriteFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
) {
    companion object {
        /** Favourites with this folder id are in the built-in "全部收藏" bucket. */
        const val DEFAULT_FOLDER_ID = 0L
    }
}
