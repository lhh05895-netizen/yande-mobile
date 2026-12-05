package app.yandemobile.client

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.crossfade
import coil3.util.DebugLogger
import okio.Path.Companion.toOkioPath

/**
 * Application entry point. Owns the single [AppContainer] for the whole process and
 * installs a Coil image loader that shares the app's OkHttp client.
 *
 * Manual dependency injection is deliberate: the container is created once here and
 * reached from ViewModels through the ViewModel factory.
 */
class YandeApplication : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                // Reusing the app's OkHttp client keeps one connection pool and lets the
                // custom User-Agent apply to image hosts as well.
                add(
                    coil3.network.okhttp.OkHttpNetworkFetcherFactory(
                        callFactory = { container.okHttpClient },
                    )
                )
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, MEMORY_CACHE_FRACTION)
                    .build()
            }
            // Explicit disk budget. Coil's default is a percentage of free space, which on
            // a full device shrinks unpredictably; a fixed ceiling keeps the settings
            // screen's "clear cache" meaningful and the cache from crowding out other apps.
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve(DISK_CACHE_DIR).toOkioPath())
                    .maxSizeBytes(DISK_CACHE_BYTES)
                    .build()
            }
            .crossfade(true)
            .apply { if (BuildConfig.DEBUG) logger(DebugLogger()) }
            .build()

    private companion object {
        /**
         * Images are large; keeping the default 25% pushed the app close to the OOM
         * boundary while scrolling a staggered grid.
         */
        const val MEMORY_CACHE_FRACTION = 0.15

        /** 200 MB: a few thousand sample-sized thumbnails. */
        const val DISK_CACHE_BYTES = 200L * 1024 * 1024

        /** Must match [app.yandemobile.client.core.util.ImageCacheManager]. */
        const val DISK_CACHE_DIR = "image_cache"
    }
}
