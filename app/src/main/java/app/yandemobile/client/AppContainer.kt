package app.yandemobile.client

import android.content.Context
import app.yandemobile.client.core.data.BlacklistRepository
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.data.DownloadQueue
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteDownloadGate
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.HistoryRepository
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.SearchHistoryRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.database.YandeDatabase
import app.yandemobile.client.core.network.YandeApiService
import app.yandemobile.client.core.network.YandeNetworkModule
import app.yandemobile.client.core.util.ImageCacheManager
import app.yandemobile.client.core.util.ImageDownloader
import app.yandemobile.client.core.update.UpdateApi
import app.yandemobile.client.core.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

/**
 * Process-wide service locator.
 *
 * Everything here is lazily created and then reused, which is what makes OkHttp's
 * connection pool, Room's open handle and Coil's image cache effective. Nothing outside
 * this file needs to know how they are constructed.
 */
class AppContainer(private val appContext: Context) {

    val okHttpClient: OkHttpClient by lazy { YandeNetworkModule.createOkHttpClient() }

    val apiService: YandeApiService by lazy {
        YandeNetworkModule.createApiService(client = okHttpClient)
    }

    val postRepository: PostRepository by lazy { PostRepository(apiService) }

    /** Shared, in-memory list of what each gallery has loaded; read by the detail pager. */
    val gallerySession: GallerySession by lazy { GallerySession() }

    private val database: YandeDatabase by lazy { YandeDatabase.create(appContext) }

    val favoriteRepository: FavoriteRepository by lazy {
        FavoriteRepository(
            dao = database.favoriteDao(),
            folderDao = database.favoriteFolderDao(),
        )
    }

    /**
     * The mutual-exclusion rules between favourites and downloads.
     *
     * Every ViewModel that writes either list takes its favourites through this, so the
     * "downloaded wins" invariant holds no matter which screen the user is on.
     */
    val favoriteDownloadGate: FavoriteDownloadGate by lazy {
        FavoriteDownloadGate(
            favorites = favoriteRepository,
            favoriteDao = database.favoriteDao(),
            downloadDao = database.downloadDao(),
            settings = settingsRepository,
        )
    }

    val historyRepository: HistoryRepository by lazy {
        HistoryRepository(database.historyDao())
    }

    val imageDownloader: ImageDownloader by lazy {
        ImageDownloader(context = appContext, okHttpClient = { okHttpClient })
    }

    /** Buckets that decide which gallery album a download lands in. */
    val downloadCollectionRepository: DownloadCollectionRepository by lazy {
        DownloadCollectionRepository(database.downloadCollectionDao())
    }

    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(
            dao = database.downloadDao(),
            queue = downloadQueue,
        )
    }

    /**
     * Application-scoped so downloads survive the screen that started them.
     *
     * A queue owned by a ViewModel would be cancelled the moment the user navigates away,
     * which is precisely when a background transfer should keep going.
     */
    private val downloadQueue: DownloadQueue by lazy {
        DownloadQueue(
            dao = database.downloadDao(),
            downloader = imageDownloader,
            collections = downloadCollectionRepository,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            // Rule 2: a finished download drops the matching favourite. Passed as a lambda
            // so the queue holds no reference back to the gate's dependencies beyond this.
        ) { postId -> favoriteDownloadGate.afterDownloadSucceeded(postId) }
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository.create(appContext)
    }

    // --- Updates ---------------------------------------------------------------

    private val updateApi: UpdateApi by lazy {
        YandeNetworkModule.createUpdateService()
    }

    val updateManager: UpdateManager by lazy {
        UpdateManager(
            context = appContext,
            api = updateApi,
            okHttpClient = { okHttpClient },
        )
    }

    val imageCacheManager: ImageCacheManager by lazy {
        ImageCacheManager(appContext)
    }

    val blacklistRepository: BlacklistRepository by lazy {
        BlacklistRepository.create(appContext)
    }

    val searchHistoryRepository: SearchHistoryRepository by lazy {
        SearchHistoryRepository.create(appContext)
    }
}
