package app.yandemobile.client.feature.artist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.ArtistRepository
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteArtist
import app.yandemobile.client.core.data.FavoriteDownloadGate
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.FavoriteRequest
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.network.ApiErrors
import app.yandemobile.client.feature.gallery.QuickActionState
import app.yandemobile.client.ui.components.PagerUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
    /**
     * Favourite and download state for the works grid's tile shortcuts.
     *
     * Merged into this state rather than threaded through the paging state because both live
     * in their own tables: one database change then recomposes only the tiles whose flag
     * actually flipped. Same arrangement as the gallery and favourites grids.
     */
    val quickActions: QuickActionState = QuickActionState(),
    /**
     * Destinations for the long-press pickers on a work's tile.
     *
     * Watched rather than fetched on demand so a folder or collection created on another
     * screen is offered here without a restart.
     */
    val favoriteFolders: List<FavoriteFolder> = emptyList(),
    val downloadCollections: List<DownloadCollection> = emptyList(),
    /** Collection a plain download tap will land in, ticked by the picker. */
    val downloadCollectionId: Long = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
    /**
     * Folder a tile is currently filed under, ticked by the picker.
     *
     * Defaults to the built-in folder rather than null: the sheet requires a real id to tick,
     * and "not yet filed" and "filed in the default folder" are the same thing to the user.
     */
    val favoriteCurrentFolderId: Long = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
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
    private val favorites: FavoriteRepository,
    private val favoriteGate: FavoriteDownloadGate,
    private val downloads: DownloadRepository,
    private val collections: DownloadCollectionRepository,
    private val settings: SettingsRepository,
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

        // Favourite and download state live in their own tables, so they are merged into
        // the UI state here rather than threaded through the paging state. Same arrangement
        // as the gallery grid: one database change then recomposes only the tiles whose flag
        // actually flipped.
        viewModelScope.launch {
            favorites.observeFavoriteIds().collect { ids ->
                _uiState.update {
                    it.copy(quickActions = it.quickActions.copy(favoriteIds = ids))
                }
            }
        }
        viewModelScope.launch {
            // Flags only, not full rows: progress writes re-emit the whole downloads table,
            // and this grid only ever draws a two-state badge.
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

        // Destinations for the two long-press pickers on a tile. Watched rather than fetched
        // on demand so a folder or collection created on another screen is offered here
        // without a restart.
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
            // The destination a plain download tap will land in, so the picker can tick it.
            settings.downloadCollection.collect { id ->
                _uiState.update { it.copy(downloadCollectionId = id) }
            }
        }

        loadFirstPage()
    }

    // --- Tile shortcuts ---------------------------------------------------

    /**
     * Toggles the heart on one of this artist's works.
     *
     * The heart is the same affordance it is everywhere else in the app, so it goes through
     * [FavoriteDownloadGate] rather than writing to the favourites table directly: that gate
     * owns the invariant that a post is either a favourite or a download, never both, and a
     * post that is already on disk must be refused here no matter which grid the tile sits
     * in.
     */
    fun toggleFavorite(post: Post) {
        viewModelScope.launch {
            // A filled heart means "remove": that direction is always allowed, so it is
            // taken first rather than being replayed through the save path.
            if (_uiState.value.quickActions.isFavorite(post.id)) {
                favoriteGate.unfavorite(post)
                return@launch
            }

            when (favoriteGate.favorite(post)) {
                FavoriteRequest.Saved -> Unit
                FavoriteRequest.RejectedDownloaded ->
                    _uiState.update { it.copy(message = BLOCKED_DOWNLOADED_MESSAGE) }

                FavoriteRequest.RejectedDownloading ->
                    _uiState.update { it.copy(message = BLOCKED_DOWNLOADING_MESSAGE) }
            }
        }
    }

    /**
     * Queues one of this artist's works for download.
     *
     * Reads the destination from settings at tap time rather than caching it, so changing the
     * default collection takes effect without rebuilding this ViewModel.
     */
    fun download(post: Post) {
        viewModelScope.launch {
            val collectionId = settings.downloadCollection.first()
            val accepted = downloads.enqueue(
                post,
                collectionId,
                quality = settings.downloadQuality.first(),
            )
            if (!accepted) _uiState.update { it.copy(message = DOWNLOAD_REJECTED_MESSAGE) }
        }
    }

    // --- Long-press pickers ------------------------------------------------
    //
    // The same four actions the gallery grid offers, so a work's tile behaves identically
    // wherever it is found. Each pair is "file into [existing]" and "make a new one and file
    // into that", for the two destinations a tile can have.

    /**
     * Favourites one of this artist's works into a specific folder.
     *
     * Idempotent rather than a toggle: the gesture means "file this here", and
     * un-favouriting because the post happened to already be saved would be the opposite of
     * what was asked.
     */
    fun favoriteInto(post: Post, folderId: Long) {
        viewModelScope.launch {
            // Choosing a folder in the picker also makes it the default, so the next plain
            // tap saves here without the picker. The picker ticks the default, so this is
            // also what keeps the tick and the stored preference from drifting apart.
            settings.setFavoriteFolder(folderId)

            if (!_uiState.value.quickActions.isFavorite(post.id)) {
                when (favoriteGate.favorite(post)) {
                    FavoriteRequest.Saved -> Unit

                    FavoriteRequest.RejectedDownloaded -> {
                        _uiState.update { it.copy(message = BLOCKED_DOWNLOADED_MESSAGE) }
                        return@launch
                    }

                    FavoriteRequest.RejectedDownloading -> {
                        _uiState.update { it.copy(message = BLOCKED_DOWNLOADING_MESSAGE) }
                        return@launch
                    }
                }
            }
            favorites.moveToFolder(post.id, folderId)
        }
    }

    /** Creates a favourites folder and files one of this artist's works into it. */
    fun createFolderAndFavorite(post: Post, name: String) {
        viewModelScope.launch {
            favorites.createFolder(name)
                .onSuccess { folderId ->
                    // A brand-new folder the user just aimed a save at is what they want next
                    // time too, so it becomes the default alongside the save.
                    settings.setFavoriteFolder(folderId)
                    if (!_uiState.value.quickActions.isFavorite(post.id)) {
                        if (favoriteGate.favorite(post) != FavoriteRequest.Saved) {
                            _uiState.update { it.copy(message = BLOCKED_DOWNLOADED_MESSAGE) }
                            return@onSuccess
                        }
                    }
                    favorites.moveToFolder(post.id, folderId)
                }
        }
    }

    /** Queues one of this artist's works into an explicitly chosen collection. */
    fun downloadInto(post: Post, collectionId: Long) {
        viewModelScope.launch {
            // Deliberately not saved as the default: this picker is a per-download override.
            val accepted = downloads.enqueue(
                post,
                collectionId,
                quality = settings.downloadQuality.first(),
            )
            if (!accepted) {
                // Already on disk: re-file the existing copy rather than writing a second
                // one. That is what picking a collection means once the file exists.
                if (downloads.isDownloaded(post.id)) {
                    downloads.moveToCollection(post.id, collectionId)
                } else {
                    _uiState.update { it.copy(message = DOWNLOAD_REJECTED_MESSAGE) }
                }
            }
        }
    }

    /** Creates a download collection and queues one of this artist's works into it. */
    fun createCollectionAndDownload(post: Post, name: String) {
        viewModelScope.launch {
            collections.createCollection(name)
                .onSuccess { id ->
                    // Not saved as the default: creating a collection here is a
                    // per-download override, not an explicit default change.
                    val accepted = downloads.enqueue(
                        post,
                        id,
                        quality = settings.downloadQuality.first(),
                    )
                    if (!accepted && downloads.isDownloaded(post.id)) {
                        downloads.moveToCollection(post.id, id)
                    }
                }
        }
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
    /**
     * Records that the user has now seen this artist's works, clearing the update badge.
     *
     * Public and driven from the *screen*, not from `loadFirstPage`, because "seen" is a
     * fact about visibility rather than about data: both the ViewModel and its back stack
     * entry survive a trip to another screen, so loading happens once while the artist may be
     * opened many times. Hooking it to the load meant the badge could only ever clear on the
     * very first visit of this instance - come back later, and it stayed lit for ever.
     *
     * Reads the row from the repository rather than from [uiState]: `artist` is fed by an
     * observed flow and is frequently still null when this runs, so relying on it made the
     * clear a no-op on a fast load. The stored row is the honest source anyway - it is the
     * count the badge was computed from.
     */
    fun markArtistSeen() {
        viewModelScope.launch {
            val seen = artists.findArtist(artistId)?.totalWorks ?: return@launch
            if (seen <= 0L) return@launch
            artists.markSeen(artistId, seen)
        }
    }

    private fun refreshWorkCount(artistName: String, artistId: Long) {
        viewModelScope.launch {
            repository.getTags(name = artistName.trim(), limit = TAG_LOOKUP_LIMIT)
                .getOrNull()
                ?.firstOrNull { it.name.equals(artistName.trim(), ignoreCase = true) }
                ?.count
                ?.takeIf { it > 0L }
                ?.let { count ->
                    artists.setTotalWorks(artistId, count)
                    // Opening this artist is the act that counts as "seen", so the update
                    // badge clears here and nowhere else. Written with the count just
                    // fetched rather than with the stored one, so the two cannot disagree
                    // if a sweep from the favourites screen landed in between.
                    artists.markSeen(artistId, count)
                }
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

        /**
         * Shown when the exclusive mode refuses a favourite because the file exists.
         *
         * The same wording the gallery grid uses for the same refusal - the rule is a data
         * invariant, so the explanation must not change with the screen that reports it.
         */
        private const val BLOCKED_DOWNLOADED_MESSAGE =
            "该图片已下载，互斥模式下无法收藏。"

        /** Shown when a download is still in flight and the heart is refused. */
        private const val BLOCKED_DOWNLOADING_MESSAGE =
            "该图片正在下载，请等待下载完成后再收藏。"

        /** Shown when the queue refuses an already-downloaded post. */
        private const val DOWNLOAD_REJECTED_MESSAGE = "这张图已经下载过了"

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
                    favorites = app.container.favoriteRepository,
                    favoriteGate = app.container.favoriteDownloadGate,
                    downloads = app.container.downloadRepository,
                    collections = app.container.downloadCollectionRepository,
                    settings = app.container.settingsRepository,
                )
            }
        }
    }
}
