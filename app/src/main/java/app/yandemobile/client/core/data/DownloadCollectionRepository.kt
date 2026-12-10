package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.DownloadCollectionDao
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

/** A collection as the UI sees it, with the virtual default collection folded in. */
data class DownloadCollection(
    val id: Long,
    val name: String,
    /** Directory name under `Pictures/`; the default collection's is `Yande`. */
    val storageName: String,
    val count: Int,
    /**
     * Folder the user picked from their gallery, or null when the directory follows the
     * name. Kept separate from [storageName] so a rename does not silently relocate an
     * explicit choice.
     */
    val folderPath: String? = null,
) {
    val isDefault: Boolean get() = id == DownloadCollectionEntity.DEFAULT_COLLECTION_ID

    /**
     * Where a download filed here actually lands, under `Pictures/`.
     *
     * The UI shows this rather than [storageName] — a collection called "微信相册" pointing
     * at `Pictures/WeChat` has to say `WeChat`, otherwise the label describes a folder that
     * does not exist.
     */
    val directoryUnderPictures: String get() = folderPath ?: storageName
}

/**
 * Download collections: the buckets that decide which gallery album a file lands in.
 *
 * Mirrors [FavoriteRepository]'s folder handling on purpose — same virtual default, same
 * "delete the grouping, not the contents" rule — so the two behaviours do not have to be
 * learned twice.
 */
class DownloadCollectionRepository(
    private val dao: DownloadCollectionDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /**
     * Every collection, default first.
     *
     * The default is synthesised rather than stored, so it cannot be renamed or deleted and
     * cannot drift away from the `Pictures/Yande` folder its downloads already live in.
     */
    fun observeCollections(): Flow<List<DownloadCollection>> =
        combine(dao.observeAll(), dao.observeCounts()) { stored, counts ->
            val byId = counts.associateBy({ it.collectionId }, { it.count })
            // The default collection is the pooled view, so its count is every download
            // rather than only the unfiled ones — the same way "全部收藏" counts all
            // favourites instead of just the ones with no folder.
            val total = counts.sumOf { it.count }
            buildList(stored.size + 1) {
                add(
                    DownloadCollection(
                        id = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
                        name = DownloadCollectionEntity.DEFAULT_DISPLAY_NAME,
                        storageName = DownloadCollectionEntity.DEFAULT_STORAGE_NAME,
                        count = total,
                    )
                )
                stored.forEach { entity ->
                    add(
                        DownloadCollection(
                            id = entity.id,
                            name = entity.name,
                            storageName = entity.storageName,
                            count = byId[entity.id] ?: 0,
                            folderPath = entity.folderPath,
                        )
                    )
                }
            }
        }.distinctUntilChanged()

    /**
     * Directory name for a collection id, falling back to the default album.
     *
     * The queue calls this at write time instead of carrying the name on every row: a
     * collection renamed between enqueue and completion should file the file under its new
     * name, and a deleted one should not produce a path to a folder nothing owns.
     */
    suspend fun storageNameOf(id: Long): String = withContext(ioDispatcher) {
        if (id == DownloadCollectionEntity.DEFAULT_COLLECTION_ID) {
            DownloadCollectionEntity.DEFAULT_STORAGE_NAME
        } else {
            // The user-picked folder wins over the name-derived one. Reading `folderPath`
            // here is what makes an existing gallery folder the destination everywhere the
            // download path is decided, without any caller having to know the column exists.
            dao.findById(id)?.directoryUnderPictures ?: DownloadCollectionEntity.DEFAULT_STORAGE_NAME
        }
    }

    /**
     * Creates a collection.
     *
     * @param folderPath a folder under `Pictures/` that already exists, picked by the user.
     *   Null keeps the original behaviour: the directory follows the name.
     */
    suspend fun createCollection(
        name: String,
        folderPath: String? = null,
    ): Result<Long> = withContext(ioDispatcher) {
        val display = name.trim()
        if (display.isEmpty()) return@withContext Result.failure(CollectionError.EmptyName)
        if (display.length > MAX_NAME_LENGTH) {
            return@withContext Result.failure(CollectionError.NameTooLong)
        }

        val storage = sanitizeStorageName(display)
        // Checked against the sanitised form, because that is what actually collides on
        // disk: "壁纸/夏天" and "壁纸夏天" would otherwise become the same folder.
        if (dao.findByStorageName(storage) != null) {
            return@withContext Result.failure(CollectionError.AlreadyExists(storage))
        }

        // An explicit choice replaces the derived directory, so it is what has to be
        // checked for collisions. There is no unique index on the column — the value can
        // name a folder this app does not own — so the guard lives here.
        val explicit = folderPath?.let { sanitizeFolderPath(it) }
        if (explicit != null && dao.findByFolderPath(explicit) != null) {
            return@withContext Result.failure(CollectionError.FolderAlreadyUsed(explicit))
        }

        runCatching {
            dao.insert(
                DownloadCollectionEntity(
                    name = display,
                    storageName = storage,
                    createdAt = System.currentTimeMillis(),
                    folderPath = explicit,
                )
            )
        }.recoverCatching { error ->
            // The unique index is the real guard; the check above is only to give a nicer
            // message. A racing insert surfaces here.
            throw CollectionError.AlreadyExists(storage).apply { initCause(error) }
        }
    }

    suspend fun renameCollection(id: Long, name: String): Result<Unit> = withContext(ioDispatcher) {
        if (id == DownloadCollectionEntity.DEFAULT_COLLECTION_ID) {
            return@withContext Result.failure(CollectionError.DefaultIsFixed)
        }

        val display = name.trim()
        if (display.isEmpty()) return@withContext Result.failure(CollectionError.EmptyName)
        if (display.length > MAX_NAME_LENGTH) {
            return@withContext Result.failure(CollectionError.NameTooLong)
        }

        if (dao.findById(id) == null) {
            return@withContext Result.failure(CollectionError.NotFound)
        }

        val storage = sanitizeStorageName(display)
        val owner = dao.findByStorageName(storage)
        if (owner != null && owner.id != id) {
            // A different collection already owns this storage name.
            return@withContext Result.failure(CollectionError.AlreadyExists(storage))
        }

        runCatching { dao.rename(id, display, storage) }
            .map { }

        // The old folder is intentionally left on disk if the name changed. Moving files
        // would mean rewriting MediaStore rows, and a half-finished move is worse than a
        // folder the user can still open. New downloads simply go to the new name.
    }

    suspend fun deleteCollection(id: Long): Result<Unit> = withContext(ioDispatcher) {
        if (id == DownloadCollectionEntity.DEFAULT_COLLECTION_ID) {
            return@withContext Result.failure(CollectionError.DefaultIsFixed)
        }
        if (dao.findById(id) == null) {
            return@withContext Result.failure(CollectionError.NotFound)
        }
        runCatching { dao.deleteAndRelease(id) }
    }

    /**
     * Records only; the files stay in the gallery.
     *
     * Scoped to the downloads table, so it belongs to the download DAO rather than here —
     * this class owns collections, not the rows filed into them.
     */
    suspend fun clearCollection(deleteRecords: suspend (Long) -> Unit, id: Long) =
        withContext(ioDispatcher) { deleteRecords(id) }

    /** Reference data for the pickers; does not include counts. */
    suspend fun collectionsOnce(): List<DownloadCollection> = withContext(ioDispatcher) {
        listOf(
            DownloadCollection(
                id = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
                name = DownloadCollectionEntity.DEFAULT_DISPLAY_NAME,
                storageName = DownloadCollectionEntity.DEFAULT_STORAGE_NAME,
                count = 0,
            )
        ) + dao.all().map { entity ->
            DownloadCollection(
                id = entity.id,
                name = entity.name,
                storageName = entity.storageName,
                count = 0,
                folderPath = entity.folderPath,
            )
        }
    }

    companion object {
        private const val MAX_NAME_LENGTH = 40

        /**
         * Reserved on Windows/macOS and illegal in a path segment everywhere else, plus the
         * characters that would let a name escape its folder.
         */
        private val ILLEGAL = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

        /**
         * Reduces a display name to something safe as a single path segment.
         *
         * Chinese, emoji and spaces all survive — `Pictures/壁纸/` is a perfectly valid
         * directory. Only characters that would break the path are dropped, and the result
         * is never empty because a blank name would resolve to the Pictures root and merge
         * the collection's files into it.
         */
        fun sanitizeStorageName(raw: String): String {
            val cleaned = raw
                .map { if (it in ILLEGAL || it.isISOControl()) ' ' else it }
                .joinToString("")
                .trim()
                // Trailing dots and spaces are stripped by some filesystems, which would
                // make the folder we create differ from the one we later look for.
                .trimEnd('.', ' ')
                .replace(WHITESPACE_RUN, " ")
                .take(MAX_NAME_LENGTH)

            return cleaned.ifBlank { "Collection" }
        }

        /**
         * Validates a folder name the user picked from their gallery.
         *
         * Stricter than [sanitizeStorageName] on purpose: that one *rewrites* input because
         * the name is the user's own text, but a picked folder is a directory that already
         * exists. Rewriting it would point the collection at a folder that does not exist,
         * so anything that is not a plain single path segment is rejected outright and the
         * UI simply does not offer it.
         *
         * Rejects separators and `..` so a picker value can never escape `Pictures/`, and
         * the characters no Android filesystem accepts. Returns null for unusable input.
         */
        fun sanitizeFolderPath(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_NAME_LENGTH) return null
            if (trimmed == "." || trimmed == "..") return null
            if (trimmed.any { it == '/' || it == '\\' || it in ILLEGAL || it.isISOControl() }) {
                return null
            }
            return trimmed
        }

        private val WHITESPACE_RUN = Regex("\\s+")
    }
}

@Suppress("SerializableClassMustImplementReadResolve", "ExceptionRaisedInUnexpectedLocation")
sealed class CollectionError(message: String) : Exception(message) {
    /** Stateless failures; `object` so callers can compare identity cheaply. */
    data object EmptyName : CollectionError("名称不能为空")
    data object NameTooLong : CollectionError("名称过长")
    data object DefaultIsFixed : CollectionError("「全部下载」是汇总视图，不能修改或删除")
    data object NotFound : CollectionError("集合不存在")
    data class AlreadyExists(val storageName: String) :
        CollectionError("已存在同名集合「$storageName」")

    /**
     * A picked gallery folder is already the destination of another collection.
     *
     * Refused rather than allowed: two collections writing into one directory would merge
     * their files in the album — the exact outcome naming them separately is meant to avoid
     * — and there would be no way to tell which download came from which collection.
     */
    data class FolderAlreadyUsed(val folderPath: String) :
        CollectionError("该文件夹已被其他集合使用「$folderPath」")
}
