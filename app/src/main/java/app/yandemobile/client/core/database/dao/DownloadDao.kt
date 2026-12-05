package app.yandemobile.client.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    /** Newest first, observed so the download screen reacts the moment a row changes. */
    @Query("SELECT * FROM downloads ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    /** The queue's working set: anything not finished, in submission order. */
    @Query(
        """
        SELECT * FROM downloads
        WHERE status IN ('PENDING', 'RUNNING')
        ORDER BY savedAt ASC
        """
    )
    suspend fun pending(): List<DownloadEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM downloads WHERE postId = :postId)")
    suspend fun exists(postId: Long): Boolean

    @Query("SELECT status FROM downloads WHERE postId = :postId")
    suspend fun statusOf(postId: Long): String?

    /** REPLACE so re-downloading the same post refreshes its row instead of failing. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity)

    /**
     * Writes progress.
     *
     * Scoped to RUNNING rows so a late callback from a cancelled download cannot resurrect
     * it by writing a progress value over the terminal state.
     */
    @Query(
        """
        UPDATE downloads SET progress = :progress
        WHERE postId = :postId AND status = 'RUNNING'
        """
    )
    suspend fun updateProgress(postId: Long, progress: Int)

    @Query(
        """
        UPDATE downloads
        SET status = :status, errorMessage = :error, progress = :progress, uri = :uri
        WHERE postId = :postId
        """
    )
    suspend fun finish(
        postId: Long,
        status: DownloadStatus,
        progress: Int,
        uri: String = "",
        error: String? = null,
    )

    @Query(
        """
        UPDATE downloads SET status = 'PENDING', progress = 0, errorMessage = NULL
        WHERE postId = :postId
        """
    )
    suspend fun requeue(postId: Long)

    @Query("DELETE FROM downloads WHERE postId = :postId")
    suspend fun delete(postId: Long)
}
