package app.yandemobile.client.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.yandemobile.client.core.util.ImageProgressTracker

/**
 * The "bytes are still arriving" bar, in whichever of its two shapes applies.
 *
 * * a known total - a bar that fills from the left;
 * * no total (a chunked response) - a short segment sliding back and forth.
 *
 * Drawn rather than laid out: the bar is an overlay on a picture, so it must never
 * influence the tile's size. That matters most in the staggered grid, where any change to a
 * tile's height reflows the whole column.
 *
 * Used by both the grid tile and the detail page so the two read as the same element.
 *
 * @param fraction 0..1, or [ImageProgressTracker.UNKNOWN] for the indeterminate shape.
 */
@Composable
fun IndeterminateOrFraction(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    if (fraction == ImageProgressTracker.UNKNOWN) {
        // The sliding segment. Two full traversals per cycle, and it starts and ends off
        // screen so the eye reads it as continuous motion rather than as a bar resetting.
        val transition = rememberInfiniteTransition(label = "loadProgressIndeterminate")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = INDETERMINATE_CYCLE_MILLIS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "loadProgressPhase",
        )
        ProgressTrack(
            color = color,
            modifier = modifier,
        ) { w, h ->
            // A third of the width, sliding from just off the left edge to just off the
            // right one.
            val segment = w * INDETERMINATE_SEGMENT_FRACTION
            val travel = w + segment
            val x = travel * phase - segment
            drawRect(
                color = color,
                topLeft = Offset(x, 0f),
                size = Size(segment, h),
            )
        }
    } else {
        ProgressTrack(
            color = color,
            modifier = modifier,
        ) { w, h ->
            val filled = (w * fraction.coerceIn(0f, 1f)).coerceAtLeast(0f)
            // The track: an empty rail the fill travels along. Without it the bar is
            // invisible at 0% - which is exactly the moment the user is staring at a blank
            // screen wondering whether anything is happening. A faint rail says "this is
            // the distance to cover" before there is any progress on it.
            drawRect(
                color = color.copy(alpha = TRACK_ALPHA),
                topLeft = Offset.Zero,
                size = Size(w, h),
            )
            if (filled > 0f) {
                // A soft leading edge: the tip of the bar is the part that is still moving,
                // so fading it makes the fill read as a line being drawn rather than a
                // rectangle being resized.
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(color, color.copy(alpha = 0.55f)),
                        startX = 0f,
                        endX = filled,
                    ),
                    topLeft = Offset.Zero,
                    size = Size(filled, h),
                )
            }
        }
    }
}

/** Shared shell: sizes the canvas and hands both dimensions to the drawing lambda. */
@Composable
private fun ProgressTrack(
    color: Color,
    modifier: Modifier = Modifier,
    draw: androidx.compose.ui.graphics.drawscope.DrawScope.(w: Float, h: Float) -> Unit,
) {
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .fillMaxWidth()
            .drawWithContent {
                drawContent()
                draw(size.width, size.height)
            },
    )
}

/** One full sweep of the indeterminate segment. Slow enough not to strobe. */
private const val INDETERMINATE_CYCLE_MILLIS = 1100

/** Width of the sliding segment, as a fraction of the track. */
private const val INDETERMINATE_SEGMENT_FRACTION = 0.32f

/**
 * Opacity of the empty rail behind the fill.
 *
 * Low enough to read as a hint of the distance still to cover rather than as a bar that is
 * already partly filled - a bright track would look like progress that has not happened.
 */
private const val TRACK_ALPHA = 0.22f
