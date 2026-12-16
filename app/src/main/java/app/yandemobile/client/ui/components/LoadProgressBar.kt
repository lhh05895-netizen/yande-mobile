package app.yandemobile.client.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import app.yandemobile.client.core.util.ImageProgressTracker
import kotlin.math.min

/**
 * The loading progress as a **ring**, filling clockwise from the top.
 *
 * ## Where it is used
 *
 * Everywhere the app shows how much of a picture is left: a corner of a grid tile, a corner
 * of the detail page when a preview is already on screen, and the **centre** of the detail
 * page while there is nothing to look at yet. One shape for all three, so the indicator
 * always means the same thing.
 *
 * ## Why a ring
 *
 * Earlier attempts were a bar along one edge, a frame round the whole picture, and a
 * diagonal wipe. The bar was too easy to miss on a full-bleed photo; the frame was always
 * there, so it read as chrome rather than as progress. A ring is the shape everyone already
 * reads as "percent done": no legend, no learning, and being small and to one side it
 * neither covers the artwork nor surrounds it.
 *
 * A faint track is drawn behind the arc so the ring reads as a dial with a distance to cover
 * rather than as a lone stroke that grows - especially at 0%, which is the moment the user is
 * most in need of a sign that something is under way.
 *
 * @param fraction 0..1, or [ImageProgressTracker.UNKNOWN] for the indeterminate shape - a
 *   short arc chasing round the ring instead of filling it.
 * @param color the arc's colour, from the user's "加载进度" setting.
 * @param strokePx stroke width in pixels. The caller converts from dp.
 */
@Composable
fun RingProgress(
    fraction: Float,
    color: Color,
    strokePx: Float,
    modifier: Modifier = Modifier,
) {
    if (fraction == ImageProgressTracker.UNKNOWN) {
        // No denominator: a short arc chasing round the ring. One lap per cycle, starting
        // from the top like the determinate form.
        val transition = rememberInfiniteTransition(label = "ringProgressIndeterminate")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = INDETERMINATE_CYCLE_MILLIS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "ringProgressPhase",
        )
        Canvas(modifier = modifier) {
            val r = (min(size.width, size.height) - strokePx) / 2f
            val topLeft = Offset(center.x - r, center.y - r)
            val arcSize = Size(r * 2f, r * 2f)
            drawArc(
                color = color.copy(alpha = TRACK_ALPHA),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            drawArc(
                color = color,
                startAngle = -90f + 360f * phase,
                sweepAngle = 360f * INDETERMINATE_SEGMENT_FRACTION,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
    } else {
        Canvas(modifier = modifier) {
            val r = (min(size.width, size.height) - strokePx) / 2f
            val topLeft = Offset(center.x - r, center.y - r)
            val arcSize = Size(r * 2f, r * 2f)
            drawArc(
                color = color.copy(alpha = TRACK_ALPHA),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            val filled = 360f * fraction.coerceIn(0f, 1f)
            if (filled > 0f) {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = filled,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
    }
}

/** One full sweep of the indeterminate segment. Slow enough not to strobe. */
private const val INDETERMINATE_CYCLE_MILLIS = 1100

/** Width of the sliding segment, as a fraction of the ring. */
private const val INDETERMINATE_SEGMENT_FRACTION = 0.32f

/**
 * Opacity of the empty rail behind the fill.
 *
 * Low enough to read as a hint of the distance still to cover rather than as a ring that is
 * already partly filled - a bright track would look like progress that has not happened.
 */
private const val TRACK_ALPHA = 0.22f
