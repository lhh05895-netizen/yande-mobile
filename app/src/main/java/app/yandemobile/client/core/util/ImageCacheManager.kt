package app.yandemobile.client.core.util

import android.content.Context
import coil3.SingletonImageLoader
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reports and clears Coil's image caches.
 *
 * The disk cache is measured by walking its directory rather than asking Coil, because Coil
 * exposes the cache object but not its size, and walking a directory of a few hundred files
 * is cheap enough to do on demand.
 *
 * Everything here runs off the main thread: the walk touches hundreds of files and the
 * clear call deletes them.
 */
class ImageCacheManager(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /** Sizes of the two caches the settings screen reports. */
    data class CacheStats(
        val memoryBytes: Long,
        val diskBytes: Long,
        /**
         * Ceiling the disk cache will not exceed.
         *
         * Reported beside the usage because a figure with no denominator does not answer
         * the question the row exists for: "is this a lot?". 87 MB is unremarkable against
         * a 1 GB budget and alarming against 100 MB.
         *
         * Zero means "not known yet" - specifically, the loader has been replaced and its
         * replacement cache has not been opened. Callers show the usage alone in that case
         * rather than "87.0 MB / 0 B", which reads as a bug.
         */
        val diskLimitBytes: Long = 0L,
        /**
         * Ceiling the memory cache will not exceed, in bytes.
         *
         * Computed rather than fixed: Coil sizes it as a fraction of the runtime heap (now
         * clamped by [ImageLoaderProvider]), so the same fraction is a different number on
         * every device. Storing the resolved bytes - rather than re-deriving them in the UI
         * - keeps the reported ceiling and the cache's actual behaviour from drifting apart.
         */
        val memoryLimitBytes: Long = 0L,
    ) {
        val totalBytes: Long get() = memoryBytes + diskBytes

        /** 0f..1f, for the disk usage bar. Guarded against a zero limit. */
        val diskFraction: Float
            get() = fractionOf(diskBytes, diskLimitBytes)

        /** 0f..1f, for the memory usage bar. */
        val memoryFraction: Float
            get() = fractionOf(memoryBytes, memoryLimitBytes)

        private fun fractionOf(used: Long, limit: Long): Float =
            if (limit <= 0L) 0f else (used.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
    }

    suspend fun stats(): CacheStats = withContext(ioDispatcher) {
        val loader = SingletonImageLoader.get(context)

        // Coil reports its own memory cache size and ceiling directly. The ceiling is a
        // fraction of the runtime heap resolved at build time, so it differs per device;
        // asking Coil for it is the only way to report the figure the cache actually honours.
        val memoryCache = kotlin.runCatching { loader.memoryCache }.getOrNull()
        val memory = kotlin.runCatching { memoryCache?.size }.getOrNull() ?: 0L
        val memoryLimit = kotlin.runCatching { memoryCache?.maxSize }.getOrNull() ?: 0L

        // Same reasoning for the disk ceiling, and it matters more now that the budget is
        // user-selectable: the figure has to be the one the live cache enforces, not the
        // profile the settings row happens to remember. "Unlimited" has no nominal value
        // at all, so re-deriving it here would be guesswork.
        val diskCache = kotlin.runCatching { loader.diskCache }.getOrNull()
        val diskLimit = kotlin.runCatching { diskCache?.maxSize }.getOrNull() ?: 0L

        val disk = diskCacheDirectories().sumOf { dir ->
            runCatching { dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
                .getOrDefault(0L)
        }

        CacheStats(
            memoryBytes = memory,
            diskBytes = disk,
            diskLimitBytes = diskLimit,
            memoryLimitBytes = memoryLimit,
        )
    }

    /**
     * Clears both caches.
     *
     * Memory is cleared alongside disk because Coil keeps decoded bitmaps resident: clearing
     * only the disk leaves the old images on screen and the user sees no effect.
     *
     * **Invariant: this method touches the image cache and nothing else.** It is the only
     * destructive action the storage section offers, and the two things a user would be
     * hurt by losing are deliberately outside its reach:
     *
     * * favourite records live in the Room database, which is not opened here at all;
     * * downloaded images live in `Pictures/<collection>` through MediaStore, likewise
     *   never referenced here.
     *
     * Anything added to this method later must keep that true. A future "free up space"
     * feature that reaches for the downloads table would turn a cache clear into data loss.
     */
    suspend fun clear(): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val loader = SingletonImageLoader.get(context)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()

            // Coil's own clear() only marks entries dead; the files stay on disk until the
            // cache needs the room. Deleting them here is what makes "clear" mean what the
            // button says and what makes the reported figure drop immediately.
            //
            // Directories are kept, and so is the journal inside them. Coil keeps an open
            // handle on it; removing the directory out from under that handle left the cache
            // in a state where the next write recreated it with no valid journal, and the
            // reported size then stayed at a stale multi-megabyte figure until the process
            // was restarted - which is exactly the bug this method had.
            diskCacheDirectories().forEach { dir ->
                runCatching {
                    dir.listFiles()
                        ?.filterNot { it.name == JOURNAL_FILE }
                        ?.forEach { child -> runCatching { child.deleteRecursively() } }
                }
            }
        }.map { }
    }

    /**
     * Every directory Coil may have written to.
     *
     * `image_cache` is the configured location; `coil3_disk_cache` is Coil's own default,
     * used by builds before this explicit config. Both are reported and both are cleared,
     * otherwise the old directory would hold space forever and the reported figure would
     * understate actual usage.
     */
    private fun diskCacheDirectories(): List<File> = listOf(
        context.cacheDir.resolve(ImageLoaderProvider.DISK_CACHE_DIR),
        context.cacheDir.resolve(LEGACY_COIL_CACHE_DIR),
    ).filter { it.exists() }

    companion object {
        /**
         * okio's journal file name.
         *
         * `DiskLruCache` keeps its index here and holds the handle open for the process's
         * lifetime, so it must survive a clear. Deleting it is what made the cache report a
         * stale size until the app restarted.
         */
        private const val JOURNAL_FILE = "journal"

        /** Coil's own default location, used by builds before the explicit config. */
        private const val LEGACY_COIL_CACHE_DIR = "coil3_disk_cache"

        /** Formats a byte count for the settings row. */
        fun formatSize(bytes: Long): String = when {
            bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
            bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
            bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
            else -> "$bytes B"
        }
    }
}
