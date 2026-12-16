package app.yandemobile.client.core.util

import android.content.Context
import android.os.StatFs
import android.util.Log
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.crossfade
import app.yandemobile.client.BuildConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.util.concurrent.TimeUnit

/**
 * Owns the process's single Coil [ImageLoader] and rebuilds it when the disk budget changes.
 *
 * **Why a rebuild is the only option.** Coil's `DiskCache.maxSize` is a read-only `val`: the
 * value is private to the `DiskLruCache` behind it and there is no setter. The memory cache
 * is a different story - `MemoryCache.maxSize` is a `var` whose setter immediately trims, so
 * that one *can* be changed in place. Only the disk ceiling forces a new loader.
 *
 * **Why the order below matters.** A `DiskLruCache` holds its journal file open for the
 * lifetime of the instance, and two live caches on one directory corrupt each other. So the
 * old loader must be shut down - which closes the journal - before a new cache opens the same
 * directory. Doing it the other way round (close first, install second) would leave a window
 * in which every in-flight request hits a dead loader, so the sequence is:
 *
 * 1. build the new loader (its disk cache opens lazily, on first use)
 * 2. install it as the singleton, so new requests go to it
 * 3. shut the old one down, releasing the journal
 *
 * The steps are serialised by a [Mutex] because two rapid taps in the settings picker would
 * otherwise interleave into exactly the "two caches, one directory" state above.
 */
class ImageLoaderProvider(
    private val context: Context,
    private val okHttpClient: () -> OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /** Serialises rebuilds; see the class comment for why this is not optional. */
    private val rebuildLock = Mutex()

    /**
     * The disk ceiling the live loader was built with, in bytes.
     *
     * Tracked here rather than read back from `loader.diskCache.maxSize` because reading it
     * forces the lazily-created cache to open, and because the comparison in
     * [applyDiskBudget] has to work before a loader exists at all.
     */
    @Volatile
    private var currentDiskBytes: Long = 0L

    /**
     * A view of the shared client with image-appropriate timeouts.
     *
     * `newBuilder()` on an existing OkHttpClient keeps the connection pool, dispatcher,
     * DNS, interceptors and event listeners - only the timeouts below differ. That sharing
     * is the point: it is what lets an image request reuse a connection the API already
     * warm-started, which measured as the difference between a 128ms and a 4718ms call.
     *
     * Cached because `newBuilder().build()` allocates a client, and the fetcher factory is
     * consulted per request.
     *
     * Why the image timeouts are short when the API's are not:
     * * a JSON list either arrives or does not; 30s of patience is reasonable there.
     * * an image that has not started in 15s will not become "arrived" - the user has
     *   already scrolled past it, so 15s bounds the wait and, more importantly, frees the
     *   connection slot for the images still on screen. On the VPN route measured here a
     *   single TLS handshake could take 3.6s, so the ceiling cannot be too tight either.
     */
    /** Lazily built once; see the doc comment above for why it is cached. */
    private val imageClient: OkHttpClient by lazy {
        okHttpClient().newBuilder()
            .readTimeout(IMAGE_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(IMAGE_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            // Counts bytes as Coil reads them and publishes the fraction to
            // [ImageProgressTracker]. Added here, on the client every image request goes
            // through, so the loading bar works for the visible request and for the
            // preloader alike - see
            // [app.yandemobile.client.core.network.ImageProgressInterceptor].
            .addNetworkInterceptor(
                app.yandemobile.client.core.network.ImageProgressInterceptor()
            )
            .build()
    }

    private fun imageHttpClient(): OkHttpClient = imageClient

    /**
     * Builds a loader for [diskBytes].
     *
     * Called both for the first install and for every rebuild, so the image pipeline -
     * OkHttp sharing, crossfade, debug logging, cache directories - is described exactly
     * once. A second copy of this configuration is how an app ends up with a rebuild that
     * silently drops the custom User-Agent on image requests.
     */
    fun build(diskBytes: Long): ImageLoader {
        currentDiskBytes = diskBytes
        return ImageLoader.Builder(context)
            .components {
                // Reusing the app's OkHttp client keeps one connection pool and lets the
                // custom User-Agent apply to image hosts as well.
                add(
                    coil3.network.okhttp.OkHttpNetworkFetcherFactory(
                        callFactory = { imageHttpClient() },
                    )
                )
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizeBytes { memoryCacheBytes() }
                    .build()
            }
            // Explicit disk budget. Coil's default is a percentage of free space, which on
            // a full device shrinks unpredictably; a fixed ceiling keeps the settings
            // screen's "clear cache" meaningful and the cache from crowding out other apps.
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve(DISK_CACHE_DIR).toOkioPath())
                    .maxSizeBytes(diskBytes)
                    .build()
            }
            .crossfade(true)
            .apply { if (BuildConfig.DEBUG) logger(coil3.util.DebugLogger()) }
            .build()
    }

    /**
     * Installs the singleton loader and replaces [oldLoader], if any.
     *
     * Exposed so [app.yandemobile.client.YandeApplication] can do the first install from
     * `newImageLoader`, keeping Coil's factory contract while still routing every later
     * build through this class.
     *
     * `setUnsafe` is the deliberate choice over `setSafe`: the whole point of this method is
     * to replace a loader that already exists. `setSafe` refuses to replace one that has
     * been used, which is precisely the case a disk-budget change is in.
     */
    @OptIn(DelicateCoilApi::class)
    fun install(loader: ImageLoader, oldLoader: ImageLoader?) {
        SingletonImageLoader.setUnsafe(loader)
        // Only after the swap: an in-flight request that grabbed the old loader the instant
        // before the swap would otherwise be handed a shutdown cache.
        if (oldLoader != null && oldLoader !== loader) {
            runCatching { oldLoader.shutdown() }
                .onFailure { Log.w(TAG, "shutting down the previous image loader failed", it) }
        }
    }

    /**
     * Rebuilds the loader so the disk cache honours [bytes].
     *
     * Idempotent: returns false without touching the loader when the ceiling has not
     * actually changed. The settings screen calls this every time a profile is selected,
     * including when the user re-selects the profile already in force.
     *
     * Runs on [ioDispatcher] because shutting the old cache down performs a final trim of
     * the directory, which can delete files.
     *
     * @return true when a rebuild happened, false when nothing changed.
     */
    suspend fun applyDiskBudget(bytes: Long): Boolean {
        if (bytes <= 0L) return false
        return withContext(ioDispatcher) {
            rebuildLock.withLock {
                if (bytes == currentDiskBytes) return@withLock false
                val old = runCatching { SingletonImageLoader.get(context) }.getOrNull()
                val new = build(bytes)
                install(new, old)
                true
            }
        }
    }

    /**
     * Memory cache ceiling, as a fraction of the runtime heap with hard safety rails.
     *
     * The rails are the part that matters. A bare fraction is a different number of bytes on
     * every device: 22% of a 512 MB heap is 112 MB, 22% of a 128 MB heap is 28 MB - too
     * little to hold even one full-size image - and a device with `largeHeap` would allow a
     * figure large enough to OOM while scrolling a staggered grid. Clamping to
     * [MIN_MEMORY_CACHE_BYTES]..[MAX_MEMORY_CACHE_BYTES] makes the setting mean the same
     * thing everywhere: enough to be useful, never enough to crash.
     */
    private fun memoryCacheBytes(): Long {
        val total = runCatching { totalHeapBytes() }.getOrDefault(0L)
        if (total <= 0L) return FALLBACK_MEMORY_CACHE_BYTES
        return (total * MEMORY_CACHE_FRACTION)
            .toLong()
            .coerceIn(MIN_MEMORY_CACHE_BYTES, MAX_MEMORY_CACHE_BYTES)
    }

    private fun totalHeapBytes(): Long =
        (Runtime.getRuntime().maxMemory())

    /**
     * Free bytes on the filesystem that holds the cache.
     *
     * Used to resolve the "unlimited" profile and to warn before a fixed profile claims more
     * than half of what is left. Reported as 0 when the measurement fails, which callers
     * treat as "unknown" rather than as "no space".
     */
    fun freeDiskBytes(): Long = runCatching {
        val stat = StatFs(context.cacheDir.absolutePath)
        stat.availableBytes
    }.getOrDefault(0L)

    companion object {
        private const val TAG = "ImageLoaderProvider"

        /**
         * Images are large; keeping the default 25% pushed the app close to the OOM
         * boundary while scrolling a staggered grid. 22% is the deliberate middle: enough
         * to keep a screen's worth of thumbnails and the current detail image resident,
         * below the point where the grid's decode buffers compete with the cache.
         */
        private const val MEMORY_CACHE_FRACTION = 0.22

        /** Floor, so a small heap still gets a useful cache instead of a token one. */
        private const val MIN_MEMORY_CACHE_BYTES = 48L * 1024 * 1024

        /** Ceiling, so a large heap cannot turn the cache into an OOM waiting to happen. */
        private const val MAX_MEMORY_CACHE_BYTES = 512L * 1024 * 1024

        /** Used when the heap size cannot be read; a safe middle for an unknown device. */
        private const val FALLBACK_MEMORY_CACHE_BYTES = 96L * 1024 * 1024

        /**
         * Read timeout for image downloads.
         *
         * 20s, not the 15s an earlier version used. Measured on the slow route this app
         * targets, single images took 5.9-9.5s end to end, so a 15s ceiling was cutting off
         * transfers that would have succeeded - a failure the user sees as "it hangs and the
         * picture never appears". Still shorter than the API's 30s: an image the user has
         * scrolled past is wasted work, and 20s is enough to free the slot.
         */
        private const val IMAGE_READ_TIMEOUT_SECONDS = 20L

        /**
         * Whole-call ceiling for one image.
         *
         * Has to comfortably exceed one TLS handshake (reached 3.6s on the measured route)
         * plus the read above.
         */
        private const val IMAGE_CALL_TIMEOUT_SECONDS = 40L

        /**
         * Must match [app.yandemobile.client.core.util.ImageCacheManager].
         *
         * Shared between the loader and the settings screen's usage walk: if they named
         * different directories the row would report the size of a cache nothing writes to.
         */
        const val DISK_CACHE_DIR = "image_cache"
    }
}
