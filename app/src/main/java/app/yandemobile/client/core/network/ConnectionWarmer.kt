package app.yandemobile.client.core.network

import android.util.Log
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Establishes a TLS connection to the image host before any image needs it.
 *
 * **The problem this solves, measured.** On the VPN route this app was profiled on, a TLS
 * handshake to `files.yande.re` cost 845-3651ms while the very next request on the same
 * connection answered in 81-264ms. A grid opening eight images at once therefore paid eight
 * handshakes in parallel, and the user stared at a blank grid for the slowest of them. None
 * of that time is spent downloading anything useful - it is pure round-trip latency, and it
 * can be paid while the user is still looking at a placeholder.
 *
 * **Why one warm-up covers every screen.** The image host is fixed (`files.yande.re`
 * regardless of which gallery, ranking or post asked for the picture), and connections live
 * in one process-wide pool. Warming it once means the gallery, the ranking, favourites, the
 * artist screen and the detail pager all start from a ready connection - without any of them
 * knowing this class exists.
 *
 * **Deliberately cheap.** A `HEAD` request opens the connection and is then abandoned: the
 * body is never read, so the cost is one round trip and a few hundred bytes, not an image
 * download. It is also single-flight and throttled, because the whole point is to remove
 * latency, and a warm-up that itself queues behind other work would add to it.
 */
class ConnectionWarmer(
    private val client: () -> OkHttpClient,
) {

    /** When the last successful warm-up finished, in `System.nanoTime` terms. */
    private val lastWarmNs = AtomicLong(0L)

    /** Guards against a burst of callers each starting their own warm-up. */
    private val inFlight = AtomicBoolean(false)

    /**
     * Opens (or re-uses) a connection to [host].
     *
     * Non-blocking: the check-and-set is atomic, so callers on the main thread - which is
     * where a ViewModel publishes a freshly loaded list - pay nothing but a couple of atomic
     * reads. The actual request runs on OkHttp's own dispatcher.
     *
     * @param host the image host to warm, taken from the loaded data rather than hard-coded
     *   so a change of CDN needs no change here.
     * @param sampleUrl any URL on that host. A `preview_url` is ideal: it is the smallest
     *   thing the app might fetch anyway.
     */
    fun warm(host: String, sampleUrl: String) {
        if (host.isBlank() || sampleUrl.isBlank()) return
        if (isFresh()) return

        // Claim the slot before doing anything expensive. A second caller arriving while a
        // warm-up is in flight returns immediately instead of doubling the work.
        if (!inFlight.compareAndSet(false, true)) return

        val url = sampleUrl.toHttpUrlOrNull()
        if (url == null) {
            inFlight.set(false)
            return
        }

        val startedNs = System.nanoTime()
        val request = Request.Builder()
            .url(url)
            .head()
            .build()

        client().newCall(request).enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    inFlight.set(false)
                    // Not an error worth surfacing: a failed warm-up simply means the first
                    // real image pays the handshake, which is the status quo before this
                    // class existed.
                    Log.d(TAG, "预热失败 ${url.host}: ${e.javaClass.simpleName}")
                }

                override fun onResponse(call: Call, response: Response) {
                    response.close()
                    val ms = (System.nanoTime() - startedNs) / 1_000_000L
                    lastWarmNs.set(System.nanoTime())
                    inFlight.set(false)
                    Log.d(TAG, "预热完成 ${url.host} 耗时=${ms}ms 连接池=${connectionCount()}")
                    // A HEAD on a real image returns 200 and leaves the connection pooled.
                    // Any other status still warms the TCP/TLS path, which is the part that
                    // was expensive, so the timestamp is refreshed either way.
                }
            },
        )
    }

    private fun isFresh(): Boolean {
        val last = lastWarmNs.get()
        if (last == 0L) return false
        return (System.nanoTime() - last) < THROTTLE_NS
    }

    private fun connectionCount(): Int =
        runCatching { client().connectionPool.connectionCount() }.getOrDefault(0)

    private companion object {
        const val TAG = "ConnectionWarmer"

        /**
         * How long a warm connection is considered good enough.
         *
         * The pool itself keeps connections for 10 minutes and pings every 30s, so idle
         * expiry is not what this guards against - it stops a screen that reloads ten times
         * in a row from firing ten warm-ups. One minute is comfortably inside the
         * connection's own lifetime and far enough apart to be invisible.
         */
        const val THROTTLE_NS = 60_000_000_000L
    }
}
