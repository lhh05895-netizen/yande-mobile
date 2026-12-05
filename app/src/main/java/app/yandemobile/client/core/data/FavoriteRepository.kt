package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.FavoriteDao
import app.yandemobile.client.core.database.dao.FavoriteFolderDao
import app.yandemobile.client.core.database.dao.FolderCount
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.FavoriteMappers.toFavoriteEntity
import app.yandemobile.client.core.util.FavoriteMappers.toPost
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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
        dao.observeAll().map { entities -> entities.map { it.toPost() } }

    /**
     * Favourites paired with their folder.
     *
     * The plain [observeFavorites] drops the folder column, which the grid needs in order to
     * show only the selected folder without a second query per row.
     */
    fun observeFolderedFavorites(): Flow<List<FolderedFavorite>> =
        dao.observeAll().map { entities ->
            entities.map { FolderedFavorite(post = it.toPost(), folderId = it.folderId) }
        }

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
                        name = "全部收藏",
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
