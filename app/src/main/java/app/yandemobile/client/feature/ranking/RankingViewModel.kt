package app.yandemobile.client.feature.ranking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.ContentFilter
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.RankingKey
import app.yandemobile.client.core.model.RankingPeriod
import app.yandemobile.client.core.network.ApiErrors
import app.yandemobile.client.feature.gallery.QuickActionState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RankingUiState(
    val key: RankingKey = RankingKey.current(RankingPeriod.DAY),
    val posts: List<Post> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isEmpty: Boolean = false,
    /** True once a page has been loaded, so the header can show the period. */
    val hasLoaded: Boolean = false,
    /** Favourite and download flags for the grid's quick actions. */
    val quickActions: QuickActionState = QuickActionState(),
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
    private val downloads: DownloadRepository,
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
            downloads.observeDownloads().collect { rows ->
                _uiState.update {
                    it.copy(
                        quickActions = it.quickActions.copy(
                            downloads = QuickActionState.ofDownloads(rows),
                        ),
                    )
                }
            }
        }
    }

    fun toggleFavorite(post: Post) {
        viewModelScope.launch { favorites.toggle(post) }
    }

    fun download(post: Post) {
        viewModelScope.launch { downloads.enqueue(post) }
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
                            isLoading = false,
                            isEmpty = posts.isEmpty(),
                            hasLoaded = true,
                        )
                    }
                    session.publish(key.galleryKey, posts)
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
                    downloads = app.container.downloadRepository,
                    initialKey = initialKey,
                )
            }
        }
    }
}
