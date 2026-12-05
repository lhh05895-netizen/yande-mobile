package app.yandemobile.client.feature.gallery

import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.TagQuery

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
    /** Favourite and download flags for the grid's quick actions. */
    val quickActions: QuickActionState = QuickActionState(),
) {
    val isEmpty: Boolean
        get() = posts.isEmpty() && !isInitialLoading && errorMessage == null

    /** Blocks repeated load-more calls while a request is in flight or the list is done. */
    val canLoadMore: Boolean
        get() = posts.isNotEmpty() && !isInitialLoading && !isRefreshing && !isLoadingMore && !endReached

    /** True when anything narrows the feed, which is what shows the active-filter bar. */
    val isFiltered: Boolean
        get() = !query.isEmpty || !filter.isDefault
}
