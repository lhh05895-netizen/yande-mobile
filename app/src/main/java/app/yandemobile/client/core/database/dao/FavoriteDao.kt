package app.yandemobile.client.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.yandemobile.client.core.database.entity.FavoriteEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteDao {

    /** Newest favourite first, observed so the detail screen's heart stays in sync. */
    @Query("SELECT * FROM favorites ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT postId FROM favorites")
    fun observeIds(): Flow<List<Long>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE postId = :postId)")
    fun observeIsFavorite(postId: Long): Flow<Boolean>

    /** One-shot existence check, used by the toggle path. */
    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE postId = :postId)")
    suspend fun isFavorite(postId: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE postId = :postId")
    suspend fun delete(postId: Long)

    /**
     * Moves a favourite into another folder.
     *
     * A targeted UPDATE rather than a read-modify-write: re-inserting the row would lose
     * any concurrent change to the other columns and churn the whole record.
     */
    @Query("UPDATE favorites SET folderId = :folderId WHERE postId = :postId")
    suspend fun moveToFolder(postId: Long, folderId: Long)

    /** Reading the current folder lets the move action stay idempotent. */
    @Query("SELECT folderId FROM favorites WHERE postId = :postId")
    suspend fun folderOf(postId: Long): Long?

    /**
     * Removes every favourite whose post is also downloaded.
     *
     * A set-based DELETE driven by a subquery rather than a read-then-delete loop: the
     * cleanup runs when the user flips the exclusive switch, and both tables can hold
     * thousands of rows. Done as one statement it is also atomic with respect to anything
     * else observing the table.
     *
     * Only `favorites` is touched; the `downloads` rows and the files on disk are left
     * exactly as they were, which is what rule 3 of the mutual-exclusion spec requires.
     *
     * @return the number of rows deleted, so the caller can decide whether to show a prompt.
     */
    @Query("DELETE FROM favorites WHERE postId IN (SELECT postId FROM downloads)")
    suspend fun deleteDownloaded(): Int

    @Query("SELECT COUNT(*) FROM favorites")
    suspend fun count(): Int
}
