package app.yandemobile.client.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadCollectionDao {

    /** Oldest first, so the picker order is stable as collections are added. */
    @Query("SELECT * FROM download_collections ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<DownloadCollectionEntity>>

    @Query("SELECT * FROM download_collections ORDER BY createdAt ASC")
    suspend fun all(): List<DownloadCollectionEntity>

    @Query("SELECT * FROM download_collections WHERE id = :id")
    suspend fun findById(id: Long): DownloadCollectionEntity?

    /** Used to keep [DownloadCollectionEntity.storageName] unique. */
    @Query("SELECT * FROM download_collections WHERE storageName = :storageName")
    suspend fun findByStorageName(storageName: String): DownloadCollectionEntity?

    /**
     * Finds the collection already writing into an explicit folder.
     *
     * Backs the collision check for user-picked directories. There is no unique index on
     * `folderPath` because the value can name a folder this app does not own, so the check
     * lives in the repository and this is only its lookup.
     */
    @Query("SELECT * FROM download_collections WHERE folderPath = :folderPath")
    suspend fun findByFolderPath(folderPath: String): DownloadCollectionEntity?

    /**
     * Downloads per collection.
     *
     * Returned as (id, count) pairs because Room cannot map a map projection directly; the
     * repository turns it into a lookup. Rows are counted regardless of status so the
     * picker still shows a collection that only holds an in-flight download.
     */
    @Query("SELECT collectionId, COUNT(*) AS count FROM downloads GROUP BY collectionId")
    fun observeCounts(): Flow<List<CollectionCount>>

    @Insert
    suspend fun insert(collection: DownloadCollectionEntity): Long

    @Query("UPDATE download_collections SET name = :name, storageName = :storageName WHERE id = :id")
    suspend fun rename(id: Long, name: String, storageName: String)

    /**
     * Deletes a collection and re-files its downloads into the default collection.
     *
     * The files themselves are left on disk. Removing a grouping is not the same request as
     * deleting the user's pictures, and a delete they did not ask for is unrecoverable —
     * the folder in the gallery stays, so re-downloading would also be pointless.
     *
     * The two statements run in one transaction because a partial failure would leave rows
     * pointing at a collection id that no longer exists, which renders as an empty screen
     * with no way back.
     */
    @Transaction
    suspend fun deleteAndRelease(id: Long) {
        moveAllToDefault(id)
        deleteById(id)
    }

    @Query("UPDATE downloads SET collectionId = 0 WHERE collectionId = :id")
    suspend fun moveAllToDefault(id: Long)

    @Query("DELETE FROM download_collections WHERE id = :id")
    suspend fun deleteById(id: Long)
}

/** Projection for [DownloadCollectionDao.observeCounts]. */
data class CollectionCount(val collectionId: Long, val count: Int)
