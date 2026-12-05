package app.yandemobile.client.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteFolderDao {

    /** Oldest first, so the tab order is stable as folders are added. */
    @Query("SELECT * FROM favorite_folders ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<FavoriteFolderEntity>>

    /**
     * Counts per folder, including the default folder.
     *
     * Returned as a list of (folderId, count) because Room cannot map a map projection
     * directly; the caller turns it into a lookup.
     */
    @Query("SELECT folderId, COUNT(*) AS count FROM favorites GROUP BY folderId")
    fun observeCounts(): Flow<List<FolderCount>>

    @Insert
    suspend fun insert(folder: FavoriteFolderEntity): Long

    @Query("UPDATE favorite_folders SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    /**
     * Deletes a folder and re-files its contents into the default folder.
     *
     * Deleting the favourites themselves would be surprising: the user asked to remove a
     * grouping, not the items inside it.
     */
    @Transaction
    suspend fun deleteAndRelease(id: Long) {
        moveAllToDefault(id)
        deleteById(id)
    }

    @Query("UPDATE favorites SET folderId = 0 WHERE folderId = :id")
    suspend fun moveAllToDefault(id: Long)

    @Query("DELETE FROM favorite_folders WHERE id = :id")
    suspend fun deleteById(id: Long)
}

/** Projection for [FavoriteFolderDao.observeCounts]. */
data class FolderCount(val folderId: Long, val count: Int)
