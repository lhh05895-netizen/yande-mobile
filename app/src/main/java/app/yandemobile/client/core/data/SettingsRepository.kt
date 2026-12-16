package app.yandemobile.client.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.LoadProgress
import app.yandemobile.client.core.model.Rating
import app.yandemobile.client.core.model.RevealGlare
import app.yandemobile.client.core.model.RevealGlareColor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** How the app picks its colour scheme. */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    /** Dark with a pure-black background, for OLED panels. */
    AMOLED,
    ;

    val isDark: Boolean get() = this != LIGHT

    companion object {
        fun fromStorage(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

/** Which ratings the client is allowed to request. */
enum class ContentFilter {
    SAFE,
    SAFE_AND_QUESTIONABLE,
    ALL,
    /** Everything except safe; the inverse of [SAFE]. */
    QUESTIONABLE_AND_EXPLICIT,
    ;

    /**
     * Whether a post with [rating] may be shown under this filter.
     *
     * Needed because the popular endpoints ignore every query parameter, so the gate has to
     * be applied to the response instead of the request. Unknown ratings are rejected: a
     * post whose rating could not be parsed is not safe to show under a restricted filter.
     */
    fun permits(rating: Rating): Boolean = when (this) {
        SAFE -> rating == Rating.SAFE
        SAFE_AND_QUESTIONABLE -> rating != Rating.EXPLICIT
        ALL -> true
        QUESTIONABLE_AND_EXPLICIT -> rating != Rating.SAFE
    }

    /**
     * Whether moving from [from] to this filter admits more content than before.
     *
     * Expressed as "which ratings are newly allowed" instead of comparing ordinal values.
     * The enum is not a single axis - [QUESTIONABLE_AND_EXPLICIT] sits beside [SAFE] rather
     * than above it - so declaration order would answer questions nobody asked.
     */
    fun widens(from: ContentFilter): Boolean {
        if (this == from) return false
        // Anything that starts admitting EXPLICIT is the case worth confirming.
        val admitsExplicitNow = this != SAFE && this != SAFE_AND_QUESTIONABLE
        val admittedExplicitBefore = from != SAFE && from != SAFE_AND_QUESTIONABLE
        if (admitsExplicitNow && !admittedExplicitBefore) return true

        // Selecting the sensitive-only view also deserves a confirmation, because it hides
        // everything the user was looking at a moment ago. Equality was already excluded.
        return this == QUESTIONABLE_AND_EXPLICIT
    }

    companion object {
        fun fromStorage(raw: String?): ContentFilter =
            entries.firstOrNull { it.name == raw } ?: SAFE
    }
}

/** Layout of the discovery grid. */
enum class GridStyle {
    TWO_COLUMNS,
    THREE_COLUMNS,
    STAGGERED,
    ;

    companion object {
        fun fromStorage(raw: String?): GridStyle =
            entries.firstOrNull { it.name == raw } ?: STAGGERED
    }
}

/**
 * User preferences that must survive restarts.
 *
 * DataStore rather than SharedPreferences: several of these are read during the very first
 * composition (theme, grid layout), and DataStore keeps that read off the main thread while
 * still returning a cached value immediately after the first emission.
 */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    val themeMode: Flow<ThemeMode> = dataStore.data
        .map { ThemeMode.fromStorage(it[KEY_THEME_MODE]) }

    val dynamicColor: Flow<Boolean> = dataStore.data
        .map { it[KEY_DYNAMIC_COLOR] ?: false }

    val gridStyle: Flow<GridStyle> = dataStore.data
        .map { GridStyle.fromStorage(it[KEY_GRID_STYLE]) }

    /** Gap between grid cells, in dp. */
    val gridSpacing: Flow<Int> = dataStore.data
        .map { it[KEY_GRID_SPACING] ?: DEFAULT_GRID_SPACING }

    /**
     * Quality used by the detail pager; persisted so the choice sticks between sessions.
     *
     * This is the *fallback* the pager opens with. The toolbar toggle changes it for the
     * current session only, so a one-off peek at a full-size image does not silently raise
     * the data cost of every later visit.
     */
    val imageQuality: Flow<ImageQuality> = dataStore.data
        .map { prefs ->
            val raw = prefs[KEY_IMAGE_QUALITY]
            ImageQuality.entries.firstOrNull { it.name == raw } ?: ImageQuality.SAMPLE
        }

    /**
     * Quality used by the browsing grid.
     *
     * Separate from [imageQuality] on purpose: the grid loads dozens of images per scroll
     * while the pager loads one, so they deserve independent trade-offs. `SAMPLE` is the
     * default because `PREVIEW` is only 150px wide and looks soft in a ~500px cell.
     */
    val gridQuality: Flow<ImageQuality> = dataStore.data
        .map { prefs ->
            val raw = prefs[KEY_GRID_QUALITY]
            ImageQuality.entries.firstOrNull { it.name == raw } ?: ImageQuality.SAMPLE
        }

    /**
     * Which rendition a download actually saves.
     *
     * Kept separate from [gridQuality] and [imageQuality] because it answers a different
     * question: those two trade bytes for how something *looks on screen*, while this one
     * decides what ends up on the user's disk for good. Downloading is also irreversible in
     * a way browsing is not - a soft file is a wasted download, and a huge one is wasted
     * storage.
     *
     * `ORIGINAL` stays the default so the choice is not silently changed for anyone who
     * already relies on getting the untouched file.
     */
    val downloadQuality: Flow<ImageQuality> = dataStore.data
        .map { prefs ->
            val raw = prefs[KEY_DOWNLOAD_QUALITY]
            ImageQuality.entries.firstOrNull { it.name == raw } ?: ImageQuality.ORIGINAL
        }

    /**
     * Which ratings may be requested.
     *
     * Defaults to safe-only. The two broader modes are opt-in because they change what the
     * app shows, and the UI asks for confirmation before enabling them.
     */
    val contentFilter: Flow<ContentFilter> = dataStore.data
        .map { ContentFilter.fromStorage(it[KEY_CONTENT_FILTER]) }

    /**
     * Collection a plain download tap files the image into.
     *
     * Stored as the id rather than the name so renaming a collection does not silently
     * reset the preference. It is still validated at use time: a collection deleted on
     * another screen leaves a dangling id here, and the caller falls back to the default.
     */
    val downloadCollection: Flow<Long> = dataStore.data
        .map { it[KEY_DOWNLOAD_COLLECTION] ?: DownloadCollectionEntity.DEFAULT_COLLECTION_ID }

    /**
     * Folder a plain favourite tap files the post into.
     *
     * The twin of [downloadCollection]: both exist so a tap-shortcut has a remembered
     * destination and the long-press picker is only needed when the user wants a *different*
     * one. Defaults to the built-in bucket, which is where an unfiled favourite lives.
     *
     * Validated at use time rather than trusted: a folder deleted on the favourites screen
     * leaves a dangling id here.
     */
    val favoriteFolder: Flow<Long> = dataStore.data
        .map { it[KEY_FAVORITE_FOLDER] ?: FavoriteFolderEntity.DEFAULT_FOLDER_ID }

    /**
     * Whether a post may be both favourited and downloaded.
     *
     * Off by default, which is the original behaviour: the two features are independent
     * lists and a post can be in both. Turning it on makes downloading win — see
     * [app.yandemobile.client.core.data.FavoriteDownloadGate], which is the only place the
     * rule is enforced.
     */
    val favoriteDownloadExclusive: Flow<Boolean> = dataStore.data
        .map { it[KEY_FAVORITE_DOWNLOAD_EXCLUSIVE] ?: false }

    /**
     * How much disk the image cache may occupy.
     *
     * A preference rather than a constant because the right answer depends on the device
     * and on how the user browses: someone who opens the app twice a day wants the cache to
     * keep their last session warm, someone on a 32 GB phone would rather have the space
     * back.
     */
    val imageCacheProfile: Flow<ImageCacheProfile> = dataStore.data
        .map { ImageCacheProfile.fromStorage(it[KEY_IMAGE_CACHE_PROFILE]) }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setGridStyle(style: GridStyle) {
        dataStore.edit { it[KEY_GRID_STYLE] = style.name }
    }

    suspend fun setGridSpacing(dp: Int) {
        dataStore.edit { it[KEY_GRID_SPACING] = dp.coerceIn(MIN_GRID_SPACING, MAX_GRID_SPACING) }
    }

    suspend fun setImageQuality(quality: ImageQuality) {
        dataStore.edit { it[KEY_IMAGE_QUALITY] = quality.name }
    }

    suspend fun setGridQuality(quality: ImageQuality) {
        dataStore.edit { it[KEY_GRID_QUALITY] = quality.name }
    }

    suspend fun setDownloadQuality(quality: ImageQuality) {
        dataStore.edit { it[KEY_DOWNLOAD_QUALITY] = quality.name }
    }

    suspend fun setContentFilter(filter: ContentFilter) {
        dataStore.edit { it[KEY_CONTENT_FILTER] = filter.name }
    }

    suspend fun setDownloadCollection(id: Long) {
        dataStore.edit { it[KEY_DOWNLOAD_COLLECTION] = id }
    }

    suspend fun setFavoriteFolder(id: Long) {
        dataStore.edit { it[KEY_FAVORITE_FOLDER] = id }
    }

    suspend fun setFavoriteDownloadExclusive(enabled: Boolean) {
        dataStore.edit { it[KEY_FAVORITE_DOWNLOAD_EXCLUSIVE] = enabled }
    }

    /**
     * Whether to poll the site for new works by followed artists.
     *
     * Off by default, because turning it on is not free: each check costs one `tag.json`
     * request **per followed artist**. A user with eighty artists would be sending eighty
     * requests every time they opened the artist tab, which is neither invisible nor polite
     * to the site. Making it opt-in means the cost is only ever paid by someone who asked
     * for the feature and can turn it back off.
     */
    val checkArtistUpdates: Flow<Boolean> = dataStore.data
        .map { it[KEY_CHECK_ARTIST_UPDATES] ?: false }

    /**
     * Whether the detail page shows a cheap rendition first and swaps in the chosen one.
     *
     * Off by default, and that matters: the enabled path downloads the chosen rendition in
     * the background *while* a cheaper one is already on screen, which is extra bytes on a
     * metered connection. On a fast network the user sees the sharp image anyway and the
     * fallback would just be a blur that flashes past. So it is a switch rather than the
     * default behaviour, and the enabled path only ever adds work, never removes it.
     *
     * See [app.yandemobile.client.core.util.ImagePreloader].
     */
    val progressiveDetailLoad: Flow<Boolean> = dataStore.data
        .map { it[KEY_PROGRESSIVE_DETAIL_LOAD] ?: false }

    suspend fun setCheckArtistUpdates(enabled: Boolean) {
        dataStore.edit { it[KEY_CHECK_ARTIST_UPDATES] = enabled }
    }

    suspend fun setProgressiveDetailLoad(enabled: Boolean) {
        dataStore.edit { it[KEY_PROGRESSIVE_DETAIL_LOAD] = enabled }
    }

    /**
     * How the "picture just arrived" glare looks.
     *
     * Three keys read as one value: the enum name, and two 0..1 floats. They are stored
     * separately because each is edited from its own control in the settings sheet, but
     * nothing reads them one at a time - see [RevealGlare].
     */
    val revealGlare: Flow<RevealGlare> = dataStore.data
        .map { prefs ->
            RevealGlare.fromStorage(
                colorRaw = prefs[KEY_GLARE_COLOR],
                intensityRaw = prefs[KEY_GLARE_INTENSITY],
                widthRaw = prefs[KEY_GLARE_WIDTH],
            )
        }

    suspend fun setGlareColor(color: RevealGlareColor) {
        dataStore.edit { it[KEY_GLARE_COLOR] = color.name }
    }

    suspend fun setGlareIntensity(intensity: Float) {
        dataStore.edit { it[KEY_GLARE_INTENSITY] = intensity.coerceIn(0f, 1f) }
    }

    suspend fun setGlareWidth(width: Float) {
        dataStore.edit { it[KEY_GLARE_WIDTH] = width.coerceIn(0f, 1f) }
    }

    /**
     * How the "bytes are still arriving" bar looks.
     *
     * Independent of the glare: turning this off leaves the reveal animation untouched.
     * See [LoadProgress].
     */
    val loadProgress: Flow<LoadProgress> = dataStore.data
        .map { prefs ->
            LoadProgress.fromStorage(
                enabledRaw = prefs[KEY_PROGRESS_ENABLED],
                colorRaw = prefs[KEY_PROGRESS_COLOR],
                thicknessRaw = prefs[KEY_PROGRESS_THICKNESS],
                ringSizeRaw = prefs[KEY_PROGRESS_RING_SIZE],
            )
        }

    suspend fun setLoadProgressEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_PROGRESS_ENABLED] = enabled }
    }

    /** @param color null to follow the glare's colour. */
    suspend fun setLoadProgressColor(color: RevealGlareColor?) {
        dataStore.edit {
            if (color == null) it.remove(KEY_PROGRESS_COLOR) else it[KEY_PROGRESS_COLOR] = color.name
        }
    }

    suspend fun setLoadProgressThickness(thicknessDp: Float) {
        dataStore.edit {
            it[KEY_PROGRESS_THICKNESS] = thicknessDp.coerceIn(
                LoadProgress.MIN_THICKNESS_DP,
                LoadProgress.MAX_THICKNESS_DP,
            )
        }
    }

    suspend fun setLoadProgressRingSize(sizeDp: Float) {
        dataStore.edit {
            it[KEY_PROGRESS_RING_SIZE] = sizeDp.coerceIn(
                LoadProgress.MIN_RING_SIZE_DP,
                LoadProgress.MAX_RING_SIZE_DP,
            )
        }
    }

    suspend fun setImageCacheProfile(profile: ImageCacheProfile) {
        dataStore.edit { it[KEY_IMAGE_CACHE_PROFILE] = profile.name }
    }

    companion object {
        /**
         * Must match the name passed to [preferencesDataStore]. Creating two DataStore
         * instances over the same file throws at runtime, so the name lives here and the
         * delegate below reads it.
         */
        const val PREFERENCES_NAME = "settings"

        const val DEFAULT_GRID_SPACING = 8
        const val MIN_GRID_SPACING = 2
        const val MAX_GRID_SPACING = 16

        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_IMAGE_QUALITY = stringPreferencesKey("image_quality")
        private val KEY_GRID_QUALITY = stringPreferencesKey("grid_quality")
    private val KEY_DOWNLOAD_QUALITY = stringPreferencesKey("download_quality")
        private val KEY_CONTENT_FILTER = stringPreferencesKey("content_filter")
        private val KEY_DOWNLOAD_COLLECTION = longPreferencesKey("download_collection")
        private val KEY_FAVORITE_FOLDER = longPreferencesKey("favorite_folder")
        private val KEY_FAVORITE_DOWNLOAD_EXCLUSIVE =
            booleanPreferencesKey("favorite_download_exclusive")
        private val KEY_CHECK_ARTIST_UPDATES = booleanPreferencesKey("check_artist_updates")
        private val KEY_PROGRESSIVE_DETAIL_LOAD =
            booleanPreferencesKey("progressive_detail_load")
        private val KEY_GLARE_COLOR = stringPreferencesKey("reveal_glare_color")
        private val KEY_GLARE_INTENSITY = floatPreferencesKey("reveal_glare_intensity")
        private val KEY_GLARE_WIDTH = floatPreferencesKey("reveal_glare_width")
        private val KEY_PROGRESS_ENABLED = booleanPreferencesKey("load_progress_enabled")
        private val KEY_PROGRESS_COLOR = stringPreferencesKey("load_progress_color")
        private val KEY_PROGRESS_THICKNESS = floatPreferencesKey("load_progress_thickness")
        private val KEY_PROGRESS_RING_SIZE = floatPreferencesKey("load_progress_ring_size")
        private val KEY_GRID_STYLE = stringPreferencesKey("grid_style")
        private val KEY_GRID_SPACING = intPreferencesKey("grid_spacing")
        private val KEY_IMAGE_CACHE_PROFILE = stringPreferencesKey("image_cache_profile")

        /** Uses the singleton DataStore, so calling this twice is safe. */
        fun create(context: Context): SettingsRepository =
            SettingsRepository(context.applicationContext.settingsDataStore)

        /**
         * The shared preferences file, for other repositories that keep their data here.
         *
         * Exposed instead of each repository creating its own DataStore: two DataStore
         * instances over the same file throw at runtime.
         */
        fun dataStoreOf(context: Context): DataStore<Preferences> =
            context.applicationContext.settingsDataStore
    }
}

/** DataStore instance is a process-wide singleton, so it must not be created twice. */
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SettingsRepository.PREFERENCES_NAME,
)
