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
 * [postId] is the primary key, which makes "download the same post twice" a no-op at the
 * storage level: the queue checks for an existing row before enqueuing.
 *
 * Nothing caps this table, so both whole-table reads are indexed: the screen's
 * `ORDER BY savedAt DESC`, and the queue's `WHERE status IN (...)` which otherwise scans
 * every finished download again on each app start.
 */
@Entity(
    tableName = "downloads",
    indices = [
        Index(value = ["savedAt"]),
        Index(value = ["status"]),
    ],
)
data class DownloadEntity(
    @PrimaryKey val postId: Long,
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
}
