package app.yandemobile.client.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * How far the list must be dragged downwards before the chrome hides.
 *
 * Without a threshold, a first-frame jitter of one pixel - which a lazy layout emits while
 * it settles after a page append - reads as "scrolling down" and flickers the whole bar out.
 * A short distance filters that out while still feeling immediate: at typical fling
 * velocities the bar is gone within a frame or two of a deliberate scroll.
 */
private const val HIDE_THRESHOLD_PX = 24f

/**
 * Largest scroll-offset change treated as one frame of real movement.
 *
 * A list cannot travel further than its own viewport in a single frame, but a lazy layout
 * *can* jump further when it is re-laid out - appending a page, switching folders, changing
 * the grid style. Those jumps are not gestures and must not be counted as travel, or the
 * chrome crosses its threshold on a page load and flips back on the next frame.
 */
private const val MAX_FRAME_DELTA_PX = 300f

/**
 * Whether the ambient chrome should be hidden, driven by which way the list is moving.
 *
 * The rule the user experiences:
 * * Scroll **down** (looking further into the grid) -> hide it, giving the space back to
 *   the images.
 * * Scroll **up** (or reach the top) -> show it again immediately.
 *
 * The two directions are deliberately asymmetric. Hiding waits for [HIDE_THRESHOLD_PX] so it
 * cannot flicker, while revealing happens on the first upward pixel - a user reaching back
 * for the navigation bar should not have to scroll half a screen to get it.
 *
 * Overscroll bouncing at the top is absorbed by the `offset <= 0` branch: without it, the
 * pull-to-refresh bounce (which moves the list backwards) would register as an upward
 * scroll and pop the bar in on every refresh gesture.
 *
 * ## One input: the scroll offset
 *
 * This deliberately reads only the list's own offset, not raw touch deltas. A finger feed was
 * tried on top of it to make the gesture work on lists too short to scroll, and it caused
 * more problems than it solved: the two describe the same movement, so every pixel was
 * counted twice, and around pagination - where the offset can jump as content is appended -
 * the bar oscillated. A list that cannot scroll simply keeps its chrome; that is a stable,
 * predictable outcome, and far better than a bar that flickers while the user reads.
 *
 * @param scrollOffset current absolute scroll offset in pixels, 0 at the top. Feed it
 *   [scrollOffsetOf] bound to a lazy state.
 * @param key restarts the tracker when the list identity changes, so switching screens does
 *   not inherit the previous list's hidden state.
 * @param canScrollForward whether the list still has room ahead. While it does not, the
 *   offset is ignored - see the note on end-of-list jitter below.
 */
@Composable
fun rememberChromeHidden(
    scrollOffset: () -> Float,
    key: Any? = Unit,
    canScrollForward: () -> Boolean = { true },
): State<Boolean> {
    val hidden = remember(key) { mutableStateOf(false) }
    val currentOffset by rememberUpdatedState(scrollOffset)
    val currentCanScrollForward by rememberUpdatedState(canScrollForward)

    LaunchedEffect(key) {
        var previous = currentOffset()
        // Accumulates downward travel since the last direction change, so a slow scroll
        // towards the threshold is not reset by every individual frame.
        var downwardTravel = 0f

        snapshotFlow { currentOffset() }
            .distinctUntilChanged()
            .collect { offset ->
                val rawDelta = offset - previous
                previous = offset

                // The list has run out of room ahead: the finger is still moving but the
                // viewport cannot follow, so the offset stops changing and then bounces
                // about as the fling settles against the end. Those leftover pixels are
                // not a direction change, and treating them as one is what made a short
                // list flicker: the bar hid on the way down, the end-of-scroll jitter read
                // as an upward flick, it popped back, and the next frame reversed it again.
                //
                // Ignoring offset changes here freezes the bar for the duration, which is
                // the honest reading: nothing on screen is actually scrolling.
                if (!currentCanScrollForward()) {
                    downwardTravel = 0f
                    return@collect
                }

                // At or above the top: always shown. Also absorbs overscroll - the bounce
                // moves the list backwards, which would otherwise read as an upward scroll
                // and pop the bar in on every refresh gesture.
                if (offset <= 0f) {
                    downwardTravel = 0f
                    hidden.value = false
                    return@collect
                }

                // A jump larger than a viewport's worth of travel is the list being re-laid
                // out - a page appended, a folder switched - not the user's finger. Clamping
                // it keeps a page load from being mistaken for a deliberate fling.
                val delta = rawDelta.coerceIn(-MAX_FRAME_DELTA_PX, MAX_FRAME_DELTA_PX)

                when {
                    // Upward by any amount: reveal immediately.
                    delta < 0f -> {
                        downwardTravel = 0f
                        hidden.value = false
                    }

                    // Downward: accumulate, then hide once past the threshold.
                    delta > 0f -> {
                        downwardTravel += delta
                        if (downwardTravel >= HIDE_THRESHOLD_PX) hidden.value = true
                    }
                }
            }
    }

    return hidden
}

/**
 * Flattens a lazy container's `firstVisibleItemIndex` + `firstVisibleItemScrollOffset` pair
 * into a single monotonic offset for [rememberChromeHidden].
 *
 * The multiplier only has to exceed any realistic cell height so that moving one whole item
 * outweighs any in-item scroll offset. The absolute scale is never displayed or compared
 * across lists, so the exact value is irrelevant.
 */
fun scrollOffsetOf(firstVisibleItemIndex: Int, firstVisibleItemScrollOffset: Int): Float =
    firstVisibleItemIndex * 10_000f + firstVisibleItemScrollOffset
