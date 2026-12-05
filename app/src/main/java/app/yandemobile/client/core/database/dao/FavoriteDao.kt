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
}
