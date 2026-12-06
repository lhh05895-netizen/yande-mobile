package app.yandemobile.client.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.yandemobile.client.ui.theme.Spacing

/**
 * Snackbar host anchored in the upper part of the screen.
 *
 * **Why not the bottom.** Four of the tab screens float a pager bar over their content and
 * the navigation bar sits below that, so a bottom-anchored snackbar is either covered by
 * the pager or has to be lifted by a hand-tuned bottom padding that goes stale every time
 * the bar's height changes. That is exactly what happened here: the message was drawn under
 * the page control.
 *
 * Anchoring towards the top keeps the message in one predictable place on every screen. It
 * still clears the collapsing header because the header is drawn after the content, and the
 * offset is a fraction of the container rather than a fixed dp so a tall phone and a short
 * one land in the same visual band.
 *
 * Position the host with [MessageTopOffset] from your own `Box`, or use this alignment
 * together with a fractional `offset`.
 */
@Composable
fun MessageHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
        snackbar = { data ->
            // A rounded, inset card rather than Material's edge-hugging default: this one
            // floats mid-screen, so it should look like a notice instead of a toolbar.
            Snackbar(
                snackbarData = data,
                modifier = Modifier
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                    .widthIn(max = MESSAGE_MAX_WIDTH)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(Spacing.md),
            )
        },
    )
}

/** Alignment used by screens that position the host inside their own `Box`. */
val MessageHostAlignment: Alignment = Alignment.TopCenter

/**
 * Fraction of the container's height the message is pushed down from the top.
 *
 * Roughly a fifth: far enough down that it does not sit through the collapsing header on
 * screens that have one, and far enough above the pager bar and the navigation bar at the
 * bottom that the two can never overlap. A fraction rather than a fixed dp so a tall phone
 * and a short one land in the same visual band.
 */
const val MESSAGE_TOP_FRACTION = 0.18f

/** Keeps a long message readable without spanning the whole width of a tablet. */
private val MESSAGE_MAX_WIDTH = 560.dp
