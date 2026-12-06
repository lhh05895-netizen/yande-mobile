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
    ) {
        val totalBytes: Long get() = memoryBytes + diskBytes
    }

    suspend fun stats(): CacheStats = withContext(ioDispatcher) {
        val loader = SingletonImageLoader.get(context)

        // Coil reports its own memory cache size directly.
        val memory = kotlin.runCatching { loader.memoryCache?.size }.getOrNull() ?: 0L

        val disk = diskCacheDirectories().sumOf { dir ->
            runCatching { dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
                .getOrDefault(0L)
        }

        CacheStats(memoryBytes = memory, diskBytes = disk)
    }

    /**
     * Clears both caches.
     *
     * Memory is cleared alongside disk because Coil keeps decoded bitmaps resident: clearing
     * only the disk leaves the old images on screen and the user sees no effect.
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
        context.cacheDir.resolve(COIL_CACHE_DIR),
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

        /** Matches Coil 3's default directory name. */
        private const val COIL_CACHE_DIR = "image_cache"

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
