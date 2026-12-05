package app.yandemobile.client.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.yandemobile.client.core.database.entity.HistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {

    /** Newest view first. */
    @Query("SELECT * FROM history ORDER BY viewedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntity>>

    /**
     * REPLACE so reopening a post refreshes its timestamp instead of inserting a duplicate.
     * The primary key is the post id, so the row count is bounded by distinct posts.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun record(entity: HistoryEntity)

    /**
     * Drops everything older than the [keep] most recent entries.
     *
     * Called after each insert rather than on a timer: history grows only when the user
     * views something, so trimming at the same moment costs one extra statement and keeps
     * the table permanently bounded without a background job.
     */
    @Query(
        """
        DELETE FROM history
        WHERE postId NOT IN (
            SELECT postId FROM history ORDER BY viewedAt DESC LIMIT :keep
        )
        """
    )
    suspend fun trimTo(keep: Int)

    @Query("DELETE FROM history WHERE postId = :postId")
    suspend fun delete(postId: Long)

    @Query("DELETE FROM history")
    suspend fun clear()
}
