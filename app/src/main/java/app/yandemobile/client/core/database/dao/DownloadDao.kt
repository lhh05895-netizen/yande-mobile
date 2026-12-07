package app.yandemobile.client.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadFlag
import app.yandemobile.client.core.database.entity.DownloadStatus
import kotlinx.coroutines.flow.Flow

/**
 * Downloads, keyed by post id.
 *
 * A post is downloaded at most once; its collection is a filing decision on that row, not a
 * second copy. So writes address the row by `postId` alone, and "is this downloaded" is a
 * single lookup rather than one per collection.
 */
@Dao
interface DownloadDao {

    /** Newest first, observed so the download screen reacts the moment a row changes. */
    @Query("SELECT * FROM downloads ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    /**
     * Just the two columns a grid's quick-action badge is drawn from.
     *
     * Every browsing grid (gallery, ranking, history, favourites) observes the downloads
     * table only to answer "is this post downloaded, and is it still running". Reading the
     * whole row for that made each progress write - the queue emits roughly twenty per file -
     * rebuild every Entity and re-map the whole table in four separate screens.
     *
     * Selecting only `postId` and `status` means a progress tick produces a result set that
     * is byte-for-byte identical to the previous one, so `distinctUntilChanged` upstream
     * drops it and no grid recomposes. Rows are still ordered like [observeAll] so the maps
     * built from either agree.
     *
     * The downloads screen deliberately keeps [observeAll]: it shows progress bars and error
     * text, so it genuinely needs the full row.
     */
    @Query("SELECT postId, status FROM downloads ORDER BY savedAt DESC")
    fun observeFlags(): Flow<List<DownloadFlag>>

    /**
     * Every row, read once.
     *
     * Used by the gallery reconcile pass, which needs a snapshot rather than a
     * subscription: it runs on screen entry, and a live flow would re-probe every file each
     * time a row changed — including the changes the pass itself makes.
     */
    @Query("SELECT * FROM downloads ORDER BY savedAt DESC")
    suspend fun getAll(): List<DownloadEntity>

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

    /**
     * Status of one post, observed.
     *
     * The detail screen needs this rather than a one-shot read: removing the record on the
     * downloads screen has to put the pager's button back to "not downloaded" without the
     * user swiping away and back. Null means no row at all, which the caller treats as
     * never downloaded.
     */
    @Query("SELECT status FROM downloads WHERE postId = :postId")
    fun observeStatusOf(postId: Long): Flow<String?>

    @Query("SELECT status FROM downloads WHERE postId = :postId")
    suspend fun statusOf(postId: Long): String?

    /** Which collection a downloaded post is filed under; null when it is not downloaded. */
    @Query("SELECT collectionId FROM downloads WHERE postId = :postId")
    suspend fun collectionOf(postId: Long): Long?

    /** REPLACE so re-downloading a post refreshes its row instead of failing. */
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

    /**
     * Re-files a download into another collection.
     *
     * The file is not moved: the row records where the bytes already are, and the gallery
     * folder was decided when they were written. Moving it would mean rewriting a MediaStore
     * row, which is a much larger operation than the user asked for.
     */
    @Query("UPDATE downloads SET collectionId = :collectionId WHERE postId = :postId")
    suspend fun moveToCollection(postId: Long, collectionId: Long)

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
