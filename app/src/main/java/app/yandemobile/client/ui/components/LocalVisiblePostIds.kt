package app.yandemobile.client.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import app.yandemobile.client.core.util.PrefetchOrder

/**
 * Which posts a tile grid is showing, and how close to the viewport each one is.
 *
 * ## Why this exists
 *
 * A `LazyVerticalStaggeredGrid` keeps a tile *composed* for a while after it leaves the
 * viewport - the prefetch buffer is what makes scrolling smooth. A tile that reads "am I
 * composed?" therefore answers yes long after the user has scrolled past it, and the
 * progressive loader would go on fetching full-resolution images for pictures nobody is
 * looking at.
 *
 * The grid itself is the only thing that knows which items are actually on screen, so it
 * publishes that here and the tiles read it. A tile outside the set skips its background
 * prefetch entirely - the cheap rendition it already showed stays put, and nothing is spent
 * on a picture the user has moved away from.
 *
 * ## Two sets, not one
 *
 * The margin exists so the next row is already loading when a small flick brings it into
 * view. But a tile in that margin is *not* what the user is looking at, so it must not
 * compete with the screenful that is. [onScreen] is the visible range itself; [inMargin] is
 * the look-ahead past it. [prefetchOrderOf] turns the difference into the numeric band
 * [PrefetchQueue] sorts by - see [PrefetchOrder].
 *
 * **Defaults to empty**, and an empty set is read as "no information, do not skip" - see
 * [isPostVisible]. That is on purpose: a screen that never provides this (the favourites
 * grid, the ranking grid, any future one) must keep behaving exactly as it did, rather than
 * silently turning its prefetching off.
 */
data class VisiblePosts(
    /** Ids actually in the viewport. */
    val onScreen: Set<Long> = emptySet(),
    /** Ids just outside it, prefetched so a flick does not land on blur. */
    val inMargin: Set<Long> = emptySet(),
) {
    /** True when no grid has published anything - see [isPostVisible]. */
    val isEmpty: Boolean get() = onScreen.isEmpty() && inMargin.isEmpty()

    fun contains(postId: Long): Boolean = postId in onScreen || postId in inMargin
}

/**
 * The grid's view of what is visible. Provided by the gallery screen; read by the tiles.
 *
 * A `State` rather than a plain value: see [LocalVisiblePostIds].
 */
val LocalVisiblePostIds = staticCompositionLocalOf<State<VisiblePosts>> {
    mutableStateOf(VisiblePosts())
}

/**
 * Whether a tile for [postId] should prefetch its full-quality image.
 *
 * True when the grid says the tile is on screen or in its margin, and also when no grid has
 * said anything at all (the local is empty) - an absent answer means "not my concern", not
 * "hidden", so a screen that does not publish visibility is unaffected by this mechanism.
 */
@Composable
fun isPostVisible(postId: Long): Boolean {
    val visible = LocalVisiblePostIds.current.value
    return visible.isEmpty || visible.contains(postId)
}

/**
 * Where [postId] sits in the loading order, for [PrefetchQueue].
 *
 * On-screen tiles come before margin tiles, and within each band the tile's own index
 * decides. A screen that publishes no visibility information (the artist, favourites,
 * history and ranking grids do not) falls back to plain index order within the last band -
 * still ordered, just with no screen to prefer.
 */
@Composable
fun prefetchOrderOf(postId: Long, index: Int): Int {
    val visible = LocalVisiblePostIds.current.value
    return when {
        visible.isEmpty -> PrefetchOrder.MARGIN + index
        postId in visible.onScreen -> PrefetchOrder.CURRENT_SCREEN + index
        postId in visible.inMargin -> PrefetchOrder.MARGIN + index
        else -> PrefetchOrder.LIST
    }
}
