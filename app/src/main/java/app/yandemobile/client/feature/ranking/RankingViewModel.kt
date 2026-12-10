package app.yandemobile.client.feature.ranking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.ContentFilter
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteDownloadGate
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.FavoriteRequest
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.RankingKey
import app.yandemobile.client.core.model.RankingPeriod
import app.yandemobile.client.core.network.ApiErrors
import app.yandemobile.client.feature.gallery.QuickActionState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RankingUiState(
    val key: RankingKey = RankingKey.current(RankingPeriod.DAY),
    val posts: List<Post> = emptyList(),
    /**
     * How many entries this period returned but the content filter hid.
     *
     * Shown as a footer when non-zero. Without it a filtered month looks broken rather than
     * filtered: the list ends after a handful of tiles with no explanation, and the missing
     * entries are indistinguishable from a failed load.
     */
    val hiddenByFilter: Int = 0,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isEmpty: Boolean = false,
    /** True once a page has been loaded, so the header can show the period. */
    val hasLoaded: Boolean = false,
    /** Favourite and download flags for the grid's quick actions. */
    val quickActions: QuickActionState = QuickActionState(),
    /** Destinations offered by a long press on a tile's heart. */
    val favoriteFolders: List<FavoriteFolder> = emptyList(),
    /** Destinations offered by a long press on a tile's download button. */
    val downloadCollections: List<DownloadCollection> = emptyList(),
    /** Pre-ticked row in the collection picker. */
    val downloadCollectionId: Long = 0L,
) {
    val title: String get() = key.period.label
    val periodLabel: String get() = key.displayLabel()

    /** Backwards is always available; the site keeps every past period. */
    val canGoPrevious: Boolean get() = !isLoading

    /** Forwards stops at the period currently in progress. */
    val canGoNext: Boolean get() = !isLoading && RankingKey.next(key) != null
}

/**
 * Backs one popular list.
 *
 * Navigation is period-by-period rather than a rolling window: the server computes each
 * calendar period's list and keeps it, so "the week of 24 November" stays browsable after
 * that week ends. A rolling `date:>=` query cannot do that.
 */
class RankingViewModel(
    private val repository: PostRepository,
    private val settings: SettingsRepository,
    private val session: GallerySession,
    private val favorites: FavoriteRepository,
    private val favoriteGate: FavoriteDownloadGate,
    private val downloads: DownloadRepository,
    private val collections: DownloadCollectionRepository,
    initialKey: RankingKey,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RankingUiState(key = initialKey))
    val uiState: StateFlow<RankingUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        load(initialKey)

        // Quick actions need the same favourite/download flags the main grid shows.
        viewModelScope.launch {
            favorites.observeFavoriteIds().collect { ids ->
                _uiState.update { it.copy(quickActions = it.quickActions.copy(favoriteIds = ids)) }
            }
        }
        viewModelScope.launch {
            // Flags only, not full rows - see DownloadRepository.observeDownloadFlags.
            downloads.observeDownloadFlags().collect { flags ->
                _uiState.update {
                    it.copy(
                        quickActions = it.quickActions.copy(
                            downloads = QuickActionState.ofFlags(flags),
                        ),
                    )
                }
            }
        }

        // Destinations for the two long-press pickers on a tile.
        viewModelScope.launch {
            favorites.observeFolders().collect { all ->
                _uiState.update { it.copy(favoriteFolders = all) }
            }
        }
        viewModelScope.launch {
            collections.observeCollections().collect { all ->
                _uiState.update { it.copy(downloadCollections = all) }
            }
        }
        viewModelScope.launch {
            // Derived from the preference AND the collection list together. Validating the
            // stored id against `_uiState.value.downloadCollections` as the preference
            // arrived was a race: on a cold start the list is still empty, every id failed
            // to resolve, and a plain download tap silently landed in the default collection
            // instead of the user's choice. `combine` waits for both first emissions.
            combine(
                settings.downloadCollection,
                collections.observeCollections(),
            ) { stored, all ->
                // Validated against the live list so a deleted collection does not leave the
                // picker ticking a row that no longer exists.
                all.firstOrNull { it.id == stored }?.id
                    ?: DownloadCollectionEntity.DEFAULT_COLLECTION_ID
            }.collect { resolved ->
                _uiState.update { it.copy(downloadCollectionId = resolved) }
            }
        }
    }

    fun toggleFavorite(post: Post) {
        viewModelScope.launch {
            // A filled heart means remove, which the exclusive mode never blocks.
            if (_uiState.value.quickActions.isFavorite(post.id)) {
                favoriteGate.unfavorite(post)
                return@launch
            }
            favoriteGate.favorite(post)
        }
    }

    /**
     * Favourites the post into a specific folder.
     *
     * Idempotent rather than a toggle: the gesture means "file this here", and
     * un-favouriting a post that happened to already be saved would undo the request.
     */
    fun favoriteInto(post: Post, folderId: Long) {
        viewModelScope.launch {
            // Choosing a folder here also makes it the default for plain taps.
            settings.setFavoriteFolder(folderId)

            if (!_uiState.value.quickActions.isFavorite(post.id)) {
                if (favoriteGate.favorite(post) != FavoriteRequest.Saved) return@launch
            }
            favorites.moveToFolder(post.id, folderId)
        }
    }

    fun createFolderAndFavorite(post: Post, name: String) {
        viewModelScope.launch {
            favorites.createFolder(name)
                .onSuccess { folderId ->
                    settings.setFavoriteFolder(folderId)
                    if (!_uiState.value.quickActions.isFavorite(post.id)) {
                        if (favoriteGate.favorite(post) != FavoriteRequest.Saved) return@onSuccess
                    }
                    favorites.moveToFolder(post.id, folderId)
                }
        }
    }

    /** Quick download; destination follows the default collection in settings. */
    fun download(post: Post) {
        viewModelScope.launch {
            val collectionId = settings.downloadCollection.first()
            downloads.enqueue(post, collectionId, quality = settings.downloadQuality.first())
        }
    }

    /** Quick download into an explicitly chosen collection. */
    fun downloadInto(post: Post, collectionId: Long) {
        viewModelScope.launch {
            // Deliberately not saved as the default: this picker is a per-download override.
            // The default is set from the downloads screen or settings, where it is an
            // explicit action rather than a side effect of saving one image.
            val accepted = downloads.enqueue(post, collectionId, quality = settings.downloadQuality.first())
            if (!accepted && downloads.isDownloaded(post.id)) {
                // Already on disk: re-file rather than write a second copy.
                downloads.moveToCollection(post.id, collectionId)
            }
        }
    }

    fun createCollectionAndDownload(post: Post, name: String) {
        viewModelScope.launch {
            collections.createCollection(name).onSuccess { id ->
                // Deliberately not saved as the default: creating a collection from this
                // picker is a per-download override, not an explicit default change.
                val accepted = downloads.enqueue(post, id, quality = settings.downloadQuality.first())
                if (!accepted && downloads.isDownloaded(post.id)) {
                    downloads.moveToCollection(post.id, id)
                }
            }
        }
    }

    /** Switches the period kind, resetting to the current one of that kind. */
    fun selectPeriod(period: RankingPeriod) {
        if (period == _uiState.value.key.period) return
        load(RankingKey.current(period))
    }

    fun goPrevious() {
        load(RankingKey.previous(_uiState.value.key))
    }

    fun goNext() {
        val next = RankingKey.next(_uiState.value.key) ?: return
        load(next)
    }

    /**
     * Jumps to an arbitrary calendar date, keeping the current period kind.
     *
     * The stepper is fine for the last few days but not for "the March 2024 month list",
     * which is otherwise tens of taps. [RankingKey.at] clamps a future date to the current
     * period, so a picker that let one through still lands somewhere valid.
     */
    fun selectDate(year: Int, month: Int, day: Int) {
        load(RankingKey.at(_uiState.value.key.period, year, month, day))
    }

    /** Returns to the period currently in progress, of whatever kind is selected. */
    fun goToCurrent() {
        load(RankingKey.current(_uiState.value.key.period))
    }

    fun retry() {
        load(_uiState.value.key)
    }

    /**
     * Re-fetches the current period, ignoring the session cache.
     *
     * The cache exists so stepping between periods does not re-hit the server, but a
     * ranking changes over time - a list fetched an hour ago is not what the site shows
     * now. Without this there was no way to see updated rankings at all short of
     * restarting the app.
     */
    fun refresh() {
        session.drop(_uiState.value.key.galleryKey)
        load(_uiState.value.key)
    }

    private fun load(key: RankingKey) {
        loadJob?.cancel()

        // Cached copy: stepping back and forth through periods should not re-hit the server.
        val cached = session.postsOf(key.galleryKey)
        if (cached.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    key = key,
                    posts = cached,
                    // Restored with the list rather than reset. The count cannot be derived
                    // from `cached` - the hidden entries are simply not in it - so it has to
                    // travel alongside. Zeroing it here is what made the footer disappear
                    // whenever a period was revisited from cache.
                    hiddenByFilter = session.hiddenOf(key.galleryKey),
                    isLoading = false,
                    isEmpty = false,
                    hasLoaded = true,
                    errorMessage = null,
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                key = key,
                posts = emptyList(),
                hiddenByFilter = 0,
                isLoading = true,
                isEmpty = false,
                errorMessage = null,
            )
        }

        loadJob = viewModelScope.launch {
            // The popular endpoints ignore every query parameter, so the rating gate cannot
            // be pushed to the server. It has to be applied to the response locally, which
            // is why a safe-only user sees fewer than 40 entries on some days.
            val allowed = settings.contentFilter.first()

            repository.getPopular(key)
                .onSuccess { raw ->
                    // A slower response for a period the user already left must not
                    // overwrite the one on screen.
                    if (_uiState.value.key != key) return@onSuccess

                    val posts = raw.filter { allowed.permits(it.rating) }

                    _uiState.update {
                        it.copy(
                            posts = posts,
                            hiddenByFilter = raw.size - posts.size,
                            isLoading = false,
                            isEmpty = posts.isEmpty(),
                            hasLoaded = true,
                        )
                    }
                    session.publish(key.galleryKey, posts, hidden = raw.size - posts.size)
                }
                .onFailure { error ->
                    if (_uiState.value.key != key) return@onFailure
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            hasLoaded = true,
                            errorMessage = ApiErrors.toUserMessage(error),
                        )
                    }
                }
        }
    }

    companion object {
        fun factory(initialKey: RankingKey): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                RankingViewModel(
                    repository = app.container.postRepository,
                    settings = app.container.settingsRepository,
                    session = app.container.gallerySession,
                    favorites = app.container.favoriteRepository,
                    favoriteGate = app.container.favoriteDownloadGate,
                    downloads = app.container.downloadRepository,
                    collections = app.container.downloadCollectionRepository,
                    initialKey = initialKey,
                )
            }
        }
    }
}
