package app.yandemobile.client.feature.gallery

import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.ui.components.PagerUiState
import app.yandemobile.client.ui.components.pageCountOf
import app.yandemobile.client.ui.components.pageOfIndex

/**
 * Everything the gallery screen needs to render, in one immutable snapshot.
 *
 * [endReached] matters more than it looks: yande.re returns an empty array once `page`
 * goes past its depth limit, so an infinite list would keep requesting pages that can
 * never return anything.
 */
data class GalleryUiState(
    /** Search terms. Empty means the front page with no tag filter. */
    val query: TagQuery = TagQuery(),
    /** Global modifiers (orientation, score, time window, sort). */
    val filter: PostFilter = PostFilter.Default,
    val posts: List<Post> = emptyList(),
    val isInitialLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val endReached: Boolean = false,
    val errorMessage: String? = null,
    /**
     * One-shot message for the snackbar.
     *
     * Separate from [errorMessage], which describes a failed *load* and owns the whole
     * screen. This is for a result the user needs to hear once — "already downloaded" — and
     * leaving it set would replay it on every recomposition.
     */
    val message: String? = null,
    /** Favourite and download flags for the grid's quick actions. */
    val quickActions: QuickActionState = QuickActionState(),
    /**
     * Destinations offered by the long press on a tile's heart.
     *
     * Carried in the state rather than fetched when the sheet opens, because the sheet must
     * appear immediately on a long press — a database round trip would show it empty first.
     */
    val favoriteFolders: List<FavoriteFolder> = emptyList(),
    /** Destinations offered by the long press on a tile's download button. */
    val downloadCollections: List<DownloadCollection> = emptyList(),
    /**
     * Total pages the server reports for the current query, or null while unknown.
     *
     * Comes from `X-Total-Count`, which the pager probes once per distinct query. Null is
     * an honest "not known yet" rather than a guess; the pager degrades to showing the
     * current page alone.
     */
    val totalPages: Int? = null,
    /** True while a jump to a far page is fetching, so the pager can disable itself. */
    val isPageLoading: Boolean = false,
    /**
     * Index in [posts] where each loaded page starts, keyed by page number.
     *
     * Needed because the feed is filtered after it arrives: the blacklist drops posts the
     * server already returned, so a page is not always 40 entries and `page * 40` does not
     * address it. Keeping the real boundaries here is what lets the pager both scroll to a
     * page and report which page the user is looking at.
     */
    val pageStarts: Map<Int, Int> = emptyMap(),
    /**
     * The furthest page this gallery has reached in this session, in memory or not.
     *
     * The pager's "last page" button targets this rather than the top of the current list:
     * a jump replaces the list, so the top alone would forget where the user had been.
     */
    val furthestVisitedPage: Int = 1,
) {
    val isEmpty: Boolean
        get() = posts.isEmpty() && !isInitialLoading && errorMessage == null

    /** Blocks repeated load-more calls while a request is in flight or the list is done. */
    val canLoadMore: Boolean
        get() = posts.isNotEmpty() && !isInitialLoading && !isRefreshing && !isLoadingMore && !endReached

    /** True when anything narrows the feed, which is what shows the active-filter bar. */
    val isFiltered: Boolean
        get() = !query.isEmpty || !filter.isDefault

    /**
     * Pages the loaded list covers so far.
     *
     * Only a floor, never a total: yande.re stopped sending `X-Total-Count`, so the server
     * genuinely does not tell the client how many pages exist. Treating this as the total
     * would print "1 / 1" on the front page and make "next" look unavailable while there
     * are in fact hundreds of pages - so when [totalPages] is unknown the pager shows the
     * current page on its own instead of a made-up denominator.
     */
    val loadedPages: Int get() = pageCountOf(posts.size)

    /**
     * Page the user is looking at, in a form the pager bar understands.
     *
     * The page is resolved from [pageStarts] rather than by dividing the index: a filtered
     * feed makes pages shorter than the page size, so `index / 40` drifts further from the
     * truth the deeper the user scrolls.
     *
     * @param visibleIndex index of the first item currently on screen, fed from the grid's
     *   scroll state so the number follows free scrolling rather than only changing when a
     *   pager button is pressed.
     */
    fun pagerState(visibleIndex: Int): PagerUiState {
        val page = pageOf(visibleIndex)
        val total = totalPages

        // Without a server total the only honest bound on the forward direction is whether
        // the list has run out. Behind, every page number down to 1 is reachable - a page
        // that is not in memory is simply fetched - so the floor is 1 rather than the first
        // page currently loaded. Tying it to the loaded range is what made the buttons dead
        // after a jump, when the list held two pages far from the start of the archive.
        val hasNext = if (total != null) page < total else !endReached

        // "Last" means the furthest page this gallery has reached: the archive's end is not
        // discoverable, but the user's own high-water mark always is, and going back to it
        // is what the button is for. It survives a jump that replaces the list, and it is
        // also raised by free scrolling (see GalleryViewModel.loadMore) - scrolling forward
        // from page 40 to page 45 and then jumping to page 30 must leave "last" at 45.
        val furthest = maxOf(
            furthestVisitedPage,
            pageStarts.keys.maxOrNull() ?: page,
            page,
        )

        return PagerUiState(
            currentPage = if (total != null) page.coerceAtMost(total) else page,
            totalPages = total,
            hasPrevious = page > 1,
            hasNext = hasNext,
            isLoading = isPageLoading,
            lastLoadedPage = furthest,
        )
    }

    /**
     * Page containing [index], using the recorded boundaries.
     *
     * Falls back to flat division when no boundary is known, which can only happen before
     * the first page has been recorded.
     */
    fun pageOf(index: Int): Int {
        if (pageStarts.isEmpty()) return pageOfIndex(index)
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
}
