package app.yandemobile.client.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A user-created bucket that downloaded images are filed into.
 *
 * Each collection maps to a real sub-folder in the device gallery
 * (`Pictures/<storageName>/`), which is what makes it visible as an album to the user
 * rather than a grouping that only exists inside this app.
 *
 * The default collection is **not** a row here; it is represented by
 * [DownloadEntity.collectionId] being [DEFAULT_COLLECTION_ID]. Materialising it would make
 * it renameable and deletable, and renaming it would orphan every file already written to
 * `Pictures/Yande/` — the folder the app has always used. Keeping it virtual also means an
 * upgrade from a version without collections needs no backfill: everything is already 0.
 *
 * Two names are kept on purpose:
 * * [name] is exactly what the user typed and is the only thing the UI shows.
 * * [storageName] is that name reduced to something a filesystem accepts, and is the only
 *   thing written to disk. Keeping them apart means a collection called `壁纸/夏天` can
 *   still be renamed, listed and downloaded into without ever forming an invalid path.
 *
 * [folderPath] is a third, optional answer to "where do the bytes go": the user can point a
 * collection at a folder that already exists in their gallery (`Pictures/WeChat`,
 * `Pictures/Screenshots`) instead of letting the app derive one from the name. It is null on
 * every collection created before that existed, which is exactly the old behaviour — hence
 * [directoryUnderPictures] rather than reading either field directly.
 */
@Entity(
    tableName = "download_collections",
    indices = [Index(value = ["storageName"], unique = true)],
)
data class DownloadCollectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Raw user input; shown verbatim. */
    val name: String,
    /**
     * Sanitised directory name under `Pictures/`.
     *
     * Unique, because two collections sharing a directory would silently merge their files
     * in the gallery — the exact opposite of what naming them separately is for.
     */
    val storageName: String,
    val createdAt: Long,
    /**
     * Explicit directory under `Pictures/`, chosen from folders that already exist.
     *
     * Null means "not chosen": the app falls back to [storageName], which is the behaviour
     * every collection had before this column existed and the default for a collection the
     * user creates by name alone. Deliberately not unique at the database level — the value
     * can point at folders this app does not own — so the repository checks for collisions
     * instead; see `DownloadCollectionRepository.createCollection`.
     */
    val folderPath: String? = null,
) {
    /**
     * The directory downloads actually land in.
     *
     * The single place that decides "explicit choice or derived name", so nothing else has
     * to remember which of the two columns wins.
     */
    val directoryUnderPictures: String get() = folderPath ?: storageName

    companion object {
        /** Downloads filed here live in `Pictures/Yande`. */
        const val DEFAULT_COLLECTION_ID = 0L

        /**
         * Album name of the default collection.
         *
         * Unchanged from before collections existed, so an upgrade leaves every file the
         * user already downloaded sitting in the album they expect.
         */
        const val DEFAULT_STORAGE_NAME = "Yande"

        /**
         * Fallback shown in the UI for the virtual default collection.
         *
         * Named "全部下载" rather than "默认", which said nothing about what the bucket is
         * and actively misled: the row counts *every* download (it is the pooled view), so
         * "默认 · 137 张" read as "137 downloads are in the default collection" when the
         * number was the whole library. "全部下载" is what the row actually shows, and it
         * matches the favourites side, where the same bucket is called "全部收藏".
         *
         * The name is only ever displayed - [DEFAULT_STORAGE_NAME] is the on-disk album and
         * is deliberately untouched, so existing files stay where the user expects.
         */
        const val DEFAULT_DISPLAY_NAME = "全部下载"
    }
}
