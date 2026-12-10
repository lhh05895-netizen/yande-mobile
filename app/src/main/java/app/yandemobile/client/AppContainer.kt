package app.yandemobile.client

import android.content.Context
import app.yandemobile.client.core.data.ArtistIdentityResolver
import app.yandemobile.client.core.data.ArtistRepository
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
import app.yandemobile.client.core.network.ConnectionWarmer
import app.yandemobile.client.core.network.YandeApiService
import app.yandemobile.client.core.network.YandeNetworkModule
import app.yandemobile.client.core.util.DownloadedFileStore
import app.yandemobile.client.core.util.ImageCacheManager
import app.yandemobile.client.core.util.ImageDownloader
import app.yandemobile.client.core.util.ImageLoaderProvider
import app.yandemobile.client.core.util.StorageUsageManager
import app.yandemobile.client.core.update.UpdateApi
import app.yandemobile.client.core.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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

    val postRepository: PostRepository by lazy {
        PostRepository(api = apiService, warmer = connectionWarmer)
    }

    /**
     * Opens the image host's TLS connection ahead of the first picture.
     *
     * Lives here rather than in a ViewModel because it must outlive every screen and be
     * shared by all of them: the connection it creates is what the next screen's images
     * reuse, and a per-screen instance would warm the same host repeatedly while learning
     * nothing from the previous one.
     */
    val connectionWarmer: ConnectionWarmer by lazy {
        ConnectionWarmer(client = { okHttpClient })
    }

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
     * Saved artists and their personal style notes.
     *
     * Deliberately independent of [favoriteRepository]: following an artist and
     * favouriting a picture are separate decisions, and neither list knows about the other.
     */
    val artistRepository: ArtistRepository by lazy {
        ArtistRepository(dao = database.favoriteArtistDao())
    }

    /**
     * Answers "who drew this?".
     *
     * Takes [postRepository] because the only authoritative answer is a `/tag.json` lookup;
     * see the class for why `Post.author` cannot be used.
     */
    val artistIdentityResolver: ArtistIdentityResolver by lazy {
        ArtistIdentityResolver(postRepository)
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

    /**
     * Removes downloaded images from the device, and finds them again when they are gone.
     *
     * Shared rather than owned by the repository because it holds nothing but the
     * resolver: the repository needs it to delete, and the reconcile pass needs the same
     * probe, and both must agree on what "present" means.
     */
    val downloadedFileStore: DownloadedFileStore by lazy {
        DownloadedFileStore(appContext)
    }

    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(
            dao = database.downloadDao(),
            queue = downloadQueue,
            files = downloadedFileStore,
        )
    }

    /**
     * Application-scoped so downloads survive the screen that started them.
     *
     * A queue owned by a ViewModel would be cancelled the moment the user navigates away,
     * which is precisely when a background transfer should keep going.
     *
     * Its scope is named because it outlives every screen: rows left RUNNING by a process
     * that was killed have to be adopted as soon as the process starts, not when the user
     * happens to open the downloads screen - see [resumeDownloads].
     */
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val downloadQueue: DownloadQueue by lazy {
        DownloadQueue(
            dao = database.downloadDao(),
            downloader = imageDownloader,
            collections = downloadCollectionRepository,
            scope = downloadScope,
            // Rule 2: a finished download drops the matching favourite. Passed as a lambda
            // so the queue holds no reference back to the gate's dependencies beyond this.
        ) { postId -> favoriteDownloadGate.afterDownloadSucceeded(postId) }
    }

    /**
     * Adopts downloads a previous process left half-done.
     *
     * Called from [YandeApplication.onCreate], i.e. before any screen exists. The queue is
     * application-scoped, so a download can be started from the gallery, the favourites
     * grid or the detail pager and outlive the process: the row is on disk, the job is not.
     * Without this the row stayed RUNNING until the user opened the downloads screen - and
     * a tile on the grid that started it spun forever, while `enqueue` refused the same
     * post as "already handled".
     *
     * Idempotent and cheap when there is nothing pending: one indexed query for
     * `status IN ('PENDING','RUNNING')`, normally returning no rows. The downloads screen
     * keeps its own call as a safety net; [DownloadQueue.resumePending] serialises the two.
     *
     * Deliberately *not* a coroutine started from the lazy initialiser: that would make the
     * first access to [downloadQueue] also its first network touch, and a launch inside a
     * `by lazy` block is a side effect hiding in a getter. Creating the queue is cheap; the
     * adoption is the part that has to happen once per process, so it is spelled out here.
     */
    fun resumeDownloads() {
        downloadScope.launch { downloadQueue.resumePending() }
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

    /**
     * Reports storage the user has actually spent, as opposed to cache they can reclaim.
     *
     * Takes the DAO directly rather than the repository: it needs a one-shot read of every
     * download row, and a repository call would join flows it has no use for.
     */
    val storageUsageManager: StorageUsageManager by lazy {
        StorageUsageManager(
            context = appContext,
            downloadDao = database.downloadDao(),
        )
    }

    /**
     * Builds and swaps the image loader.
     *
     * Shared with [YandeApplication] because Coil's factory hands back the first loader and
     * the settings screen later rebuilds it when the disk budget changes; both must go
     * through one object or the two would keep separate copies of the cache configuration.
     */
    val imageLoaderProvider: ImageLoaderProvider by lazy {
        ImageLoaderProvider(
            context = appContext,
            okHttpClient = { okHttpClient },
        )
    }

    val blacklistRepository: BlacklistRepository by lazy {
        BlacklistRepository.create(appContext)
    }

    val searchHistoryRepository: SearchHistoryRepository by lazy {
        SearchHistoryRepository.create(appContext)
    }
}
