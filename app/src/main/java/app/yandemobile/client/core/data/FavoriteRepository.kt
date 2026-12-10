package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.FavoriteDao
import app.yandemobile.client.core.database.dao.FavoriteFolderDao
import app.yandemobile.client.core.database.dao.FolderCount
import app.yandemobile.client.core.database.entity.FavoriteEntity
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.FavoriteMappers.toFavoriteEntity
import app.yandemobile.client.core.util.FavoriteMappers.toPost
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.withContext

/** A favourite together with the folder it is filed under. */
data class FolderedFavorite(
    val post: Post,
    val folderId: Long,
)

/** A folder as the UI sees it, with the default folder folded in. */
data class FavoriteFolder(
    val id: Long,
    val name: String,
    val count: Int,
) {
    val isDefault: Boolean get() = id == FavoriteFolderEntity.DEFAULT_FOLDER_ID
}

/**
 * Local favourites. Deliberately independent of the network: a favourited post stays
 * visible even when yande.re is unreachable or the post was deleted server side.
 *
 * Folders are a grouping, not a containment: every favourite belongs to exactly one, and
 * the built-in "全部收藏" folder is not a real row — it is folder id 0, which is also where
 * everything that has never been filed lives.
 */
class FavoriteRepository(
    private val dao: FavoriteDao,
    private val folderDao: FavoriteFolderDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    fun observeFavorites(): Flow<List<Post>> =
        observeFolderedFavorites().map { rows ->
            // Reuse the Post objects the foldered mapping already built. Room emits a fresh
            // List of entities on every table change, so mapping twice would double the
            // per-emission cost for no gain.
            rows.map { it.post }
        }

    /**
     * Favourites paired with their folder.
     *
     * The plain [observeFavorites] drops the folder column, which the grid needs in order to
     * show only the selected folder without a second query per row.
     */
    fun observeFolderedFavorites(): Flow<List<FolderedFavorite>> = mappedFavorites

    /**
     * Every favourite, mapped once per row rather than once per emission.
     *
     * `observeAll` re-emits the whole table on any change, and the table has no cap, so a
     * plain `map { rows -> rows.map { it.toPost() } }` would rebuild every Post (tag split,
     * Rating and URL object allocation) on each save, un-favourite or folder move. At a few
     * thousand favourites that is thousands of throwaway objects per toggle, all of it on
     * the collector's thread.
     *
     * The cache is keyed by post id and keyed on the row itself, so a changed row still
     * produces a new Post while every untouched row is reused. `runningFold` carries the
     * previous cache into each emission, which is the only way to hold a snapshot across
     * emissions without a mutable field shared between collectors — that would leak one
     * screen's cache into another's live list.
     */
    private val mappedFavorites: Flow<List<FolderedFavorite>> =
        dao.observeAll()
            .runningFold(emptyMap<Long, MappedFavorite>()) { cache, entities ->
                entities.associate { entity ->
                    val mapped = cache[entity.postId]
                    if (mapped != null && mapped.entity == entity) {
                        entity.postId to mapped
                    } else {
                        entity.postId to MappedFavorite(
                            entity = entity,
                            favorite = FolderedFavorite(
                                post = entity.toPost(),
                                folderId = entity.folderId,
                            ),
                        )
                    }
                }
            }
            // The rows come out in savedAt order, which is the order the grid expects.
            .map { cache -> cache.values.map { it.favorite } }
            // Re-reads that changed nothing must not produce a new list: it would invalidate
            // every consumer of the favourites grid for no reason.
            .distinctUntilChanged()

    /** One cached conversion; the entity is kept so a changed row is detected by equality. */
    private class MappedFavorite(
        val entity: FavoriteEntity,
        val favorite: FolderedFavorite,
    )

    fun observeIsFavorite(postId: Long): Flow<Boolean> = dao.observeIsFavorite(postId)

    /**
     * Just the ids of favourited posts.
     *
     * The grid needs to know "is this one favourited" for every visible tile, and mapping
     * whole Post objects for that would throw away the tag parse on each emission.
     */
    fun observeFavoriteIds(): Flow<Set<Long>> = dao.observeIds().map { it.toSet() }

    /**
     * Folder tabs, with the default folder synthesised in front.
     *
     * The default folder is created here rather than stored so it cannot be renamed,
     * deleted, or end up with zero rows and disappear from the tab strip.
     */
    fun observeFolders(): Flow<List<FavoriteFolder>> =
        combine(folderDao.observeAll(), folderDao.observeCounts()) { folders, counts ->
            // Explicit types: combine's lambda parameters are both lists, and letting them
            // be inferred is how the wrong one ends up read as the folder list.
            val folderRows: List<FavoriteFolderEntity> = folders
            val countRows: List<FolderCount> = counts

            val byFolder = countRows.associate { it.folderId to it.count }
            val total = countRows.sumOf { it.count }

            buildList {
                add(
                    FavoriteFolder(
                        id = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
                        // Plain "全部收藏": the count really is every favourite, and the name
                        // says exactly that. This bucket is also where an unfiled save lands,
                        // but the picker sheet already spells that out underneath the row, so
                        // the title does not need to carry it.
                        name = FavoriteFolderEntity.DEFAULT_DISPLAY_NAME,
                        count = total,
                    )
                )
                folderRows.forEach { folder ->
                    add(
                        FavoriteFolder(
                            id = folder.id,
                            name = folder.name,
                            count = byFolder[folder.id] ?: 0,
                        )
                    )
                }
            }
        }

    /** @return the new state: true when the post is now favourited. */
    suspend fun toggle(post: Post): Result<Boolean> = withContext(ioDispatcher) {
        runCatching {
            val currentlyFavorite = dao.isFavorite(post.id)
            if (currentlyFavorite) {
                dao.delete(post.id)
                false
            } else {
                dao.insert(post.toFavoriteEntity(savedAt = System.currentTimeMillis()))
                true
            }
        }
    }

    /**
     * Writes a favourite without ever removing an existing one.
     *
     * The building block [FavoriteDownloadGate] uses: a save request must be idempotent, so
     * a picker that re-files something already saved cannot un-favourite it. The existence
     * check is skipped by the caller when it already knows, so this is the plain insert.
     */
    suspend fun insertIfAbsent(post: Post): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            if (!dao.isFavorite(post.id)) {
                dao.insert(post.toFavoriteEntity(savedAt = System.currentTimeMillis()))
            }
        }
    }

    /** Deletes a favourite by id. Removing one is always allowed, whatever the download state. */
    suspend fun remove(postId: Long): Result<Unit> = withContext(ioDispatcher) {
        runCatching { dao.delete(postId) }
    }

    suspend fun moveToFolder(postId: Long, folderId: Long): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                // No-op when it is already there, so tapping the current folder twice does
                // not churn the row.
                if (dao.folderOf(postId) != folderId) {
                    dao.moveToFolder(postId, folderId)
                }
            }
        }

    suspend fun createFolder(name: String): Result<Long> = withContext(ioDispatcher) {
        runCatching {
            val trimmed = name.trim()
            require(trimmed.isNotEmpty()) { "文件夹名称不能为空" }
            folderDao.insert(
                FavoriteFolderEntity(
                    name = trimmed,
                    createdAt = System.currentTimeMillis(),
                )
            )
        }
    }

    suspend fun renameFolder(id: Long, name: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val trimmed = name.trim()
            require(trimmed.isNotEmpty()) { "文件夹名称不能为空" }
            folderDao.rename(id, trimmed)
        }
    }

    /** Deletes a folder and re-files its contents into the default folder. */
    suspend fun deleteFolder(id: Long): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            require(id != FavoriteFolderEntity.DEFAULT_FOLDER_ID) { "默认收藏夹不能删除" }
            folderDao.deleteAndRelease(id)
        }
    }
}
