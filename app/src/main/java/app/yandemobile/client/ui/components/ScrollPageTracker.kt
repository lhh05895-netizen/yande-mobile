package app.yandemobile.client.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * How many entries one page holds.
 *
 * Must match [app.yandemobile.client.core.network.YandeApiService.DEFAULT_PAGE_SIZE] for
 * the network gallery, where the server's page boundaries are what the pager navigates.
 * The local screens (favourites, downloads) have no server pages at all and simply chunk
 * their own list by this value, which keeps "page 2" meaning the same thing everywhere.
 */
const val PAGER_PAGE_SIZE = 40

/** Converts a flat item index into its 1-based page number. */
fun pageOfIndex(index: Int, pageSize: Int = PAGER_PAGE_SIZE): Int =
    (index.coerceAtLeast(0) / pageSize) + 1

/** Converts a 1-based page number into the index of its first entry. */
fun indexOfPage(page: Int, pageSize: Int = PAGER_PAGE_SIZE): Int =
    (page.coerceAtLeast(1) - 1) * pageSize

/**
 * Number of pages a list of [count] entries occupies.
 *
 * Rounds **up**, so a partial last page is still a page: 41 entries at 40 per page is two
 * pages, the second holding a single entry that the pager can still jump to. An empty list
 * is one (empty) page rather than zero, so the bar reads "1 / 1" instead of "1 / 0".
 */
fun pageCountOf(count: Int, pageSize: Int = PAGER_PAGE_SIZE): Int {
    if (count <= 0) return 1
    return (count + pageSize - 1) / pageSize
}

/**
 * The page currently visible in a lazy container, derived from scrolling.
 *
 * This is the read-only half of the pager: the user scrolls freely and the bar's number
 * follows. Nothing here writes to the scroll state, changes `userScrollEnabled`, applies
 * snapping, or otherwise interferes with the gesture - it is a pure projection of
 * `firstVisibleItemIndex`, so free scrolling keeps working exactly as before.
 *
 * Both parameters are lambdas so one helper serves staggered grids, fixed grids and plain
 * lists. They are read *inside* `snapshotFlow`, which is the only place Compose records the
 * state reads that make this recompute - reading them once outside would freeze the page
 * number at whatever it was on the first frame.
 *
 * `distinctUntilChanged` matters for performance: without it the page would re-emit on every
 * scroll frame, recomposing the bar dozens of times per second while only crossing a page
 * boundary every 40 items.
 *
 * @param key restarts the tracker when the underlying list changes identity, e.g. a folder
 *   switch on the favourites screen.
 */
@Composable
fun rememberVisiblePage(
    firstVisibleItemIndex: () -> Int,
    itemCount: () -> Int,
    key: Any? = Unit,
): State<Int> {
    val page = remember(key) { mutableIntStateOf(1) }
    val currentIndex by rememberUpdatedState(firstVisibleItemIndex)
    val currentCount by rememberUpdatedState(itemCount)

    LaunchedEffect(key) {
        snapshotFlow { currentIndex() to currentCount() }
            .map { (index, count) ->
                // A list that has not laid out yet reports 0 / 0; page 1 is the honest
                // answer and avoids flashing "0 / 1" for a frame.
                if (count <= 0) 1 else pageOfIndex(index)
            }
            .distinctUntilChanged()
            .collect { page.intValue = it }
    }

    return page
}
