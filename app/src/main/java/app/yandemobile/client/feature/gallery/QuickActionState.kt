package app.yandemobile.client.feature.gallery

import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.feature.gallery.components.QuickDownloadState

/**
 * Snapshot of the two quick-action states for the grid.
 *
 * Held as sets/maps rather than per-post state so one database change recomposes only the
 * tiles whose flag actually flipped — a `List<Post>` in the UI state cannot carry this
 * because favourite and download state live in different tables.
 */
data class QuickActionState(
    val favoriteIds: Set<Long> = emptySet(),
    val downloads: Map<Long, QuickDownloadState> = emptyMap(),
) {
    fun isFavorite(postId: Long): Boolean = postId in favoriteIds

    /** Null when the post has never been downloaded, so the button starts idle. */
    fun downloadState(postId: Long): QuickDownloadState =
        downloads[postId] ?: QuickDownloadState.IDLE

    companion object {
        /** Download flags only; used where every tile is already a favourite. */
        fun downloadsOnly(rows: List<DownloadEntity>): QuickActionState =
            QuickActionState(downloads = ofDownloads(rows))

        /** Maps a download row onto what the tile's shortcut should draw. */
        fun ofDownloads(rows: List<DownloadEntity>): Map<Long, QuickDownloadState> =
            rows.associate { row ->
                row.postId to when (row.downloadStatus) {
                    DownloadStatus.DONE -> QuickDownloadState.DONE
                    DownloadStatus.PENDING, DownloadStatus.RUNNING -> QuickDownloadState.RUNNING
                    // Failed and cancelled fall back to idle so the button is tappable again.
                    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> QuickDownloadState.IDLE
                }
            }
    }
}
