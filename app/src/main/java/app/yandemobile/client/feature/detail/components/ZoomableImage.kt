package app.yandemobile.client.feature.detail.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.yandemobile.client.core.model.Post
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision

private const val MIN_SCALE = 1f
private const val MAX_SCALE = 5f
private const val DOUBLE_TAP_SCALE = 2.5f

/** Float comparisons on user-driven gestures need slack. */
private const val EPSILON = 0.01f

/**
 * One image of the detail pager with free pinch-zoom and panning.
 *
 * Gesture design — the part that is easy to get wrong:
 *
 * * **Pinch works from 1x.** The transform handler is attached unconditionally. An earlier
 *   version only attached it while already zoomed in, which meant the first pinch did
 *   nothing and double tap was the only way in.
 * * **The pager keeps horizontal drags at 1x.** A single-finger pan must reach the pager, so
 *   the handler runs in the [PointerEventPass.Initial] pass, learns from the first events
 *   how many fingers are down, and stays **passive** — consuming nothing — unless it is
 *   pinching or the image is already zoomed. Passivity is what leaves the event stream
 *   intact for the pager.
 * * **Panning has no dead zones.** The offset is clamped against the current scale on every
 *   event, so any part of the image can be reached once zoomed, and zooming back out pulls
 *   it into view again.
 *
 * Double tap still jumps to a comfortable zoom; a single tap is forwarded so the caller can
 * toggle its chrome.
 */
@Composable
fun ZoomableImage(
    post: Post,
    imageUrl: String,
    onZoomChange: (zoomedIn: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Single tap, used by the caller to toggle the meta panel. */
    onTap: () -> Unit = {},
) {
    val context = LocalContext.current

    var scale by remember(imageUrl) { mutableFloatStateOf(MIN_SCALE) }
    var offsetX by remember(imageUrl) { mutableFloatStateOf(0f) }
    var offsetY by remember(imageUrl) { mutableFloatStateOf(0f) }

    val animatedScale by animateFloatAsState(targetValue = scale, label = "zoomScale")

    // Gesture coroutines capture state by reference; read the latest callbacks without
    // restarting them on every recomposition.
    val currentOnZoomChange by rememberUpdatedState(onZoomChange)
    val currentOnTap by rememberUpdatedState(onTap)

    fun reset() {
        scale = MIN_SCALE
        offsetX = 0f
        offsetY = 0f
        currentOnZoomChange(false)
    }

    // Reset when this slot is reused for a different image.
    LaunchedEffect(imageUrl) { reset() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        // BoxWithConstraints for the same reason as the grid cells: without a size, Coil
        // decodes at the source's own dimensions. A `sample` image here is routinely
        // 2000-4000px wide, which is a 30-60MB bitmap for a screen that can show ~1080px -
        // and the pager keeps neighbours composed, so several of those are live at once.
        // That allocation, not the download, is what made opening the detail page feel
        // heavy.
        //
        // Note this is NOT a quality reduction: the URL is unchanged, only the decode
        // target. Zooming still has the full source available because Coil decodes from
        // the cached original, but the resident bitmap matches the screen.
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.roundToPx() }
            val heightPx = with(density) { maxHeight.roundToPx() }

            // Remembered on the url *and* the target size: a rebuilt request object is a new
            // cache key, so Coil re-decoded the image continuously while a finger was down.
            // That was the largest source of jank in the pager.
            val request = remember(imageUrl, widthPx, heightPx) {
                ImageRequest.Builder(context)
                    .data(imageUrl)
                    .crossfade(true)
                    // FIT, not EXACT: the image is letterboxed into the screen, so the
                    // decoded bitmap stays within these bounds at its own aspect ratio
                    // instead of being stretched or cropped to them.
                    .size(widthPx, heightPx)
                    .precision(Precision.INEXACT)
                    .build()
            }

        SubcomposeAsyncImage(
            model = request,
            contentDescription = "post ${post.id}",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = animatedScale
                    scaleY = animatedScale
                    translationX = offsetX
                    translationY = offsetY
                }
                // Tap handling never consumes a drag, so attaching it unconditionally is
                // safe and keeps double/single tap independent of the transform handler.
                .pointerInput(imageUrl) {
                    detectTapGestures(
                        onTap = { currentOnTap() },
                        onDoubleTap = { tapOffset ->
                            if (scale > MIN_SCALE + EPSILON) {
                                reset()
                            } else {
                                val maxX = (size.width * (DOUBLE_TAP_SCALE - 1f)) / 2f
                                val maxY = (size.height * (DOUBLE_TAP_SCALE - 1f)) / 2f
                                // Zoom toward the tapped point rather than the centre.
                                offsetX =
                                    ((size.width / 2f - tapOffset.x) * (DOUBLE_TAP_SCALE - 1f))
                                        .coerceIn(-maxX, maxX)
                                offsetY =
                                    ((size.height / 2f - tapOffset.y) * (DOUBLE_TAP_SCALE - 1f))
                                        .coerceIn(-maxY, maxY)
                                scale = DOUBLE_TAP_SCALE
                                currentOnZoomChange(true)
                            }
                        },
                    )
                }
                // Always attached; consumes only once the gesture is ours. See the doc
                // comment: consuming unconditionally breaks the pager, and attaching
                // conditionally breaks the first pinch.
                .pointerInput(imageUrl) {
                    awaitEachGesture {
                        // Initial pass sees the pointer count before children claim it.
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)

                        // Whether this gesture stream belongs to the image rather than the
                        // pager. Latched on the first decisive event so the decision cannot
                        // flip mid-gesture.
                        var owned = false

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break

                            if (!owned) {
                                val shouldOwn = pressed.size > 1 || scale > MIN_SCALE + EPSILON
                                if (!shouldOwn) {
                                    // Passive: let the pager have the drag.
                                    continue
                                }
                                owned = true
                            }

                            val zoom = event.calculateZoom()
                            if (zoom != 1f) {
                                scale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
                            }

                            val pan = event.calculatePan()
                            if (pan != Offset.Zero) {
                                offsetX += pan.x
                                offsetY += pan.y
                            }

                            // Re-clamped every event so the image can never be dragged past
                            // its own edge, at any scale.
                            val maxX = (size.width * (scale - 1f)) / 2f
                            val maxY = (size.height * (scale - 1f)) / 2f
                            offsetX = offsetX.coerceIn(-maxX, maxX)
                            offsetY = offsetY.coerceIn(-maxY, maxY)

                            currentOnZoomChange(scale > MIN_SCALE + EPSILON)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }
                },
            loading = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp), color = Color.White)
                }
            },
            error = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(text = "图片加载失败", color = Color.White)
                }
            },
            success = { SubcomposeAsyncImageContent() },
        )
        }
    }
}
