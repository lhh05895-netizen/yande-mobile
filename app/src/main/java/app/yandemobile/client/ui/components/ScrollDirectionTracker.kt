package app.yandemobile.client.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * How far the list must be dragged downwards before the chrome hides.
 *
 * ## Why this is in dp, not raw pixels
 *
 * It used to be a raw pixel count (24), and that made it useless on exactly the devices
 * where it mattered: 24px on a 3x phone is 8dp of finger travel, which is less than the
 * touch slop every scroll container already applies. The bar was therefore hiding on the
 * first stray pixel of a gesture rather than on a deliberate scroll.
 *
 * In dp the threshold means the same physical distance everywhere: about a third of a
 * centimetre of travel, which a deliberate scroll covers almost immediately while a
 * wobble cannot.
 */
private const val HIDE_THRESHOLD_DP = 16f

/**
 * How far the list must be dragged upwards before the chrome comes back.
 *
 * Deliberately *half* [HIDE_THRESHOLD_DP], not zero and not equal to it.
 *
 * Zero was the original behaviour and it read as hair-trigger: every finger wavers a pixel or
 * two, every fling ends with a settling frame or two, so scrolling steadily downwards kept
 * emitting a stray upward pixel that popped the bar back in. A small distance filters those
 * out with no perceptible cost - 8dp is a millimetre or two of travel, well under the width
 * of a fingertip, so a real reverse gesture crosses it within a single frame.
 *
 * Half rather than equal to the hiding threshold because the two directions are not
 * symmetrical in intent: hiding is the surprise the user did not ask for, so it waits for a
 * committed gesture; revealing is what the user is *asking* for, so it should answer as soon
 * as the request is unambiguous. Making them equal would make the bar feel stuck on the way
 * back.
 */
private const val REVEAL_THRESHOLD_DP = 8f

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
 * * Scroll **up** -> show it again.
 * * Reach the top -> always show it.
 *
 * ## The two directions, and why their thresholds differ
 *
 * Both directions wait for travel, because both are driven by the same noisy signal: a
 * finger wavers by a pixel or two constantly, and every fling ends with a frame or two of
 * settle. Without any threshold each of those reads as a direction change and the bar
 * flickers. But the distances are not equal, because the two directions do not mean the
 * same thing.
 *
 * Hiding waits for [HIDE_THRESHOLD_DP]. It is the surprise - the user did not ask for the
 * bar to leave - so the gesture has to be committed before it goes.
 *
 * Revealing waits only for [REVEAL_THRESHOLD_DP], half as far. It is what the user is
 * *asking* for by scrolling back, so it should answer as soon as the request is unambiguous
 * rather than making them drag before the bar unsticks. Without this small floor, a steady
 * scroll downwards kept popping the bar in on every stray upward pixel.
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

    // dp -> px once, here, rather than baked into the constants: a threshold has to be the
    // same physical distance on a 2x phone and a 3.5x one, and a raw pixel count is not.
    val density = LocalDensity.current
    val hideThresholdPx = with(density) { HIDE_THRESHOLD_DP.dp.toPx() }
    val revealThresholdPx = with(density) { REVEAL_THRESHOLD_DP.dp.toPx() }
    val currentHideThreshold by rememberUpdatedState(hideThresholdPx)
    val currentRevealThreshold by rememberUpdatedState(revealThresholdPx)

    LaunchedEffect(key) {
        var previous = currentOffset()
        // Travel accumulated in the direction currently being counted. Zeroed whenever the
        // direction reverses, so the threshold always describes *this* gesture rather than
        // a total carried over from earlier ones.
        var travel = 0f
        // The direction [travel] belongs to: +1 downward, -1 upward, 0 undecided.
        var direction = 0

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
                    travel = 0f
                    direction = 0
                    return@collect
                }

                // At or above the top: always shown. Also absorbs overscroll - the bounce
                // moves the list backwards, which would otherwise read as an upward scroll
                // and pop the bar in on every refresh gesture.
                if (offset <= 0f) {
                    travel = 0f
                    direction = 0
                    hidden.value = false
                    return@collect
                }

                // A jump larger than a viewport's worth of travel is the list being re-laid
                // out - a page appended, a folder switched - not the user's finger. Clamping
                // it keeps a page load from being mistaken for a deliberate fling.
                val delta = rawDelta.coerceIn(-MAX_FRAME_DELTA_PX, MAX_FRAME_DELTA_PX)
                if (delta == 0f) return@collect

                when {
                    // Upward: accumulate and reveal once past the (smaller) reveal threshold.
                    //
                    // Barely thresholded on purpose - see [REVEAL_THRESHOLD_DP]. It exists
                    // only to swallow the pixel of pointer jitter and the settle frame that
                    // every downward fling ends with, so that scrolling down does not flick
                    // the bar in and out. A real reverse gesture crosses 8dp in a single
                    // frame, so the bar still feels like it answers the moment the user asks.
                    delta < 0f -> {
                        if (direction != -1) {
                            direction = -1
                            travel = 0f
                        }
                        travel -= delta
                        if (travel >= currentRevealThreshold) hidden.value = false
                    }

                    // Downward: accumulate, then hide once past the larger threshold.
                    // Hiding is the surprise - the user did not ask for the bar to leave -
                    // so it is the direction that has to be sure the gesture was deliberate.
                    else -> {
                        if (direction != 1) {
                            direction = 1
                            travel = 0f
                        }
                        travel += delta
                        if (travel >= currentHideThreshold) hidden.value = true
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
