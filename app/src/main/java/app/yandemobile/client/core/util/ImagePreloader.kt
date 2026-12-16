package app.yandemobile.client.core.util

import android.content.Context
import android.util.Log
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.size.Precision
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import kotlinx.coroutines.CancellationException

/**
 * Fetches a detail image into Coil's disk cache **before** the visible request asks for it.
 *
 * ## What this is for
 *
 * On the slow route this app targets, a full-size detail image (1-7MB) can take the better
 * part of ten seconds, and the page shows a spinner for all of it. The intended reveal is
 * two-step:
 *
 * 1. show a cheap rendition immediately, so something recognisable is on screen at once;
 * 2. let this class fetch the user's chosen rendition in the background;
 * 3. when it lands, the visible request for the same URL and size is served from the disk
 *    cache and the sharp image replaces the soft one.
 *
 * ## Why the target size has to match the visible request exactly
 *
 * Coil's *disk* cache is keyed by URL alone, so the bytes land under the same key whatever
 * size is asked for. Its *memory* cache is keyed by url + size, and Coil refuses to serve a
 * cached bitmap smaller than the requested bounds - so a prefetch under a different size
 * would leave the visible request to decode the same bytes all over again, which is exactly
 * the jank this class is meant to remove. The caller therefore passes the viewport it
 * measured, and [preload] mirrors the visible request field for field.
 *
 * ## Compatibility
 *
 * Opt-in. Nothing reaches this class unless
 * [app.yandemobile.client.core.data.SettingsRepository.progressiveDetailLoad] is on, and that
 * defaults to off - so a fresh install behaves exactly as it did before this existed. The
 * class never mutates app state, and a failed prefetch is swallowed (logged at debug level)
 * rather than surfaced: the visible load still owns the error UI.
 */
class ImagePreloader(
    private val context: Context,
) {

    /**
     * Fetches [quality]'s rendition of [post] into the disk cache.
     *
     * Suspending and blocking on IO; call it from a background dispatcher. Safe to call
     * repeatedly: the second call is a cache hit.
     *
     * @param widthPx decode target width in pixels, as the visible request asks for it.
     * @param heightPx decode target height in pixels, as the visible request asks for it.
     * @return true when the bytes are now cached, false when the fetch failed or was
     *   skipped (blank URL, non-positive size).
     */
    suspend fun preload(
        post: Post,
        quality: ImageQuality,
        widthPx: Int,
        heightPx: Int,
        /** Position in the loading order - lower is served first. See [PrefetchOrder]. */
        order: Int = PrefetchOrder.LIST,
    ): Boolean {
        val url = post.imageUrl(quality)
        if (url.isBlank() || widthPx <= 0 || heightPx <= 0) return false
        // Queued rather than rejected, and served in order: a tile that scrolls out drops
        // out of the queue when its coroutine is cancelled, and the order says which of what
        // is left matters most - see [PrefetchOrder] and [PrefetchQueue].
        return gate.run(order) { fetch(url, widthPx, heightPx) }
    }

    /** The actual fetch, once the gate has been passed. */
    private suspend fun fetch(url: String, widthPx: Int, heightPx: Int): Boolean {
        return try {
            val loader = SingletonImageLoader.get(context)
            val request = ImageRequest.Builder(context)
                .data(url)
                // Mirrors ZoomableImage's request field for field. That is what makes the
                // visible request a cache hit: the memory cache key is derived from url +
                // size, and the disk cache is keyed by url alone - so a size mismatch would
                // mean decoding the downloaded bytes a second time.
                .size(widthPx, heightPx)
                .precision(Precision.INEXACT)
                .build()
            loader.execute(request) is coil3.request.SuccessResult
        } catch (e: CancellationException) {
            // Rethrow: swallowing cancellation would keep a prefetch running after the user
            // has already swiped past the page, spending the connection slot that the image
            // they are actually looking at needs. `execute` is a suspend function, so this
            // is the normal way out of it.
            throw e
        } catch (t: Throwable) {
            Log.d(TAG, "preload failed: $url (${t.javaClass.simpleName})")
            false
        }
    }

    /**
     * Whether [url] looks like it is already in the memory cache.
     *
     * Coil exposes no synchronous disk probe, and the memory entry it stores is keyed by the
     * URL alone (this app applies no transformations), so a plain [MemoryCache.Key] lookup is
     * exactly the entry the visible request will look for. A false negative is harmless: the
     * caller merely does not skip its prefetch, and the prefetch is a cache hit when the
     * bytes are already on disk.
     */
    fun isCached(url: String): Boolean {
        if (url.isBlank()) return false
        return try {
            val loader = SingletonImageLoader.get(context)
            loader.memoryCache?.get(MemoryCache.Key(url)) != null
        } catch (t: Throwable) {
            false
        }
    }

    private companion object {
        const val TAG = "ImagePreloader"

        /**
         * How many prefetches may be in flight at once, process-wide.
         *
         * Was 2, and that was a mistake: the guard was written when *every* composed tile
         * prefetched, so the gate was the only thing standing between the app and a dozen
         * simultaneous transfers. Now the grid publishes which tiles are actually on screen
         * (`LocalVisiblePostIds`) and off-screen tiles skip entirely, so the set of
         * candidates is already bounded to a screenful - and gating that to 2 just serialised
         * them. Measured: a six-tile screen took 12 seconds to finish its last image, because
         * each one waited for a slot to free up.
         *
         * A screenful in parallel is what an ordinary grid does anyway - Coil's own
         * dispatcher runs several transfers at once - so this no longer needs to be the
         * throttle.
         *
         * But *a whole screenful* of six made the loading order invisible: with six slots and
         * six tiles the entire screen started at once, and finished in whatever order the
         * network happened to complete them. So the ordering was held at three for a while.
         *
         * Back to six: three was too tight. Measured on a slow connection, three slots against
         * a screenful meant only three tiles ever had bytes moving, and the rest sat queued
         * long enough that it read as "only one is loading". Six lets the whole screen
         * progress while the [PrefetchQueue] order still decides who goes first.
         */
        const val MAX_CONCURRENT_PREFETCHES = 6

        /**
         * Process-wide, so every tile's preloader competes for the same slots.
         *
         * Newest-first - see [PrefetchQueue]: a flick across screens was leaving the new
         * tiles queued behind the ones the user had already left.
         */
        val gate = PrefetchQueue(permits = MAX_CONCURRENT_PREFETCHES)
    }
}

/**
 * The rendition to show *first* while [this] quality is still downloading.
 *
 * Always the **cheapest** tier with a real URL, not simply the next one down. "Next one down"
 * was the first version and it was wrong for this app's settings: with the grid quality set
 * to `ORIGINAL`, one step down is `JPEG` - which is the full-resolution image, so the "quick
 * preview" step was still a multi-megabyte download and nothing appeared any sooner. The
 * whole point is a picture in a second or two, so the fallback has to be the small one:
 * `PREVIEW` (about 150px) when the API gave us one, else `SAMPLE`.
 *
 * Returns null when there is nothing cheaper to show, in which case the caller should go
 * straight to the target rather than issuing a second, identical request.
 *
 * Pure and allocation-free so it is trivially testable on the JVM.
 */
fun ImageQuality.fallbackQuality(post: Post): ImageQuality? {
    // Ordered cheapest-first; the walk below relies on that ordering.
    val ladder = listOf(
        ImageQuality.PREVIEW,
        ImageQuality.SAMPLE,
        ImageQuality.JPEG,
        ImageQuality.ORIGINAL,
    )
    val from = ladder.indexOf(this)
    for (i in 0 until from) {
        val candidate = ladder[i]
        if (post.imageUrl(candidate).isNotBlank()) return candidate
    }
    return null
}
