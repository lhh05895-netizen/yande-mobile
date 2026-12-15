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
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteDownloadGate
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.FavoriteRequest
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.core.network.ApiErrors
import app.yandemobile.client.ui.components.PAGER_PAGE_SIZE
import app.yandemobile.client.ui.components.indexOfPage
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
    private val favoriteGate: FavoriteDownloadGate,
    private val downloads: DownloadRepository,
    private val collections: DownloadCollectionRepository,
    initialQuery: TagQuery = TagQuery(),
    initialFilter: PostFilter = PostFilter.Default,
    /** Publishes every successful load so the detail pager can reuse the same list. */
    private val session: GallerySession = GallerySession(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        GalleryUiState(query = initialQuery, filter = initialFilter),
    )
    val uiState: StateFlow<GalleryUiState> = _uiState.asStateFlow()

    /** One-shot snackbar text; see [GalleryUiState.message]. */
    private val message = MutableStateFlow<String?>(null)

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

    /**
     * The page the last completed request asked the server for.
     *
     * Tracked separately from the pager's displayed page on purpose. The pager's number is
     * derived from scroll position (see [GalleryUiState.pagerState]) so it always reflects
     * what the user is actually looking at; this field only answers "which pages have I
     * already fetched", which is what [goToPage] needs in order to decide between scrolling
     * and fetching.
     */
    private var lastLoadedPage = 1

    /**
     * The furthest page this gallery has reached, remembered across list replacements.
     *
     * Distinct from [lastLoadedPage], which tracks the top of the *current* list: a jump
     * throws that list away, so the cursor alone would forget page 40 the moment the user
     * jumped to page 20. This field is what the pager's "last page" button targets, so that
     * button keeps meaning "the furthest I have been" rather than "the furthest currently
     * in memory".
     *
     * Reset whenever the query changes, since a different tag expression has a different
     * idea of what page 40 is.
     */
    private var furthestVisitedPage = 1

    /**
     * Index in [GalleryUiState.posts] where each loaded page starts.
     *
     * Needed because the feed is filtered after it arrives: the blacklist drops posts the
     * server already returned, so a page is not always 40 entries and `page * 40` does not
     * address it. Recording the real boundary when each page is appended keeps a jump
     * landing exactly where that page begins, however many entries it ended up with.
     *
     * Keyed by page number; missing entries are pages that were never fetched.
     */
    private val pageStarts = mutableMapOf<Int, Int>()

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
            // Flags only, not full rows: progress writes re-emit the whole downloads table,
            // and this grid only ever draws a two-state badge. See
            // DownloadRepository.observeDownloadFlags.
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

        // Destinations for the two long-press pickers on a tile. Watched rather than
        // fetched on demand so a folder or collection created on another screen is
        // offered here without a restart.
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

        // Folded into the state rather than exposed separately so the screen has one
        // parameter to wire, matching how the other screens surface their messages.
        viewModelScope.launch {
            message.collect { text ->
                _uiState.update { it.copy(message = text) }
            }
        }
    }

    /**
     * Quick favourite toggle from a grid tile.
     *
     * Goes through [FavoriteDownloadGate] rather than the repository directly, because the
     * exclusive mode is a data invariant: a post that is already downloaded must be refused
     * here no matter which grid the tile sits in.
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
                FavoriteRequest.RejectedDownloaded -> message.value = BLOCKED_DOWNLOADED_MESSAGE
                FavoriteRequest.RejectedDownloading -> message.value = BLOCKED_DOWNLOADING_MESSAGE
            }
        }
    }

    /**
     * Favourites the post into a specific folder.
     *
     * Used by the long-press picker. Favouriting is idempotent here rather than a toggle:
     * the gesture means "file this here", and un-favouriting because the post happened to
     * already be saved would be the opposite of what was asked.
     */
    fun favoriteInto(post: Post, folderId: Long) {
        viewModelScope.launch {
            // Choosing a folder in the picker also makes it the default, so the next plain
            // tap saves here without the picker. The picker ticks the default, so this is
            // also what keeps the tick and the stored preference from drifting apart.
            settings.setFavoriteFolder(folderId)

            val alreadyFavorite = _uiState.value.quickActions.isFavorite(post.id)
            if (!alreadyFavorite) {
                when (favoriteGate.favorite(post)) {
                    FavoriteRequest.Saved -> Unit
                    FavoriteRequest.RejectedDownloaded -> {
                        message.value = BLOCKED_DOWNLOADED_MESSAGE
                        return@launch
                    }

                    FavoriteRequest.RejectedDownloading -> {
                        message.value = BLOCKED_DOWNLOADING_MESSAGE
                        return@launch
                    }
                }
            }
            favorites.moveToFolder(post.id, folderId)
        }
    }

    /**
     * Creates a favourites folder and files this post into it.
     *
     * Failures are silent, matching the other quick actions here: the grid has no snackbar
     * host, and the folder list on the favourites screen is where the outcome is visible.
     */
    fun createFolderAndFavorite(post: Post, name: String) {
        viewModelScope.launch {
            favorites.createFolder(name)
                .onSuccess { folderId ->
                    // A brand-new folder the user just aimed a save at is what they want
                    // next time too, so it becomes the default alongside the save.
                    settings.setFavoriteFolder(folderId)
                    if (!_uiState.value.quickActions.isFavorite(post.id)) {
                        if (favoriteGate.favorite(post) != FavoriteRequest.Saved) {
                            message.value = BLOCKED_DOWNLOADED_MESSAGE
                            return@onSuccess
                        }
                    }
                    favorites.moveToFolder(post.id, folderId)
                }
        }
    }

    /**
     * Quick download from a grid tile; re-tapping a finished post is a no-op in the queue.
     *
     * Reads the destination from settings at tap time rather than caching it, so changing
     * the default collection takes effect without rebuilding this ViewModel.
     */
    fun download(post: Post) {
        viewModelScope.launch {
            val collectionId = settings.downloadCollection.first()
            val accepted = downloads.enqueue(
                post,
                collectionId,
                quality = settings.downloadQuality.first(),
            )
            if (!accepted) message.value = REJECTED_MESSAGE
        }
    }

    /** Quick download into an explicitly chosen collection, from the long-press picker. */
    fun downloadInto(post: Post, collectionId: Long) {
        viewModelScope.launch {
            // Deliberately not saved as the default: this picker is a per-download override.
            // The default is set from the downloads screen or settings, where it is an
            // explicit action rather than a side effect of saving one image.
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
                    message.value = REJECTED_MESSAGE
                }
            }
        }
    }

    /**
     * Moves an already-downloaded post into another collection.
     *
     * The counterpart of refusing a duplicate: the image is already on disk, so the useful
     * action is re-filing it, not writing a second copy.
     */
    fun moveDownloadTo(post: Post, collectionId: Long) {
        viewModelScope.launch {
            settings.setDownloadCollection(collectionId)
            downloads.moveToCollection(post.id, collectionId)
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    /** Creates a download collection and enqueues this post into it. */
    fun createCollectionAndDownload(post: Post, name: String) {
        viewModelScope.launch {
            collections.createCollection(name)
                .onSuccess { id ->
                    // Deliberately not saved as the default: creating a collection from this
                    // picker is a per-download override, not an explicit default change.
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

    fun refresh() {
        if (_uiState.value.isRefreshing) return
        loadFirstPage(isRefresh = true)
    }

    fun retry() {
        loadFirstPage()
        refreshTotalPages()
    }

    /**
     * Jumps to [page], fetching it first when the list does not reach that far yet.
     *
     * Two distinct paths, because the two cases are genuinely different:
     *
     * * **Already loaded.** Nothing to fetch; the caller scrolls the grid. Returning
     *   without a request is what keeps jumps cheap and instant when paging back through
     *   ground already covered.
     * * **Not loaded.** Fetch that page and **append** it through the same dedupe path
     *   [loadMore] uses, so the list stays a single growing sequence and endless scrolling
     *   keeps working afterwards. The list is never truncated to the target page - that
     *   would throw away everything the user had already scrolled through and make "back"
     *   a fetch instead of a scroll.
     *
     * The in-flight [loadJob] is cancelled before starting, which is the existing mechanism
     * that stops an older response from overwriting a newer one. Rapid taps therefore
     * collapse to the last one rather than racing.
     *
     * @return true when the caller should scroll, false when nothing will change (invalid
     *   page, or a jump already running).
     */
    fun goToPage(page: Int): Boolean {
        val state = _uiState.value
        val total = state.totalPages

        if (page < 1) return false
        if (total != null && (page > total)) return false
        if (state.isPageLoading) return false

        // Already covered by the loaded list: the grid scrolls itself, no request needed.
        //
        // The test is whether the page is actually *in* the list, not whether it is below
        // `lastLoadedPage`. After a jump the list holds only two pages - say 500 and 501 -
        // while `lastLoadedPage` is 501, so a `page <= lastLoadedPage` check would treat
        // 499, 250 or 2 as "already loaded", return without fetching, and leave the grid
        // where it was: the pager looked dead in the backward direction after any jump.
        val alreadyLoaded = pageStarts.containsKey(page)
        if (alreadyLoaded) {
            return true
        }
        loadJob?.cancel()
        _uiState.update { it.copy(isPageLoading = true, errorMessage = null) }

        val query = state.query
        val filter = state.filter
        val key = galleryKey(query, filter)

        // The loaded range, not the cursor.
        //
        // `lastLoadedPage` records the furthest page ever fetched, but a jump replaces the
        // list, so it can be far above what is actually in memory. Deciding "append or
        // replace" from it produced two dead ends: after jumping to page 40 and stepping
        // back, the cursor still said 40, so a forward tap looked like an append onto a
        // list that no longer held page 40; and after jumping to page 20 the cursor was 20
        // while page 40 - reachable a moment earlier - was gone.
        val loadedPages = pageStarts.keys
        val lowestLoaded = loadedPages.minOrNull() ?: 1
        val highestLoaded = loadedPages.maxOrNull() ?: lastLoadedPage

        // Append when the target sits immediately beyond the top of the loaded range, and in
        // either direction within one page of it: those are the "keep scrolling" cases.
        val isAdjacentForward = page == highestLoaded + 1
        val isAdjacentBackward = page == lowestLoaded - 1

        // Fill the gap for a short forward hop so the list stays contiguous - that is what
        // lets the user scroll back through what they skipped. A long hop replaces the list
        // and loads the target page plus the one before it, so scrolling up from a
        // jumped-to page still lands on real content without a hundred requests.
        val forwardGap = page - (highestLoaded + 1)
        val fillGap = forwardGap in 0..MAX_GAP_FILL_PAGES

        val firstPage = when {
            fillGap -> highestLoaded + 1
            isAdjacentForward -> page
            isAdjacentBackward -> page
            page > 1 -> page - 1
            else -> page
        }

        loadJob = viewModelScope.launch {
            val fetched = mutableListOf<Pair<Int, List<Post>>>()
            var failure: Throwable? = null

            for (next in firstPage..page) {
                val result = repository.getPosts(
                    tags = buildExpression(query, filter),
                    page = next,
                )
                val posts = result.getOrNull()
                if (posts == null) {
                    failure = result.exceptionOrNull()
                    break
                }
                fetched += next to posts
                // An empty page means the server has nothing further; stop rather than
                // burn requests on pages that cannot return anything.
                if (posts.isEmpty()) break
            }

            // The query may have changed while the requests were in flight.
            if (_uiState.value.query != query || _uiState.value.filter != filter) {
                return@launch
            }

            if (failure != null && fetched.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isPageLoading = false,
                        errorMessage = ApiErrors.toUserMessage(failure),
                    )
                }
                return@launch
            }

            // Three merge shapes, one per case above:
            // * forward adjacent / short hop -> append below the existing list
            // * backward adjacent            -> prepend above it, so paging back keeps growing
            // * long jump                    -> replace the list entirely
            val replaceList = !fillGap && !isAdjacentBackward

            val base = if (replaceList) emptyList() else _uiState.value.posts
            val existingIds = base.mapTo(mutableSetOf<Long>()) { it.id }

            // Blacklist each page before merging, same as every other load path: the
            // server-side `-tag` terms are already in the query, but the client pass is
            // what guarantees a blocked tag never reaches the grid.
            val incoming = fetched.map { (pageNumber, rawPage) ->
                pageNumber to applyBlacklist(rawPage).filter { existingIds.add(it.id) }
            }

            if (replaceList) pageStarts.clear()

            val merged: List<Post>
            if (isAdjacentBackward) {
                // The new pages sit in front, so every existing boundary shifts down by the
                // number of entries being added.
                val shift = incoming.sumOf { (_, posts) -> posts.size }
                pageStarts.keys.toList().forEach { pageNumber ->
                    pageStarts[pageNumber] = (pageStarts[pageNumber] ?: 0) + shift
                }

                var offset = 0
                incoming.forEach { (pageNumber, posts) ->
                    pageStarts[pageNumber] = offset
                    offset += posts.size
                }
                merged = incoming.flatMap { (_, posts) -> posts } + base
            } else {
                var offset = base.size
                incoming.forEach { (pageNumber, posts) ->
                    pageStarts[pageNumber] = offset
                    offset += posts.size
                }
                merged = base + incoming.flatMap { (_, posts) -> posts }
            }

            // Only a forward load moves the cursor. Paging backward prepends pages below the
            // existing range, so the furthest page fetched is unchanged.
            if (!isAdjacentBackward) {
                lastLoadedPage = fetched.lastOrNull()?.first ?: lastLoadedPage
                furthestVisitedPage = maxOf(furthestVisitedPage, lastLoadedPage)
            }
            nextPage = (pageStarts.keys.maxOrNull() ?: lastLoadedPage) + 1

            _uiState.update {
                it.copy(
                    posts = merged,
                    pageStarts = pageStarts.toMap(),
                    furthestVisitedPage = furthestVisitedPage,
                    isPageLoading = false,
                    // Only an empty page means the content ran out. A page that returned
                    // rows is progress even if every one of them was filtered or a
                    // duplicate, and marking it as the end would disable the forward
                    // buttons on a feed that still has pages left.
                    endReached = fetched.lastOrNull()?.second?.isEmpty() == true,
                    errorMessage = null,
                )
            }
            session.publish(key, _uiState.value.posts)
        }
        return true
    }

    /**
     * Index of the first post on [page], for scrolling a jump into view.
     *
     * Uses the recorded boundary rather than `page * 40` because the blacklist makes pages
     * shorter than the page size. When the boundary is not recorded - which happens after a
     * distant jump replaced the list - the page is looked up by the offset of the first page
     * actually loaded, since that page starts at index 0.
     */
    fun indexOfPageStart(page: Int): Int {
        val posts = _uiState.value.posts
        val last = (posts.size - 1).coerceAtLeast(0)
        pageStarts[page]?.let { return it.coerceIn(0, last) }

        // Fall back on the earliest recorded boundary: after a jump the list starts at
        // whatever the first fetched page was, and the requested page sits a known number of
        // pages after it.
        val firstPage = pageStarts.keys.minOrNull()
        if (firstPage != null) {
            val from = pageStarts.getValue(firstPage)
            val pagesIn = (page - firstPage).coerceAtLeast(0)
            return (from + pagesIn * PAGER_PAGE_SIZE).coerceIn(0, last)
        }
        return indexOfPage(page).coerceIn(0, last)
    }

    /**
     * Asks the server how many pages the current query covers.
     *
     * yande.re does not answer this: the array is the whole body, there is no
     * `X-Total-Count` header, and `/post/count.json` is a 404. The probe is kept because it
     * costs one tiny request and the header exists on other Moebooru installations - but on
     * this server it returns null, and the pager correctly shows "第 N 页" rather than a
     * made-up denominator.
     *
     * Failure is silent by design: the pager works without a total, and an error banner over
     * the grid for a count nobody asked for would be noise.
     */
    private fun refreshTotalPages() {
        val query = _uiState.value.query
        val filter = _uiState.value.filter
        viewModelScope.launch {
            repository.getTotalPages(tags = buildExpression(query, filter))
                .onSuccess { total ->
                    // Discard a probe that belongs to a query the user already left.
                    if (_uiState.value.query != query || _uiState.value.filter != filter) {
                        return@onSuccess
                    }
                    _uiState.update { it.copy(totalPages = total) }
                }
        }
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
     * Key this gallery is currently publishing its list under.
     *
     * The screen needs this to open the detail pager: [GallerySession] is keyed by the
     * live query plus filters, and that key changes the moment the user edits a filter.
     * A route recorded when the gallery was first opened would still name the *old* list,
     * so the detail screen would read the wrong posts for the index it was given — the
     * first page of the previous filter instead of the tile that was tapped.
     *
     * Read from the same state the publishes use, so the two cannot disagree.
     */
    fun currentGalleryKey(): String = galleryKey(_uiState.value.query, _uiState.value.filter)

    /**
     * Called by the grid as the user nears the end. No-ops while a request is in flight or
     * after the server has run out of pages.
     */
    fun loadMore() {
        val state = _uiState.value
        // A jump owns the loader while it runs. Without this guard the auto-load firing as
        // the list neared its end would steal `loadJob` from the in-flight jump, and the two
        // would fetch the same page and write their results over each other.
        if (state.isPageLoading) return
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

                    val existingIds = _uiState.value.posts.mapTo(mutableSetOf<Long>()) { it.id }
                    val unique = filtered.filter { existingIds.add(it.id) }
                    // This page starts where the list currently ends, before appending.
                    pageStarts.putIfAbsent(page, _uiState.value.posts.size)
                    nextPage = page + 1
                    lastLoadedPage = maxOf(lastLoadedPage, page)
                    // Scrolling forward is also "visiting" a page. Without this the
                    // high-water mark only moved on explicit jumps, so scrolling from 40 to
                    // 45 and then jumping to 30 left "last page" pointing at 40.
                    furthestVisitedPage = maxOf(furthestVisitedPage, lastLoadedPage)
                    _uiState.update {
                        it.copy(
                            posts = it.posts + unique,
                            pageStarts = pageStarts.toMap(),
                            furthestVisitedPage = furthestVisitedPage,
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

    /**
     * Loads the page immediately above the loaded range, for a scroll to the top.
     *
     * The grid already fetches forward as the user nears the end ([loadMore]), but nothing
     * fetched backward on a scroll - so after a jump to page 500 the list held 499 and 500,
     * scrolling up showed 499, and page 498 was unreachable except by tapping the pager's
     * back button. The pager is a fallback, not the expected interaction.
     *
     * Delegates to [goToPage], which already prepends correctly: the dedupe, the pageStarts
     * shift and the "is this page already loaded" check all live there. Returns false when
     * there is nothing above page 1, or while another load owns the job.
     *
     * Asynchronous like every other load - the caller sees the result as the list growing,
     * not as a return value.
     */
    fun loadPreviousPage(): Boolean {
        val state = _uiState.value
        if (state.isPageLoading || state.isLoadingMore) return false
        if (state.isInitialLoading || state.isRefreshing) return false

        val lowestLoaded = state.pageStarts.keys.minOrNull() ?: return false
        // Nothing above page 1, and the archive starts there.
        if (lowestLoaded <= 1) return false

        return goToPage(lowestLoaded - 1)
    }

    private fun loadFirstPage(isRefresh: Boolean = false) {
        loadJob?.cancel()
        nextPage = 1
        lastLoadedPage = 1
        furthestVisitedPage = 1
        pageStarts.clear()
        val query = _uiState.value.query
        val filter = _uiState.value.filter
        val key = galleryKey(query, filter)

        _uiState.update {
            it.copy(
                isInitialLoading = !isRefresh,
                isRefreshing = isRefresh,
                isLoadingMore = false,
                isPageLoading = false,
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

                    // Page 1 always starts at index 0; recorded here too so the map is
                    // complete after a refresh or a query change.
                    pageStarts.clear()
                    pageStarts[1] = 0

                    nextPage = 2
                    _uiState.update {
                        it.copy(
                            posts = filtered,
                            pageStarts = pageStarts.toMap(),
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
                    // Probe after the list is on screen: the first page matters more than
                    // the total, and the two requests must not compete for the connection.
                    refreshTotalPages()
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
        /**
         * Shown when a post is already downloading or downloaded.
         *
         * The queue refuses the second request, so silence here would look like the button
         * did nothing. The tile's badge already turns into a tick, but that only registers
         * if the user was looking at it.
         */
        private const val REJECTED_MESSAGE = "这张图已经下载过了"

        /** Shown when the exclusive mode refuses a favourite because the file exists. */
        private const val BLOCKED_DOWNLOADED_MESSAGE =
            "该图片已下载，互斥模式下无法收藏。"

        /** Shown when the refusal is temporary: the transfer has not finished yet. */
        private const val BLOCKED_DOWNLOADING_MESSAGE =
            "该图片正在下载，请等待下载完成后再收藏。"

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
                    favoriteGate = app.container.favoriteDownloadGate,
                    downloads = app.container.downloadRepository,
                    collections = app.container.downloadCollectionRepository,
                    initialQuery = initialQuery,
                    initialFilter = initialFilter,
                    session = app.container.gallerySession,
                )
            }
        }

        /**
         * How many pages a jump will fetch one by one before switching to a reset.
         *
         * Small enough to stay snappy (a handful of requests at most) and large enough that
         * ordinary back-and-forth paging never throws away the list the user has scrolled
         * through. Anything beyond it is treated as "go there" rather than "get there".
         */
        private const val MAX_GAP_FILL_PAGES = 5
    }
}
