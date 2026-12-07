package app.yandemobile.client.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Lifecycle of a download row. */
enum class DownloadStatus {
    /** Accepted into the queue, not started. */
    PENDING,
    RUNNING,
    DONE,
    FAILED,
    /** Cancelled by the user; kept so the row can show why it stopped. */
    CANCELLED,
    ;

    val isTerminal: Boolean get() = this == DONE || this == FAILED || this == CANCELLED

    companion object {
        fun fromStorage(raw: String): DownloadStatus =
            entries.firstOrNull { it.name == raw } ?: FAILED
    }
}

/**
 * One download, from queue to finished file.
 *
 * Why a table instead of querying MediaStore: after API 29 the gallery is a shared pool.
 * Re-reading it cannot reliably tell "images this app wrote" from "images the user put
 * there", and on API 33+ it needs a media-read permission the user may refuse. Recording
 * the row ourselves at write time keeps the list accurate and permission-free.
 *
 * **Keyed by [postId] alone.** A post is downloaded once; whether it is filed under a
 * collection is metadata on that one row, not a second copy. Downloading the same image
 * twice is therefore rejected, exactly like re-favouriting is a no-op — and a collection
 * behaves like a favourites folder: a way to group what you already have, not a separate
 * library. This mirrors [FavoriteEntity.folderId] on purpose so the two features can be
 * reasoned about the same way.
 *
 * Nothing caps this table, so every column that is filtered on is indexed: the screen's
 * `ORDER BY savedAt DESC`, the queue's `WHERE status IN (...)`, and the collection
 * picker's `WHERE collectionId = ?`. Without them each is a full scan per emission.
 */
@Entity(
    tableName = "downloads",
    indices = [
        Index(value = ["savedAt"]),
        Index(value = ["status"]),
        Index(value = ["collectionId"]),
    ],
)
data class DownloadEntity(
    @PrimaryKey val postId: Long,
    /**
     * Which collection this download is filed under.
     *
     * [DownloadCollectionEntity.DEFAULT_COLLECTION_ID] means "unfiled", which is the same
     * role [FavoriteEntity.folderId] plays: the default bucket always lists everything, and
     * a collection narrows that list rather than owning its own copy.
     */
    val collectionId: Long = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
    /** Only the fields needed to render a thumbnail and reopen the file. */
    val fileName: String,
    /** content:// URI returned by MediaStore, or a file:// path on API <= 28. Empty until done. */
    val uri: String,
    val previewUrl: String,
    /** The original file's URL, kept so a failed download can be retried without the post. */
    val sourceUrl: String,
    val width: Int,
    val height: Int,
    /** When the row was created, used for queue order and for the "recent" sort. */
    val savedAt: Long,
    val status: String = DownloadStatus.PENDING.name,
    /** 0..100; meaningless unless [status] is RUNNING. */
    val progress: Int = 0,
    /** Populated for FAILED/CANCELLED so the row can explain itself. */
    val errorMessage: String? = null,
) {
    val downloadStatus: DownloadStatus get() = DownloadStatus.fromStorage(status)

    /**
     * Identity of this download in the queue.
     *
     * Still carries the collection so a queued job knows which folder to write into, even
     * though the row itself is keyed by post id.
     */
    val key: DownloadKey get() = DownloadKey(postId, collectionId)
}

/**
 * Identity of one download job.
 *
 * The row is unique per post, but the queue still needs the collection alongside it: that
 * is what decides which gallery album the bytes go into, and it can differ from the value
 * stored on the row if the user re-files the download while it is still running.
 */
data class DownloadKey(val postId: Long, val collectionId: Long)

/**
 * The two columns a grid's quick-action badge needs, and nothing else.
 *
 * Room can project a subset of a table into a plain data class as long as the property
 * names match the selected columns. This exists so the four browsing grids can observe
 * "is it downloaded / still running" without reading the whole row - see
 * [app.yandemobile.client.core.database.dao.DownloadDao.observeFlags]. `progress` is
 * deliberately absent: it changes roughly twenty times per file, and including it would
 * defeat the whole point.
 *
 * [status] is the raw stored string rather than [DownloadStatus] because that is what the
 * column holds; [downloadStatus] converts it the same way [DownloadEntity] does, so both
 * agree on what an unrecognised value means.
 */
data class DownloadFlag(
    val postId: Long,
    val status: String,
) {
    val downloadStatus: DownloadStatus get() = DownloadStatus.fromStorage(status)
}
