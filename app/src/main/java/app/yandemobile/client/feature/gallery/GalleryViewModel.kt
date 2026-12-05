package app.yandemobile.client.feature.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.GalleryQuery
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.BlacklistRepository
import app.yandemobile.client.core.data.ContentFilter
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.core.network.ApiErrors
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Manual paging on top of `GET /post.json`, parameterised by a [TagQuery].
 *
 * Rules the API forces on this class:
 * * `limit` is capped at 100 server side.
 * * Paging is `page` based only, so the page counter is the single source of truth.
 * * A page past the server's depth limit returns an empty list, which is the end signal.
 *
 * The query is mutable: adding or removing a tag restarts paging from page 1 while keeping
 * the same ViewModel, so the back stack entry and its saved scroll state survive.
 */
class GalleryViewModel(
    private val repository: PostRepository,
    private val settings: SettingsRepository,
    private val blacklist: BlacklistRepository,
    private val favorites: FavoriteRepository,
    private val downloads: DownloadRepository,
    initialQuery: TagQuery = TagQuery(),
    initialFilter: PostFilter = PostFilter.Default,
    /** Publishes every successful load so the detail pager can reuse the same list. */
    private val session: GallerySession = GallerySession(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        GalleryUiState(query = initialQuery, filter = initialFilter),
    )
    val uiState: StateFlow<GalleryUiState> = _uiState.asStateFlow()

    /**
     * Which ratings the server is allowed to return.
     *
     * Kept in a field so [buildExpression] can read it synchronously, but kept in sync with
     * the stored preference: this ViewModel outlives a trip to the settings screen, so the
     * value must not be captured once at construction.
     */
    private var contentFilter: ContentFilter = ContentFilter.SAFE

    /** Cached copy of the blocked tags; also kept in sync rather than read once. */
    private var blockedTags: List<String> = emptyList()

    private var nextPage = 1
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            contentFilter = settings.contentFilter.first()
            blockedTags = blacklist.observeBlocked.first()
            loadFirstPage()
        }

        // Reload when either gate changes. Without this, switching the content filter in
        // settings left the current list untouched: the query is only rebuilt when a request
        // is made, and nothing was making one.
        viewModelScope.launch {
            settings.contentFilter.drop(1).collect { updated ->
                if (updated == contentFilter) return@collect
                contentFilter = updated
                loadFirstPage()
            }
        }
        viewModelScope.launch {
            blacklist.observeBlocked.drop(1).collect { updated ->
                if (updated == blockedTags) return@collect
                blockedTags = updated
                loadFirstPage()
            }
        }

        // Favourite and download state live in their own tables, so they are merged into the
        // UI state here rather than threaded through the paging state.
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

    /** Quick favourite toggle from a grid tile. */
    fun toggleFavorite(post: Post) {
        viewModelScope.launch { favorites.toggle(post) }
    }

    /** Quick download from a grid tile; re-tapping a finished post is a no-op in the queue. */
    fun download(post: Post) {
        viewModelScope.launch { downloads.enqueue(post) }
    }

    fun refresh() {
        if (_uiState.value.isRefreshing) return
        loadFirstPage(isRefresh = true)
    }

    fun retry() {
        loadFirstPage()
    }

    /**
     * Adds a tag to this gallery's filter and reloads from page 1.
     *
     * No-ops when the tag is already present, so tapping the same chip twice does not
     * throw away the loaded list.
     */
    fun addTag(tag: String) {
        applyQuery(_uiState.value.query.plus(tag))
    }

    /** Removes a tag chip and reloads; removing the last tag returns to the front page. */
    fun removeTag(tag: String) {
        applyQuery(_uiState.value.query.minus(tag))
    }

    /** Applies a filter chosen in the sheet and reloads from page 1. */
    fun applyFilter(filter: PostFilter) {
        if (filter == _uiState.value.filter) return
        _uiState.update {
            it.copy(filter = filter, posts = emptyList(), endReached = false)
        }
        loadFirstPage()
    }

    private fun applyQuery(newQuery: TagQuery) {
        if (newQuery == _uiState.value.query) return
        _uiState.update {
            it.copy(query = newQuery, posts = emptyList(), endReached = false)
        }
        loadFirstPage()
    }

    /**
     * Builds the request expression.
     *
     * The composition rules live in [GalleryQuery] so they can be unit tested; this method
     * only supplies the current state.
     */
    private fun buildExpression(query: TagQuery, filter: PostFilter): String? =
        GalleryQuery.build(
            contentFilter = contentFilter,
            query = query,
            blockedTags = blockedTags,
            filter = filter,
        )

    /**
     * Applies the blacklist to a response.
     *
     * The server-side `-tag` terms already exclude most of it; this second pass covers the
     * endpoints that ignore query parameters entirely, and costs one set lookup per post.
     */
    private fun applyBlacklist(posts: List<Post>): List<Post> =
        BlacklistRepository.applyTo(posts, blockedTags)

    /** Identifies this gallery's cached list; see [GallerySession]. */
    private fun galleryKey(query: TagQuery, filter: PostFilter): String =
        filter.key(query)

    /**
     * Called by the grid as the user nears the end. No-ops while a request is in flight or
     * after the server has run out of pages.
     */
    fun loadMore() {
        val state = _uiState.value
        if (!state.canLoadMore) return

        _uiState.update { it.copy(isLoadingMore = true) }
        val page = nextPage
        val query = state.query
        val filter = state.filter
        val key = galleryKey(query, filter)

        loadJob = viewModelScope.launch {
            repository.getPosts(tags = buildExpression(query, filter), page = page)
                .onSuccess { newPosts ->
                    // The query may have changed while this request was in flight.
                    if (_uiState.value.query != query || _uiState.value.filter != filter) {
                        return@onSuccess
                    }

                    val filtered = applyBlacklist(newPosts)

                    val existingIds = _uiState.value.posts.mapTo(mutableSetOf()) { it.id }
                    val unique = filtered.filter { existingIds.add(it.id) }
                    nextPage = page + 1
                    _uiState.update {
                        it.copy(
                            posts = it.posts + unique,
                            isLoadingMore = false,
                            // An empty (or fully duplicate) page means we are at the end.
                            endReached = unique.isEmpty(),
                            errorMessage = null,
                        )
                    }
                    session.publish(key, _uiState.value.posts)
                }
                .onFailure { error ->
                    if (_uiState.value.query != query || _uiState.value.filter != filter) {
                        return@onFailure
                    }
                    _uiState.update {
                        it.copy(
                            isLoadingMore = false,
                            errorMessage = ApiErrors.toUserMessage(error),
                        )
                    }
                }
        }
    }

    private fun loadFirstPage(isRefresh: Boolean = false) {
        loadJob?.cancel()
        nextPage = 1
        val query = _uiState.value.query
        val filter = _uiState.value.filter
        val key = galleryKey(query, filter)

        _uiState.update {
            it.copy(
                isInitialLoading = !isRefresh,
                isRefreshing = isRefresh,
                isLoadingMore = false,
                errorMessage = null,
            )
        }

        loadJob = viewModelScope.launch {
            repository.getPosts(tags = buildExpression(query, filter), page = 1)
                .onSuccess { posts ->
                    if (_uiState.value.query != query || _uiState.value.filter != filter) {
                        return@onSuccess
                    }

                    val filtered = applyBlacklist(posts)

                    nextPage = 2
                    _uiState.update {
                        it.copy(
                            posts = filtered,
                            isInitialLoading = false,
                            isRefreshing = false,
                            // Judged on the filtered list: a page that arrived full but lost
                            // every entry to the blacklist is the end of what this user can
                            // see, not a page worth requesting again.
                            endReached = filtered.isEmpty(),
                            errorMessage = null,
                        )
                    }
                    session.publish(key, filtered)
                }
                .onFailure { error ->
                    if (_uiState.value.query != query || _uiState.value.filter != filter) {
                        return@onFailure
                    }
                    _uiState.update {
                        it.copy(
                            isInitialLoading = false,
                            isRefreshing = false,
                            errorMessage = ApiErrors.toUserMessage(error),
                        )
                    }
                }
        }
    }

    companion object {
        fun factory(
            initialQuery: TagQuery = TagQuery(),
            initialFilter: PostFilter = PostFilter.Default,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                GalleryViewModel(
                    repository = app.container.postRepository,
                    settings = app.container.settingsRepository,
                    blacklist = app.container.blacklistRepository,
                    favorites = app.container.favoriteRepository,
                    downloads = app.container.downloadRepository,
                    initialQuery = initialQuery,
                    initialFilter = initialFilter,
                    session = app.container.gallerySession,
                )
            }
        }
    }
}
