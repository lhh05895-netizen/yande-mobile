package app.yandemobile.client

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import app.yandemobile.client.core.data.ImageCacheProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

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

        // Adopt downloads a killed process left behind, before any screen exists.
        //
        // This has to happen here rather than in the downloads screen: a download can be
        // started from the gallery, the favourites grid or the detail pager, so the user
        // may reopen the app straight into one of those and never visit the downloads
        // screen at all. Until this call existed, such a row stayed RUNNING indefinitely -
        // its tile spun forever and re-downloading it was refused as "already handled".
        //
        // Off the main thread by construction: `resumeDownloads` only launches into the
        // queue's own IO scope, so `onCreate` returns immediately and the first frame is
        // not delayed by a database read.
        container.resumeDownloads()

        // The loader this factory hands back is built once, eagerly, with whatever disk
        // budget was last saved. Reading the preference has to happen off the main thread
        // (DataStore), so the first frame would otherwise wait on disk I/O; instead the
        // default is used for the first build and the saved value is applied immediately
        // after. See `applySavedCacheProfile`.
        applySavedCacheProfile()
    }

    /**
     * Coil's factory contract.
     *
     * Coil calls this at most once, the first time anything asks for the singleton. The
     * returned loader is the one every `AsyncImage` in the app uses, so it must come from
     * [app.yandemobile.client.core.util.ImageLoaderProvider] rather than being assembled
     * here - otherwise the settings screen's rebuild and this factory would each own a copy
     * of the cache configuration and could drift apart.
     *
     * Built with the *default* budget rather than the saved one because this is a
     * synchronous callback: a DataStore read here would block whichever thread first
     * touched an image. [applySavedCacheProfile] corrects it moments later if the user
     * picked something else.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        container.imageLoaderProvider.build(
            ImageCacheProfile.resolveBytes(ImageCacheProfile.DEFAULT, freeBytes = 0L),
        )

    /**
     * Applies the persisted disk budget to the live loader.
     *
     * Runs from `onCreate`, so a profile chosen in a previous session is in force before the
     * user sees any image. Skipped entirely when the saved profile is the default, which is
     * the common case and the one where a rebuild would be pure cost.
     *
     * The launch is application-scoped and never cancelled: it is a one-shot that has to
     * complete whether or not any Activity exists yet.
     */
    private fun applySavedCacheProfile() {
        appScope.launch {
            val profile = runCatching {
                container.settingsRepository.imageCacheProfile.first()
            }.getOrDefault(ImageCacheProfile.DEFAULT)

            val free = container.imageLoaderProvider.freeDiskBytes()
            val bytes = ImageCacheProfile.resolveBytes(profile, free)
            // No-op when the profile is the default: `applyDiskBudget` compares against the
            // ceiling the eager build above already used and returns false.
            container.imageLoaderProvider.applyDiskBudget(bytes)
        }
    }

    private companion object {
        /** Outlives every screen; only used for the one-shot cache-profile adoption above. */
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
