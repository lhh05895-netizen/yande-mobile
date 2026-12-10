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

        /**
         * Display name of the built-in folder.
         *
         * Plain "全部收藏": this bucket counts every favourite, and that is what the name
         * says. No "（未分类）" suffix - it described a second role the user did not ask to
         * be told about, and read as a separate category sitting next to the real folders.
         *
         * Lives here rather than inline at the one call site so the favourites screen, the
         * picker sheet and any future copy stay identical.
         */
        const val DEFAULT_DISPLAY_NAME = "全部收藏"
    }
}
