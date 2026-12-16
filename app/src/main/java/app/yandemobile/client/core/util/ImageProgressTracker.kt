package app.yandemobile.client.core.util

import androidx.compose.runtime.mutableStateMapOf

/**
 * Where every in-flight image stands, keyed by URL.
 *
 * Filled by [ImageProgressInterceptor] as bytes arrive, read by the tiles to draw their
 * loading bar. A `mutableStateMapOf` rather than a flow: the reader is a composable that
 * wants to redraw the moment its own URL's number moves, and a state map gives exactly that
 * without per-URL subscriptions to manage.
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
    }

    /** Drops [url] once its transfer is over - success, failure or cancellation alike. */
    fun clear(url: String) {
        fractions.remove(url)
    }
}
