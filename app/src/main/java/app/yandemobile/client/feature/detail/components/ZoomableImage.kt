package app.yandemobile.client.feature.detail.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.ImagePreloader
import app.yandemobile.client.core.util.ImageProgressTracker
import app.yandemobile.client.core.util.RevealMemory
import app.yandemobile.client.core.util.fallbackQuality
import app.yandemobile.client.ui.components.IndeterminateOrFraction
import app.yandemobile.client.ui.components.LocalLoadProgress
import app.yandemobile.client.ui.components.LocalRevealGlare
import app.yandemobile.client.ui.theme.tint
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MIN_SCALE = 1f
private const val MAX_SCALE = 5f

/**
 * The "sharper photo has landed" glare - the same gesture the grid tiles use.
 *
 * A wide diagonal band of cool near-white slides across the screen once. See the grid tile's
 * copy of these constants for why the band is shaped the way it is.
 */
private const val SHARPEN_SWEEP_BAND_FRACTION = 0.55f

/** How long the glare takes on the detail page - a touch slower than the grid's. */
private const val SHARPEN_SWEEP_MILLIS = 1060

/** Opacity of the glare's tinted flanks. Higher than the core - see the grid tile. */
private const val TINT_ALPHA = 0.55f

/**
 * Width of the centred loading bar, as a fraction of the screen.
 *
 * Not full width: a bar that spans the whole screen reads as a chrome element, while a
 * shorter one looks like it belongs to the picture being fetched and leaves the rest of the
 * screen as pure black.
 */
private const val CENTER_PROGRESS_WIDTH_FRACTION = 0.5f

/** Opacity of the band's white core. Milder than the tile's - this fills the screen. */
private const val CORE_ALPHA = 0.32f

/**
 * How much the picture grows during the reveal, then eases back to 1.0.
 *
 * Milder than the grid tile's: this fills the screen, so the same lift that reads as a small
 * swell on a tile would read as a lurch here.
 */
private const val REVEAL_PEAK_SCALE = 1.03f

/** How long the zoom-in takes. */
private const val REVEAL_ZOOM_IN_MILLIS = 180

/** How long the zoom-back takes. */
private const val REVEAL_ZOOM_OUT_MILLIS = 360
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
    /**
     * Which quality [imageUrl] was built from, or null when the caller has no fallback
     * rendition to offer.
     *
     * Null keeps the exact behaviour this composable always had: one request, one quality,
     * a spinner until it lands. Supplying it opts into the two-step reveal - the cheapest
     * rendition is shown at once so the page is never blank, the full [imageUrl] is
     * prefetched in the background, and the sharp image replaces the soft one once it is
     * on disk.
     */
    quality: ImageQuality? = null,
) {
    val context = LocalContext.current
    val preloader = remember(context) { ImagePreloader(context) }

    // ## The two-step reveal
    //
    // When a target quality is supplied, the page must never sit on a blank spinner while a
    // 1-7MB image arrives. Two things happen, in this order:
    //
    // 1. the cheapest rendition of the same work is requested immediately, so a recognisable
    //    picture is on screen in a second or two;
    // 2. the chosen rendition is fetched in the background, and once it is on disk the
    //    visible request for it is a cache hit - the sharp image replaces the soft one with
    //    no spinner in between.
    //
    // The prefetch is fire-and-forget relative to the UI: a failure leaves the soft picture
    // up, because a deck of fallbacks is still better than a black screen.
    //
    // When no quality is supplied - the default - none of this runs and the composable
    // behaves exactly as it always has: one request, one quality, a spinner until it lands.
    val fallbackQuality = remember(post.id, quality, imageUrl) {
        quality?.fallbackQuality(post)
    }
    val fallbackUrl = remember(post.id, fallbackQuality) {
        fallbackQuality?.let(post::imageUrl).orEmpty()
    }
    // The request actually on screen. The fallback is shown only while the target is not
    // ready yet, so the sharp image appears the moment it is available rather than one
    // frame after the transition - and never the other way round.
    var showTarget by remember(post.id, imageUrl) { mutableStateOf(fallbackUrl.isBlank()) }
    val displayUrl = if (showTarget || fallbackUrl.isBlank()) imageUrl else fallbackUrl

    // Announcing that the picture is on screen, exactly as the grid tiles do.
    //
    // It plays when the image lands - whether that came straight from the network or
    // replaced a cheap rendition - so it works with the progressive-load switch off too.
    // `revealed` latches on the first completion so a page swiped away from and back to does
    // not replay it.
    //
    // Configuration (colour family, strength, width) comes from the shell via
    // [LocalRevealGlare]; the shape is fixed.
    val glare = LocalRevealGlare.current
    val sharpenSweep = remember { Animatable(0f) }
    // The zoom half of the reveal.
    val revealScale = remember { Animatable(1f) }
    // Whether this picture has already played its reveal is kept in [RevealMemory], not in
    // a `remember` flag: the pager disposes pages that scroll out of view, so the flag was
    // rebuilt on every re-entry and a page swiped away from and back to played again.
    val scope = rememberCoroutineScope()
    val playReveal = {
        // The spot and the quality are both part of the key: this page gets its own reveal
        // even when the grid already played for the same work and the same quality - opening
        // a picture full screen is a new arrival. `SAMPLE` stands in when no quality was
        // supplied - the same default the prefetch below uses.
        if (RevealMemory.consume(
            post.id,
            quality ?: ImageQuality.SAMPLE,
            RevealMemory.RevealSpot.DETAIL,
        )) {
            scope.launch {
                launch {
                    sharpenSweep.snapTo(0f)
                    sharpenSweep.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = SHARPEN_SWEEP_MILLIS,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                    // Back to idle so a page nobody is upgrading composes nothing extra.
                    sharpenSweep.snapTo(0f)
                }
                launch {
                    revealScale.snapTo(1f)
                    revealScale.animateTo(
                        targetValue = REVEAL_PEAK_SCALE,
                        animationSpec = tween(
                            durationMillis = REVEAL_ZOOM_IN_MILLIS,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                    revealScale.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = REVEAL_ZOOM_OUT_MILLIS,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                }
            }
        }
    }
    val sweepProgress by sharpenSweep.asState()
    val revealZoom by revealScale.asState()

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
    //
    // Keyed on the target URL, not the one on screen. The two-step reveal swaps the soft
    // rendition for the sharp one under the user's fingers, and resetting on that swap would
    // throw away whatever zoom and pan they had already set up - the picture would jump back
    // to 1x the instant it sharpened. A quality toggle does change the target, so that still
    // resets, which is the behaviour the screen has always had.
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

            // Runs only when there is a fallback to show and the target has not landed yet.
            // It keys on the target URL rather than the visible one, so swapping the soft
            // picture for the sharp one cannot restart it - and keying on the post id means
            // a swipe starts a fresh prefetch for the next work.
            //
            // The size passed here is the very number the visible request uses below. That
            // matters: Coil's disk cache is keyed by URL alone, but its *memory* cache key is
            // derived from url + size, so a prefetch under a different size would leave the
            // visible request to decode the same bytes all over again.
            LaunchedEffect(post.id, imageUrl, fallbackUrl, widthPx, heightPx) {
                if (fallbackUrl.isBlank() || showTarget) return@LaunchedEffect
                if (widthPx <= 0 || heightPx <= 0) return@LaunchedEffect
                // Already resident: skip the soft step entirely so a page the user has just
                // come back to does not flash the cheap rendition before the good one.
                if (preloader.isCached(imageUrl)) {
                    showTarget = true
                    return@LaunchedEffect
                }
                // Decode for exactly the bounds the visible request below asks for - see the
                // note above about why the two have to agree.
                val fetched = withContext(Dispatchers.IO) {
                    preloader.preload(
                        post = post,
                        quality = quality ?: ImageQuality.SAMPLE,
                        widthPx = widthPx,
                        heightPx = heightPx,
                    )
                }
                // A failed prefetch leaves the soft picture in place. The visible request
                // below still runs against the target URL when the user scrolls back, and
                // its own error state is the one that matters.
                if (fetched) showTarget = true
            }

            // Remembered on the url *and* the target size: a rebuilt request object is a new
            // cache key, so Coil re-decoded the image continuously while a finger was down.
            // That was the largest source of jank in the pager.
            val request = remember(displayUrl, widthPx, heightPx) {
                ImageRequest.Builder(context)
                    .data(displayUrl)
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
            // Fires when the picture is on screen - the moment the glare announces. See
            // [playReveal]. Only the **chosen** rendition counts: with progressive loading
            // on, the cheap preview lands here first too, and a glare for that would put a
            // second one in the middle of the swap.
            onSuccess = { if (displayUrl == imageUrl) playReveal() },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Multiplied by the reveal rather than replaced by it: the user's pinch
                    // zoom and pan own these two fields, and the reveal must not fight them.
                    // At rest `revealZoom` is 1.0, so nothing is left behind.
                    scaleX = animatedScale * revealZoom
                    scaleY = animatedScale * revealZoom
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
                // ## Two shapes, chosen by what the user can already see
                //
                // This slot only runs when there is **nothing on screen yet** - the
                // progressive-load fallback (when there is one) would have put a picture in
                // the success branch instead, so arriving here means the page is black.
                //
                // With nothing to look at, the centre of the screen is where the eye is,
                // and a bar there is much easier to read than a thin line on the bottom
                // edge - which is what this used to draw, alongside a spinner. Two
                // indicators for one wait was one too many, and the spinner said nothing
                // about how long was left.
                //
                // When a fallback *is* on screen the bar moves to the picture's bottom edge
                // instead - see the overlay below - so it never covers the artwork the user
                // is already looking at.
                val prefs = LocalLoadProgress.current
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (prefs.enabled) {
                        // The **chosen** rendition's progress, not the visible one's: this
                        // slot only runs while the screen is still black, and the thing the
                        // user is waiting for is the picture they asked for.
                        //
                        // A null reading is treated as 0%, not as "nothing to show". This
                        // slot is on screen precisely while the wait is happening; a missing
                        // tracker entry means the first byte has not arrived yet (or the
                        // request is queued behind another), which is the one moment the
                        // user most needs to see that something is under way. Drawing the
                        // empty track covers it.
                        val fraction = ImageProgressTracker.progressOf(imageUrl) ?: 0f
                        IndeterminateOrFraction(
                            fraction = fraction,
                            color = prefs.color?.tint() ?: glare.color.tint(),
                            modifier = Modifier
                                .fillMaxWidth(CENTER_PROGRESS_WIDTH_FRACTION)
                                .height(prefs.thicknessDp.dp),
                        )
                    } else {
                        // The user turned the progress bar off. The spinner is what shows
                        // that something is happening at all, so it stays as the fallback
                        // rather than leaving a black screen.
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = Color.White,
                        )
                    }
                }
            },
            error = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(text = "图片加载失败", color = Color.White)
                }
            },
            success = { SubcomposeAsyncImageContent() },
        )

        // The reveal glare, drawn over the picture and only while it is running - a page
        // nobody has just opened composes nothing extra at all. Same shape as the grid
        // tile's; the colour family, strength and width come from the user's settings.
        if (sweepProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawContent()
                        val w = size.width
                        val h = size.height
                        val diagonal = hypot(w, h)
                        val ux = w / diagonal
                        val uy = h / diagonal
                        // The user's width, as on the tile: 0.5 is the tuned default.
                        val bandWidth = diagonal *
                            (SHARPEN_SWEEP_BAND_FRACTION * (0.5f + glare.width))
                        val travel = diagonal + bandWidth * 2f
                        val head = travel * sweepProgress
                        val startDist = head - bandWidth
                        val endDist = head
                        // The user's strength scales every stop, so one control works
                        // whatever colour is chosen.
                        val gain = 0.4f + glare.intensity * 1.2f
                        val tintAlpha = (TINT_ALPHA * gain).coerceIn(0f, 1f)
                        val coreAlpha = (CORE_ALPHA * gain).coerceIn(0f, 1f)
                        val tint = glare.color.tint()
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    // The chosen colour, stronger than the core - see the
                                    // grid tile's copy of these two constants.
                                    tint.copy(alpha = tintAlpha),
                                    Color.White.copy(alpha = coreAlpha),
                                    tint.copy(alpha = tintAlpha),
                                    Color.Transparent,
                                ),
                                start = Offset(ux * startDist, uy * startDist),
                                end = Offset(ux * endDist, uy * endDist),
                            ),
                            topLeft = Offset.Zero,
                            size = Size(w, h),
                        )
                    },
            )
        }

        // The loading bar for a page that already has a picture on screen - the
        // progressive-load case, where a cheap rendition is showing and the chosen one is
        // still arriving.
        //
        // ### Why this reads `imageUrl` and not `displayUrl`
        //
        // The bytes being waited for are always the **chosen** rendition's - with
        // progressive loading on they are fetched by the preloader, which requests
        // `imageUrl` too. The previous version gated on `displayUrl == imageUrl`, which is
        // false for exactly this case (displayUrl is the cheap fallback), so the bar never
        // appeared while a fallback was showing: the one scenario it was written for.
        //
        // ### The shape, and why it is not the same as the black-screen case
        //
        // Here there is already a photograph on screen, so the bar must not cover it. It
        // runs along the bottom edge instead - see the black-screen case in the `loading`
        // slot for the centred form.
        //
        // It is drawn only while the chosen rendition is genuinely in flight: the track entry
        // exists from the first byte to the last and is dropped on completion, at which point
        // `onSuccess` fires and the reveal glare takes over. The two never overlap.
        val progressPrefs = LocalLoadProgress.current
        val targetInFlight = if (progressPrefs.enabled) {
            ImageProgressTracker.progressOf(imageUrl)
        } else {
            null
        }
        // Only when a fallback is actually on screen: with no fallback the picture area is
        // black and the centred bar in the `loading` slot owns this state instead.
        if (targetInFlight != null && displayUrl != imageUrl) {
            IndeterminateOrFraction(
                fraction = targetInFlight,
                color = progressPrefs.color?.tint() ?: glare.color.tint(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(progressPrefs.thicknessDp.dp),
            )
        }
        }
    }
}
