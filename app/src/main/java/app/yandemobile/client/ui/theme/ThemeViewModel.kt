package app.yandemobile.client.ui.theme

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.ContentFilter
import app.yandemobile.client.core.data.BlacklistRepository
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.data.FavoriteDownloadGate
import app.yandemobile.client.core.data.GridStyle
import app.yandemobile.client.core.data.ImageCacheProfile
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.data.ThemeMode
import app.yandemobile.client.core.model.LoadProgress
import app.yandemobile.client.core.model.RevealGlare
import app.yandemobile.client.core.model.RevealGlareColor
import app.yandemobile.client.core.database.DatabaseBackup
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.util.ImageCacheManager
import app.yandemobile.client.core.util.ImageLoaderProvider
import app.yandemobile.client.core.util.StorageUsageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything the shell and the settings screen need.
 *
 * Grouped into one ViewModel because all of it is process-wide appearance or storage state;
 * splitting per preference would mean several ViewModels opening the same DataStore.
 */
data class AppSettingsUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val gridStyle: GridStyle = GridStyle.STAGGERED,
    val gridSpacing: Int = SettingsRepository.DEFAULT_GRID_SPACING,
    val contentFilter: ContentFilter = ContentFilter.SAFE,
    /** Fallback quality the detail pager opens with. */
    val imageQuality: ImageQuality = ImageQuality.SAMPLE,
    /** Quality used by the browsing grid. */
    val gridQuality: ImageQuality = ImageQuality.SAMPLE,
    /** Which rendition a download saves; original unless the user chooses otherwise. */
    val downloadQuality: ImageQuality = ImageQuality.ORIGINAL,
    /** Current image cache usage, refreshed on demand. */
    val cacheStats: ImageCacheManager.CacheStats = ImageCacheManager.CacheStats(0, 0),
    val isClearingCache: Boolean = false,
    /** Disk ceiling the user selected for the image cache. */
    val imageCacheProfile: ImageCacheProfile = ImageCacheProfile.DEFAULT,
    /**
     * How much the image cache actually got on this device.
     *
     * Differs from the profile's nominal value when the disk is nearly full and
     * [ImageCacheProfile.resolveBytes] capped it. The settings row shows this figure only in
     * that case, so what the user reads is what the cache enforces.
     */
    val imageCacheEffectiveBytes: Long = 0L,
    /** Storage the app has actually spent: downloads plus the database. */
    val storageUsage: StorageUsageManager.StorageUsage =
        StorageUsageManager.StorageUsage(0, 0),
    /**
     * Which profile is waiting for the user to confirm it.
     *
     * Non-null only when the selection would claim more than half of the device's free
     * space. The picker is shown but not applied, the same way the content filter gates a
     * widening behind a dialog rather than writing it on a stray tap.
     */
    val pendingImageCacheProfile: ImageCacheProfile? = null,
    /** Tags excluded from every request; empty means no filtering. */
    val blockedTags: List<String> = emptyList(),
    /** True when a restorable database snapshot exists on disk. */
    val hasDatabaseBackup: Boolean = false,
    /** Collections a download can be filed into; the default is always present. */
    val downloadCollections: List<DownloadCollection> = emptyList(),
    /** Where a plain download tap saves. */
    val downloadCollectionId: Long = 0L,
    /**
     * Download beats favourite: a downloaded post cannot be favourited.
     *
     * False on a fresh install, which is the original coexisting behaviour.
     */
    val favoriteDownloadExclusive: Boolean = false,
    /**
     * One-shot prompt shown after the mode is enabled and conflicting favourites were
     * removed. Null when nothing was cleaned up, so there is nothing to say.
     */
    val exclusiveCleanupNotice: String? = null,
    /**
     * Whether followed artists are polled for new works.
     *
     * Off on a fresh install: each check is one request per followed artist, so it is a
     * cost the user has to opt into. See [SettingsRepository.checkArtistUpdates].
     */
    val checkArtistUpdates: Boolean = false,
    /**
     * Whether the detail page shows a cheap rendition first and swaps in the chosen one.
     *
     * Off on a fresh install: the enabled path fetches the chosen rendition in the
     * background while a cheaper one is on screen, so it spends more data than the plain
     * load. Opt-in keeps that cost something the user asked for.
     */
    val progressiveDetailLoad: Boolean = false,
    /**
     * How the "picture just arrived" glare looks. See [RevealGlare].
     *
     * Provided over composition so the tiles and the detail page can read it without every
     * screen threading it down - see
     * [app.yandemobile.client.ui.components.LocalRevealGlare].
     */
    val revealGlare: RevealGlare = RevealGlare(),
    /**
     * How the "bytes are still arriving" bar looks. See [LoadProgress].
     *
     * Independent of [revealGlare]: switching this off leaves the reveal animation alone.
     */
    val loadProgress: LoadProgress = LoadProgress(),
) {
    val downloadCollectionName: String
        get() = downloadCollections.firstOrNull { it.id == downloadCollectionId }?.name
            ?: DownloadCollectionEntity.DEFAULT_DISPLAY_NAME
}

class ThemeViewModel(
    private val settings: SettingsRepository,
    private val cacheManager: ImageCacheManager,
    private val imageLoaderProvider: ImageLoaderProvider,
    private val storageUsageManager: StorageUsageManager,
    private val blacklist: BlacklistRepository,
    private val downloadCollections: DownloadCollectionRepository,
    private val favoriteDownloadGate: FavoriteDownloadGate,
    private val appContext: Context,
) : ViewModel() {

    private val cacheStats = MutableStateFlow(ImageCacheManager.CacheStats(0, 0))
    private val clearingCache = MutableStateFlow(false)
    private val storageUsage = MutableStateFlow(StorageUsageManager.StorageUsage(0, 0))
    private val hasBackup = MutableStateFlow(DatabaseBackup.hasBackup(appContext))

    /**
     * One-shot notice shown after turning the exclusive mode on with conflicts present.
     *
     * Held here because the switch lives in settings: the cleanup happens inside the gate,
     * and the only thing left to do is report what it removed.
     */
    private val exclusiveNotice = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AppSettingsUiState> =
        combine(
            settings.themeMode,
            settings.dynamicColor,
            settings.gridStyle,
            settings.gridSpacing,
        ) { theme, dynamic, style, spacing ->
            AppSettingsUiState(
                themeMode = theme,
                dynamicColor = dynamic,
                gridStyle = style,
                gridSpacing = spacing,
            )
        }.combine(settings.contentFilter) { state, filter ->
            state.copy(contentFilter = filter)
        }.combine(settings.imageQuality) { state, quality ->
            state.copy(imageQuality = quality)
        }.combine(settings.gridQuality) { state, quality ->
            state.copy(gridQuality = quality)
        }.combine(settings.downloadQuality) { state, quality ->
            state.copy(downloadQuality = quality)
        }.combine(cacheStats) { state, stats ->
            state.copy(cacheStats = stats)
        }.combine(clearingCache) { state, clearing ->
            state.copy(isClearingCache = clearing)
        }.combine(settings.imageCacheProfile) { state, profile ->
            state.copy(
                imageCacheProfile = profile,
                // Resolved here rather than in the UI so the row, the picker and the loader
                // all read the same number from the same place.
                imageCacheEffectiveBytes = ImageCacheProfile.resolveBytes(
                    profile,
                    imageLoaderProvider.freeDiskBytes(),
                ),
            )
        }.combine(storageUsage) { state, usage ->
            state.copy(storageUsage = usage)
        }.combine(blacklist.observeBlocked) { state, blocked ->
            state.copy(blockedTags = blocked)
        }.combine(hasBackup) { state, backup ->
            state.copy(hasDatabaseBackup = backup)
        }.combine(downloadCollections.observeCollections()) { state, collections ->
            state.copy(downloadCollections = collections)
        }.combine(settings.downloadCollection) { state, collectionId ->
            // Validate against the live list: a collection deleted on another screen would
            // otherwise leave the settings row naming something that no longer exists.
            val resolved = state.downloadCollections
                .firstOrNull { it.id == collectionId }
                ?.id
                ?: 0L
            state.copy(downloadCollectionId = resolved)
        }.combine(settings.favoriteDownloadExclusive) { state, exclusive ->
            state.copy(favoriteDownloadExclusive = exclusive)
        }.combine(exclusiveNotice) { state, notice ->
            // Reported through the same state rather than a separate channel: the settings
            // screen already renders snackbars from here.
            state.copy(exclusiveCleanupNotice = notice)
        }.combine(settings.checkArtistUpdates) { state, enabled ->
            state.copy(checkArtistUpdates = enabled)
        }.combine(settings.progressiveDetailLoad) { state, enabled ->
            state.copy(progressiveDetailLoad = enabled)
        }.combine(settings.revealGlare) { state, glare ->
            state.copy(revealGlare = glare)
        }.combine(settings.loadProgress) { state, progress ->
            state.copy(loadProgress = progress)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = AppSettingsUiState(),
        )

    init {
        refreshCacheStats()
        refreshStorageUsage()
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settings.setDynamicColor(enabled) }
    }

    fun setGridStyle(style: GridStyle) {
        viewModelScope.launch { settings.setGridStyle(style) }
    }

    fun setGridSpacing(dp: Int) {
        viewModelScope.launch { settings.setGridSpacing(dp) }
    }

    fun setContentFilter(filter: ContentFilter) {
        viewModelScope.launch { settings.setContentFilter(filter) }
    }

    fun setImageQuality(quality: ImageQuality) {
        viewModelScope.launch { settings.setImageQuality(quality) }
    }

    fun setGridQuality(quality: ImageQuality) {
        viewModelScope.launch { settings.setGridQuality(quality) }
    }

    fun setDownloadQuality(quality: ImageQuality) {
        viewModelScope.launch { settings.setDownloadQuality(quality) }
    }

    fun setDownloadCollection(id: Long) {
        viewModelScope.launch { settings.setDownloadCollection(id) }
    }

    /**
     * Turns the mutual-exclusion mode on or off.
     *
     * Everything of substance happens in [FavoriteDownloadGate]: it persists the flag and,
     * when turning the mode *on*, deletes favourites whose post is already downloaded
     * (rule 3). Download rows and the files on disk are never touched.
     *
     * The user has already confirmed the intent by the time this runs — the switch opens a
     * dialog rather than writing directly. The notice below is therefore *not* a warning but
     * a report, and only appears when the cleanup actually removed something; a device with
     * no conflicts has nothing to report.
     */
    fun setFavoriteDownloadExclusive(enabled: Boolean) {
        viewModelScope.launch {
            val change = favoriteDownloadGate.setExclusive(enabled)
            exclusiveNotice.value = if (change.purged > 0) EXCLUSIVE_CLEANUP_NOTICE else null
        }
    }

    /** Turns the artist update check on or off. */
    fun setCheckArtistUpdates(enabled: Boolean) {
        viewModelScope.launch { settings.setCheckArtistUpdates(enabled) }
    }

    /** Turns the detail page's cheap-first, sharp-later load on or off. */
    fun setProgressiveDetailLoad(enabled: Boolean) {
        viewModelScope.launch { settings.setProgressiveDetailLoad(enabled) }
    }

    /** Picks the glare's colour family. */
    fun setGlareColor(color: RevealGlareColor) {
        viewModelScope.launch { settings.setGlareColor(color) }
    }

    /** Sets how strong the glare is, 0..1. */
    fun setGlareIntensity(intensity: Float) {
        viewModelScope.launch { settings.setGlareIntensity(intensity) }
    }

    /** Sets how wide the glare's band is, 0..1. */
    fun setGlareWidth(width: Float) {
        viewModelScope.launch { settings.setGlareWidth(width) }
    }

    /** Turns the loading progress bar on or off. */
    fun setLoadProgressEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setLoadProgressEnabled(enabled) }
    }

    /** Picks the bar's colour. Null follows the glare's colour. */
    fun setLoadProgressColor(color: RevealGlareColor?) {
        viewModelScope.launch { settings.setLoadProgressColor(color) }
    }

    /** Sets how thick the bar is, in dp. */
    fun setLoadProgressThickness(thicknessDp: Float) {
        viewModelScope.launch { settings.setLoadProgressThickness(thicknessDp) }
    }

    /** Sets the ring's diameter, in dp. */
    fun setLoadProgressRingSize(sizeDp: Float) {
        viewModelScope.launch { settings.setLoadProgressRingSize(sizeDp) }
    }

    /** Clears the one-shot cleanup notice once it has been shown. */
    fun consumeExclusiveNotice() {
        exclusiveNotice.value = null
    }

    /**
     * Recomputes cache usage.
     *
     * Called on open and after a clear rather than observed continuously: measuring walks
     * the cache directory, and nothing else changes the cache size while the settings
     * screen is visible.
     */
    fun refreshCacheStats() {
        viewModelScope.launch { cacheStats.value = cacheManager.stats() }
    }

    fun clearCache() {
        if (clearingCache.value) return
        viewModelScope.launch {
            clearingCache.value = true
            cacheManager.clear()
            // Measured after the clear so the row shows the real post-clear figure rather
            // than a hard-coded zero that might not match the filesystem.
            cacheStats.value = cacheManager.stats()
            clearingCache.value = false
        }
    }

    /**
     * Selects a disk budget for the image cache.
     *
     * One path, deliberately. An earlier draft held the choice back behind a confirmation
     * when it would claim more than half the free space; that asked the user to arbitrate a
     * number they had no way to judge. Instead the profile is a *maximum* which
     * [ImageCacheProfile.resolveBytes] quietly caps on a full device, so there is nothing to
     * confirm - and no way to pick a setting that fills the disk.
     *
     * The loader rebuild this triggers is what makes the change take effect: `DiskCache`
     * cannot be resized in place, so [ImageLoaderProvider] replaces it. That runs after the
     * picker has already closed, so the user sees no delay.
     *
     * The preference is written first: a process death between the write and the rebuild
     * then still leaves the next start adopting the chosen profile.
     */
    fun setImageCacheProfile(profile: ImageCacheProfile) {
        viewModelScope.launch {
            settings.setImageCacheProfile(profile)

            val free = imageLoaderProvider.freeDiskBytes()
            imageLoaderProvider.applyDiskBudget(
                ImageCacheProfile.resolveBytes(profile, free),
            )

            // Re-measured after the rebuild: the new disk cache reports its own ceiling, and
            // shrinking will have evicted whatever no longer fits.
            cacheStats.value = cacheManager.stats()
        }
    }

    /**
     * Recomputes how much storage the app is using.
     *
     * Separate from [refreshCacheStats] because the two answer different questions: cache is
     * space that can be reclaimed, storage is space the user has spent. Both are refreshed
     * on entering settings for the same reason - nothing changes them while the screen is
     * visible, and measuring walks the filesystem.
     */
    fun refreshStorageUsage() {
        viewModelScope.launch { storageUsage.value = storageUsageManager.measure() }
    }

    fun blockTag(tag: String) {
        viewModelScope.launch { blacklist.add(tag) }
    }

    fun unblockTag(tag: String) {
        viewModelScope.launch { blacklist.remove(tag) }
    }

    fun clearBlacklist() {
        viewModelScope.launch { blacklist.clear() }
    }

    /**
     * Writes a fresh database snapshot.
     *
     * Exposed so a user can take a backup before something risky (a big release, a device
     * transfer) instead of relying only on the one taken at install time.
     */
    fun backupDatabase() {
        viewModelScope.launch {
            // Copies the database file, so it must not run on the main thread.
            hasBackup.value = withContext(Dispatchers.IO) {
                DatabaseBackup.snapshot(appContext)
            }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /**
         * Shown once after enabling the mode when conflicts were found.
         *
         * Spells out that only favourite records were removed and the downloaded files
         * are untouched, because "已自动清理" on its own reads as if files may have gone.
         */
        const val EXCLUSIVE_CLEANUP_NOTICE =
            "已开启收藏与下载互斥模式，检测到部分图片已下载且同时存在于收藏列表，" +
                "已自动清理这些收藏记录，下载文件不会受到影响。"

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                ThemeViewModel(
                    settings = app.container.settingsRepository,
                    cacheManager = app.container.imageCacheManager,
                    imageLoaderProvider = app.container.imageLoaderProvider,
                    storageUsageManager = app.container.storageUsageManager,
                    blacklist = app.container.blacklistRepository,
                    downloadCollections = app.container.downloadCollectionRepository,
                    favoriteDownloadGate = app.container.favoriteDownloadGate,
                    appContext = app.applicationContext,
                )
            }
        }
    }
}
