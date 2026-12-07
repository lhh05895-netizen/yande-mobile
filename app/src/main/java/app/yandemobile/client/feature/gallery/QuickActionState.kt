package app.yandemobile.client.feature.gallery

import app.yandemobile.client.core.database.entity.DownloadFlag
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
        fun downloadsOnly(flags: List<DownloadFlag>): QuickActionState =
            QuickActionState(downloads = ofFlags(flags))

        /**
         * Maps the projected download flags onto what the tile's shortcut should draw.
         *
         * Takes [DownloadFlag] rather than the full row on purpose. The four browsing grids
         * used to map `List<DownloadEntity>` - which meant a `SELECT *` on every progress
         * write, i.e. the whole downloads table re-mapped roughly twenty times per file, in
         * four screens at once, to redraw a badge that had not changed. The projection
         * (postId + status) is what lets `distinctUntilChanged` drop those emissions.
         *
         * The downloads screen keeps reading full rows directly; it draws progress and
         * error text, and builds its own state rather than going through here.
         */
        fun ofFlags(flags: List<DownloadFlag>): Map<Long, QuickDownloadState> =
            flags.associate { flag -> flag.postId to stateOf(flag.downloadStatus) }

        /** The one place a stored status turns into a badge. */
        private fun stateOf(status: DownloadStatus): QuickDownloadState = when (status) {
            DownloadStatus.DONE -> QuickDownloadState.DONE
            DownloadStatus.PENDING, DownloadStatus.RUNNING -> QuickDownloadState.RUNNING
            // Failed and cancelled fall back to idle so the button is tappable again.
            DownloadStatus.FAILED, DownloadStatus.CANCELLED -> QuickDownloadState.IDLE
        }
    }
}
