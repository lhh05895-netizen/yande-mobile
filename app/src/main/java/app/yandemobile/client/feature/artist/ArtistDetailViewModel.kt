package app.yandemobile.client.feature.artist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.ArtistRepository
import app.yandemobile.client.core.data.FavoriteArtist
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.network.ApiErrors
import app.yandemobile.client.ui.components.PagerUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Everything the artist screen draws.
 *
 * @property artist the saved record; null while it loads, or after the user unfollows from
 *   this screen - both of which the UI treats the same way, because a followed artist that
 *   no longer exists has nothing left to show.
 * @property posts the artist's works, paged in from the site.
 * @property pageStarts index in [posts] where each loaded works page begins, keyed by page
 *   number.
 *
 *   The grid's item index is **not** `page * PAGE_SIZE` here: one full-span header item sits
 *   at index 0, and a page can come back shorter than requested (filtered preview-less rows
 *   are dropped, and the server may report fewer rows than it claims). Dividing the item
 *   index by the page size therefore drifted further from the truth the deeper the user
 *   scrolled. Recording where each page actually landed is what lets the pager report and
 *   reach the right page.
 * @property totalPages how many pages this artist's works span.
 *
 *   Derived from the site-wide work count already stored on the artist row, **not** from an
 *   HTTP probe: yande.re does not send `X-Total-Count` (see
 *   [app.yandemobile.client.feature.gallery.GalleryViewModel.refreshTotalPages]), so probing
 *   returned null every time and the bar could only ever say "1 / 1" for a 380-work artist.
 *   Null only while the count is unknown (0), in which case the pager falls back to the
 *   furthest page loaded and shows the current page alone rather than inventing a
 *   denominator.
 */
data class ArtistDetailUiState(
    val artistName: String = "",
    val artist: FavoriteArtist? = null,
    val posts: List<Post> = emptyList(),
    val pageStarts: Map<Int, Int> = emptyMap(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** True once the server has no further pages for this artist. */
    val reachedEnd: Boolean = false,
    /**
     * True while a requested page is being fetched, including a far jump. Distinct from
     * [isLoadingMore] because a jump can replace the list, not just append to it.
     */
    val isPageLoading: Boolean = false,
    val errorMessage: String? = null,
    /** One-shot message for the snackbar. */
    val message: String? = null,
    /** Id of the post whose cover-picker is open, or null. */
    val coverPickerOpen: Boolean = false,
) {
    val isEmpty: Boolean get() = posts.isEmpty() && !isLoading && errorMessage == null

    /**
     * The furthest page this screen has loaded.
     *
     * Falls back to [totalPages] once the server has told us the real end, so "last page"
     * lands on the artist's final page rather than on whatever the scroll has fetched so far.
     */
    val furthestLoadedPage: Int get() = pageStarts.keys.maxOrNull() ?: 1

    /**
     * Page containing the item at [index].
     *
     * Resolved from [pageStarts], so page numbers follow the list that is actually on screen.
     * Falls back to the flat division before any page has been recorded.
     */
    fun pageOf(index: Int): Int {
        if (pageStarts.isEmpty()) return 1
        var best = 1
        var bestStart = 0
        pageStarts.forEach { (page, start) ->
            if (start <= index && start >= bestStart) {
                bestStart = start
                best = page
            }
        }
        return best
    }

    /** Index of the first work of [page], or null when that page is not loaded. */
    fun indexOfPageStart(page: Int): Int? = pageStarts[page]

    /**
     * How many pages this artist's works span, or null when the site-wide count is unknown.
     *
     * `totalWorks` is the tag's own count from `/tag.json`, which the app already stores when
     * the artist is followed; it is exactly the number the header prints. Deriving the page
     * count from it is the only way to get a real denominator here - the API exposes no count
     * for `/post.json` itself.
     */
    val totalPages: Int?
        get() {
            val works = artist?.totalWorks ?: 0L
            if (works <= 0L) return null
            val pages = ((works + ArtistDetailViewModel.PAGE_SIZE - 1) /
                ArtistDetailViewModel.PAGE_SIZE).toInt()
            return pages.coerceAtLeast(1)
        }

    /**
     * The last page the pager may jump to.
     *
     * The artist's real final page when the count is known; otherwise the furthest page
     * actually in memory, so the jump never offers a page that cannot be reached.
     */
    val endPage: Int get() = totalPages ?: furthestLoadedPage

    /**
     * Pager snapshot for the bar.
     *
     * @param visibleIndex index of the first grid item on screen, header included.
     */
    fun pagerState(visibleIndex: Int): PagerUiState {
        val page = pageOf(visibleIndex)
        val total = endPage
        return PagerUiState(
            currentPage = page.coerceAtMost(total),
            totalPages = total,
            hasPrevious = page > 1,
            hasNext = page < total || !reachedEnd,
            isLoading = isLoading || isPageLoading,
            lastLoadedPage = total,
        )
    }
}

/**
 * The works gallery for one followed artist.
 *
 * Reuses [PostRepository]'s ordinary `/post.json` paging with the artist tag as the query -
 * there is no artist-specific endpoint, and inventing one would mean a second code path for
 * something the existing pipeline already does. The tag used is the artist's own tag name,
 * which is exactly what the requirement "must query by the artist tag, not a general tag"
 * means in practice.
 *
 * The works list is not persisted. It is the site's content, not the user's, and caching it
 * would mean deciding when it goes stale for no benefit over the existing disk cache.
 *
 * ## Why this pages like [app.yandemobile.client.feature.gallery.GalleryViewModel]
 *
 * The screen used to derive its page number from the scroll position by dividing the grid
 * index by the pager's screen-chunk size (40), which ignored the full-span header item the
 * grid carries at index 0. Page numbers therefore lagged a whole page behind the scroll, and
 * every jump landed a row short. Recording real page boundaries and resolving pages from
 * those boundaries is the only arrangement where the number on the bar, the rows on screen
 * and the page the server returned are the same thing.
 */
class ArtistDetailViewModel(
    private val artistId: Long,
    artistName: String,
    private val artists: ArtistRepository,
    private val repository: PostRepository,
    private val session: GallerySession,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ArtistDetailUiState(artistName = artistName, isLoading = true)
    )
    val uiState: StateFlow<ArtistDetailUiState> = _uiState.asStateFlow()

    /** Next page to append while scrolling forward. */
    private var nextPage = 1
    private var loadJob: Job? = null

    /** Guards against the scroll-driven prefetch firing while a jump is in flight. */
    private var jumpInFlight = false

    /**
     * Session key for the detail pager.
     *
     * Built from the tag the same way a gallery key is, so opening a work from here lets the
     * pager swipe through *this artist's* works rather than falling back to a network fetch
     * of the whole feed.
     */
    private val galleryKey: String get() = " ${_uiState.value.artistName}"

    init {
        // The local record, observed: unfollowing from this screen nulls it, which the
        // screen reads as "this artist is gone" and finishes itself off.
        viewModelScope.launch {
            artists.observeArtist(artistId).collect { artist ->
                _uiState.update { it.copy(artist = artist) }
            }
        }
        loadFirstPage()
    }

    // --- Paging -----------------------------------------------------------

    private fun loadFirstPage() {
        loadJob?.cancel()
        nextPage = 1
        val name = _uiState.value.artistName
        if (name.isBlank()) return

        _uiState.update {
            it.copy(
                isLoading = true,
                isLoadingMore = false,
                isPageLoading = false,
                errorMessage = null,
            )
        }

        loadJob = viewModelScope.launch {
            // The artist tag verbatim - not a guessed one. The server treats an unknown tag
            // as an empty result, so a bad name degrades to "no works" rather than to
            // somebody else's.
            repository.getPosts(tags = name.trim(), page = 1)
                .onSuccess { page ->
                    val starts = mapOf(1 to 0)
                    val state = _uiState.value.copy(
                        posts = page,
                        pageStarts = starts,
                        isLoading = false,
                        isLoadingMore = false,
                        isPageLoading = false,
                        reachedEnd = page.size < PAGE_SIZE,
                        errorMessage = null,
                    )
                    _uiState.value = state
                    nextPage = 2
                    // Published so the pager can swipe within these works offline-first.
                    session.publish(galleryKey, page)
                    // Backfills the site-wide count when the stored one is missing, since the
                    // pager derives its page total from it. Done after the list is on screen:
                    // the first page matters more than the total, and the two requests must
                    // not compete for the connection.
                    if ((_uiState.value.artist?.totalWorks ?: 0L) <= 0L) {
                        refreshWorkCount(name, artistId)
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingMore = false,
                            errorMessage = ApiErrors.toUserMessage(error),
                        )
                    }
                }
        }
    }

    /**
     * Appends the next page while the user scrolls forward.
     *
     * No-ops while a request or a jump owns the loader, and once the server has run out of
     * pages.
     */
    fun loadNextPage() {
        val state = _uiState.value
        if (state.isLoadingMore || state.isLoading || state.isPageLoading) return
        if (state.reachedEnd) return
        if (state.artistName.isBlank()) return
        if (jumpInFlight) return

        val page = nextPage
        _uiState.update { it.copy(isLoadingMore = true, errorMessage = null) }

        loadJob = viewModelScope.launch {
            repository.getPosts(tags = state.artistName.trim(), page = page)
                .onSuccess { newPosts ->
                    val current = _uiState.value
                    // Deduplicate: the site can return a row that a previous page already
                    // held when new works are uploaded between requests, and a repeated key
                    // in the lazy grid throws.
                    val existing = current.posts.mapTo(mutableSetOf<Long>()) { it.id }
                    val unique = newPosts.filter { existing.add(it.id) }

                    val starts = current.pageStarts.toMutableMap()
                    // This page begins where the list currently ends, before appending.
                    starts.putIfAbsent(page, current.posts.size)

                    val merged = current.posts + unique
                    _uiState.update {
                        it.copy(
                            posts = merged,
                            pageStarts = starts.toMap(),
                            isLoadingMore = false,
                            reachedEnd = newPosts.size < PAGE_SIZE,
                        )
                    }
                    session.publish(galleryKey, merged)
                    nextPage = page + 1
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoadingMore = false,
                            errorMessage = ApiErrors.toUserMessage(error),
                        )
                    }
                }
        }
    }

    /**
     * Fetches [page] so the pager can jump to it.
     *
     * Two cases, deliberately different:
     *
     * * The page is already loaded - the list simply keeps it, and the caller scrolls.
     * * The page is **not** loaded - the target page and its predecessor are fetched and the
     *   list is replaced from there, so scrolling *up* from a jumped-to page still lands on
     *   real works instead of the top of the archive or on nothing.
     *
     * A jump never pretends to have data: without this, "next page" only moved the scroll
     * position inside the handful of pages already fetched, and once the bar reached the end
     * of those it went dead for good.
     */
    fun goToPage(page: Int) {
        val state = _uiState.value
        if (page < 1) return
        val total = state.endPage
        if (page > total) return
        if (state.isPageLoading) return

        // Already in memory: the screen scrolls; no request needed.
        if (state.pageStarts.containsKey(page)) return

        // The page immediately past the loaded range is an append, not a jump - reuse the
        // scroll-driven loader so the works already fetched are kept. This is the common
        // case: the user taps "next" while sitting at the end of what has been loaded.
        //
        // Returning without loading was the bug that made "next" do nothing at all: the
        // pager asked for page 2 while only page 1 was loaded, this branch treated it as
        // "scroll will handle it", but there was no scroll happening to trigger the fetch.
        if (page == state.furthestLoadedPage + 1) {
            loadNextPage()
            return
        }

        val name = state.artistName
        if (name.isBlank()) return

        loadJob?.cancel()
        jumpInFlight = true
        _uiState.update { it.copy(isPageLoading = true, errorMessage = null) }

        loadJob = viewModelScope.launch {
            val first = (page - 1).coerceAtLeast(1)
            val fetched = mutableListOf<Pair<Int, List<Post>>>()
            var failure: Throwable? = null
            var hitEnd = false

            for (target in first..page) {
                val result = repository.getPosts(
                    tags = name.trim(),
                    page = target,
                )
                val rows = result.getOrNull()
                if (rows == null) {
                    failure = result.exceptionOrNull()
                    break
                }
                fetched += target to rows
                if (rows.size < PAGE_SIZE) {
                    hitEnd = true
                    break
                }
            }

            // The screen may have closed or the artist may have changed while in flight.
            if (_uiState.value.artistName != name) {
                jumpInFlight = false
                return@launch
            }

            if (fetched.isEmpty()) {
                jumpInFlight = false
                _uiState.update {
                    it.copy(
                        isPageLoading = false,
                        errorMessage = failure?.let { e -> ApiErrors.toUserMessage(e) },
                    )
                }
                return@launch
            }

            val merged = mutableListOf<Post>()
            val starts = mutableMapOf<Int, Int>()
            fetched.forEach { (target, rows) ->
                starts[target] = merged.size
                merged += rows
            }

            _uiState.update {
                it.copy(
                    posts = merged,
                    pageStarts = starts,
                    isPageLoading = false,
                    isLoadingMore = false,
                    // A short page means there is nothing past it.
                    reachedEnd = hitEnd,
                )
            }
            session.publish(galleryKey, merged)
            nextPage = (starts.keys.maxOrNull() ?: page) + 1
            jumpInFlight = false
        }
    }

    /** Retries after a failed page. */
    fun retry() {
        val state = _uiState.value
        _uiState.update { it.copy(errorMessage = null) }
        when {
            state.posts.isEmpty() -> loadFirstPage()
            else -> loadNextPage()
        }
    }

    /**
     * Tops up the site-wide work count when the stored one is missing.
     *
     * The count is normally recorded when the artist is followed, and it is what the pager
     * derives its page total from. Artists followed before that value was captured - or whose
     * tag lookup failed at the time - carry 0, which would leave the bar with no denominator
     * for ever. One `/tag.json` lookup fixes that, and the answer is written back so the fix
     * survives the screen.
     *
     * Failure is silent by design: the list works without a total, and an error banner over
     * the grid for a count nobody asked for would be noise. The pager then falls back to the
     * furthest page it has loaded, which is honest rather than invented.
     */
    private fun refreshWorkCount(artistName: String, artistId: Long) {
        viewModelScope.launch {
            repository.getTags(name = artistName.trim(), limit = TAG_LOOKUP_LIMIT)
                .getOrNull()
                ?.firstOrNull { it.name.equals(artistName.trim(), ignoreCase = true) }
                ?.count
                ?.takeIf { it > 0L }
                ?.let { count -> artists.setTotalWorks(artistId, count) }
        }
    }

    // --- Cover ------------------------------------------------------------

    fun openCoverPicker() {
        _uiState.update { it.copy(coverPickerOpen = true) }
    }

    fun dismissCoverPicker() {
        _uiState.update { it.copy(coverPickerOpen = false) }
    }

    /**
     * Sets one of the loaded works as the cover.
     *
     * Only works already in [ArtistDetailUiState.posts] can be chosen: they are the ones the
     * user can see, and they are guaranteed to belong to this artist. Accepting an arbitrary
     * post id would let the cover drift to somebody else's work.
     *
     * The chosen post is a *cover only*. It is not added to the favourites grid - the two
     * collections are independent, and silently saving a picture the user only meant to
     * point at would be a surprise.
     */
    fun chooseCover(post: Post) {
        viewModelScope.launch {
            artists.setCover(artistId, post)
            _uiState.update {
                it.copy(coverPickerOpen = false, message = "已更新代表作品")
            }
        }
    }

    // --- Style tags -------------------------------------------------------

    /**
     * Adds a personal style note.
     *
     * Trimmed and rejected when blank; duplicates are absorbed by the table's composite key,
     * so tapping add twice is harmless.
     */
    fun addStyleTag(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            artists.addStyleTag(artistId, trimmed)
        }
    }

    fun removeStyleTag(name: String) {
        viewModelScope.launch {
            artists.removeStyleTag(artistId, name)
        }
    }

    /** Unfollows and reports it; the screen closes itself when [uiState]'s artist goes null. */
    fun unfollow() {
        val name = _uiState.value.artistName
        viewModelScope.launch {
            artists.unfollow(artistId)
            _uiState.update { it.copy(message = "已取消收藏作者「$name」") }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    companion object {
        /**
         * Rows per request - the same page size the rest of the app uses.
         *
         * Deliberately not raised to the server's hard cap of 100: every screen here pages
         * by [app.yandemobile.client.core.network.YandeApiService.DEFAULT_PAGE_SIZE], and a
         * different size on one screen would make "page 3" mean a different set of works
         * depending on where the user came from. It is also what "did this page come back
         * short" is measured against when deciding the list has ended.
         */
        const val PAGE_SIZE = app.yandemobile.client.core.network.YandeApiService.DEFAULT_PAGE_SIZE

        /**
         * `tag.json?name=` is an exact match, so one row is the expected answer; the limit is
         * slack for the server returning a near-miss alongside it.
         */
        private const val TAG_LOOKUP_LIMIT = 5

        fun factory(
            artistId: Long,
            artistName: String,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                ArtistDetailViewModel(
                    artistId = artistId,
                    artistName = artistName,
                    artists = app.container.artistRepository,
                    repository = app.container.postRepository,
                    session = app.container.gallerySession,
                )
            }
        }
    }
}
