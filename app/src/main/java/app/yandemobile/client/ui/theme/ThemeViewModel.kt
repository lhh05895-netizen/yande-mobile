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
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.data.ThemeMode
import app.yandemobile.client.core.database.DatabaseBackup
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.util.ImageCacheManager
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
    /** Current image cache usage, refreshed on demand. */
    val cacheStats: ImageCacheManager.CacheStats = ImageCacheManager.CacheStats(0, 0),
    val isClearingCache: Boolean = false,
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
) {
    val downloadCollectionName: String
        get() = downloadCollections.firstOrNull { it.id == downloadCollectionId }?.name ?: "默认"
}

class ThemeViewModel(
    private val settings: SettingsRepository,
    private val cacheManager: ImageCacheManager,
    private val blacklist: BlacklistRepository,
    private val downloadCollections: DownloadCollectionRepository,
    private val favoriteDownloadGate: FavoriteDownloadGate,
    private val appContext: Context,
) : ViewModel() {

    private val cacheStats = MutableStateFlow(ImageCacheManager.CacheStats(0, 0))
    private val clearingCache = MutableStateFlow(false)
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
        }.combine(cacheStats) { state, stats ->
            state.copy(cacheStats = stats)
        }.combine(clearingCache) { state, clearing ->
            state.copy(isClearingCache = clearing)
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
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = AppSettingsUiState(),
        )

    init {
        refreshCacheStats()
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
                    blacklist = app.container.blacklistRepository,
                    downloadCollections = app.container.downloadCollectionRepository,
                    favoriteDownloadGate = app.container.favoriteDownloadGate,
                    appContext = app.applicationContext,
                )
            }
        }
    }
}
