package app.yandemobile.client.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Ids of the posts whose tiles are on screen (plus a row of margin), as reported by whichever
 * grid is currently showing them.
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
 * publishes that set here and the tiles read it. A tile outside the set skips its background
 * prefetch entirely - the cheap rendition it already showed stays put, and nothing is spent
 * on a picture the user has moved away from.
 *
 * ## Why a set of ids and not indexes
 *
 * Indexes shift as pages are appended above, and a grid may be showing either the posts or
 * the favourites, which number differently. Ids are stable for the life of the list.
 *
 * **Defaults to a state of empty**, and an empty set is read as "no information, do not
 * skip" - see [isPostVisible]. That is on purpose: a screen that never provides this (the
 * favourites grid, the ranking grid, any future one) must keep behaving exactly as it did,
 * rather than silently turning its prefetching off.
 *
 * ## Why a `State` and not a plain set
 *
 * Providing the set directly means it is unwrapped once, at composition time, and never
 * again - which is exactly what made the first version of this never update: the grid
 * computed the set lazily and the provider took a snapshot of it that nothing was watching.
 * Providing the *state* lets a tile read `.value` itself, so the read is what drives the
 * recomposition. The state is expected to be a `derivedStateOf` over the grid's layout.
 */
val LocalVisiblePostIds = staticCompositionLocalOf<State<Set<Long>>> {
    mutableStateOf(emptySet())
}

/**
 * Whether a tile for [postId] should prefetch its full-quality image.
 *
 * True when the grid says the tile is on screen, and also when no grid has said anything at
 * all (the local is empty) - an absent answer means "not my concern", not "hidden", so a
 * screen that does not publish visibility is unaffected by this mechanism.
 */
@Composable
fun isPostVisible(postId: Long): Boolean {
    val visible = LocalVisiblePostIds.current.value
    return visible.isEmpty() || postId in visible
}
