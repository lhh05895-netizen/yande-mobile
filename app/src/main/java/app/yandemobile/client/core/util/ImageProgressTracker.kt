package app.yandemobile.client.core.util

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.Snapshot

/**
 * Where every in-flight image stands, keyed by URL.
 *
 * Filled by [app.yandemobile.client.core.network.ImageProgressInterceptor] as bytes arrive,
 * read by the tiles to draw their loading bar.
 *
 * ## Threading
 *
 * The writer is OkHttp's network thread; the reader is a composable on the main thread.
 * Compose snapshot state is safe to write from any thread **as long as the writes are
 * applied and announced** - which is what a plain write from a non-Compose thread does not
 * do on its own.
 *
 * * `mutableStateMapOf` writes go to whatever snapshot is current for the calling thread.
 *   On a thread that never touched the snapshot system that is the global snapshot, which is
 *   applied immediately - but the recomposer is not woken until someone calls
 *   [Snapshot.sendApplyNotifications]. Nothing here used to, so the map changed and the UI
 *   never heard about it.
 * * Wrapping the write in `Snapshot.withMutableSnapshot` (which was the first fix) is **not**
 *   a fix: it creates a *new* snapshot, so the entry ends up owned by a snapshot newer than
 *   the one the recomposer is reading from, and reading it from there throws
 *   `IllegalStateException: Reading a state that was created after the snapshot was taken`.
 *   That crashed the app on every tile.
 *
 * So: a plain write, then one `sendApplyNotifications` to wake the recomposer.
 *
 * ## Why percentages are reported only sometimes
 *
 * Progress needs a denominator. yande.re serves its images with a `Content-Length`, so most
 * transfers report a real fraction - but not all of them do (a chunked response has no
 * length), and for those the entry stays at [UNKNOWN] and the tile draws an indeterminate
 * bar instead. Guessing a denominator would produce a bar that jumps backwards.
 *
 * ## Lifecycle
 *
 * An entry appears when the first byte arrives and is removed by the fetcher when the
 * transfer ends - whether it succeeded, failed or was cancelled. A stale entry would leave
 * a bar frozen on screen, so the removal is in a `finally` on the interceptor's side.
 */
object ImageProgressTracker {

    /** Fraction 0..1, or [UNKNOWN] when the response carries no length. */
    private val fractions = mutableStateMapOf<String, Float>()

    /** No `Content-Length`: the reader gets a boolean ("something is still coming"). */
    const val UNKNOWN = -1f

    /** Current fraction for [url], or null when nothing is in flight for it. */
    fun progressOf(url: String): Float? = fractions[url]

    /**
     * Records [bytesRead] of [total] for [url].
     *
     * @param total the response's `Content-Length`, or 0 when there is none - which is
     *   recorded as [UNKNOWN] so the caller can draw an indeterminate bar rather than a
     *   fraction of a guess.
     */
    fun report(url: String, bytesRead: Long, total: Long) {
        fractions[url] = if (total > 0L) {
            (bytesRead.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        } else {
            UNKNOWN
        }
        // Wakes the recomposer. Called from the network thread, so it has to be explicit -
        // see the class comment.
        Snapshot.sendApplyNotifications()
    }

    /** Drops [url] once its transfer is over - success, failure or cancellation alike. */
    fun clear(url: String) {
        fractions.remove(url)
        Snapshot.sendApplyNotifications()
    }
}
