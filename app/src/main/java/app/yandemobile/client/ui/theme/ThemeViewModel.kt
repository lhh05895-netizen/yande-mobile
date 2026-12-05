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
)

class ThemeViewModel(
    private val settings: SettingsRepository,
    private val cacheManager: ImageCacheManager,
    private val blacklist: BlacklistRepository,
    private val appContext: Context,
) : ViewModel() {

    private val cacheStats = MutableStateFlow(ImageCacheManager.CacheStats(0, 0))
    private val clearingCache = MutableStateFlow(false)
    private val hasBackup = MutableStateFlow(DatabaseBackup.hasBackup(appContext))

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

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                ThemeViewModel(
                    settings = app.container.settingsRepository,
                    cacheManager = app.container.imageCacheManager,
                    blacklist = app.container.blacklistRepository,
                    appContext = app.applicationContext,
                )
            }
        }
    }
}
