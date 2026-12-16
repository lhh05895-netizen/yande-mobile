package app.yandemobile.client.feature.gallery.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import app.yandemobile.client.R
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.ImagePreloader
import app.yandemobile.client.core.util.ImageProgressTracker
import app.yandemobile.client.core.util.RevealMemory
import app.yandemobile.client.core.util.fallbackQuality
import app.yandemobile.client.ui.components.IndeterminateOrFraction
import app.yandemobile.client.ui.components.LocalLoadProgress
import app.yandemobile.client.ui.components.LocalProgressiveImages
import app.yandemobile.client.ui.components.LocalRevealGlare
import app.yandemobile.client.ui.components.isPostVisible
import app.yandemobile.client.ui.theme.tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/** Ratio for uniform grid cells; 3:4 reads as portrait without wasting width. */
private const val FIXED_CELL_RATIO = 0.75f

/**
 * Extreme panoramas and extreme skyscrapers are clamped, otherwise a single 10:1 image
 * would occupy a whole screen in the staggered layout.
 */
private const val MIN_RATIO = 0.35f
private const val MAX_RATIO = 2.5f

/** Matches the grid's default `gridSpacing`, used when a caller does not pass one. */
private const val DEFAULT_GRID_SPACING = 8

/**
 * The "sharper photo has landed" glare.
 *
 * A wide diagonal band of the theme's accent slides across the tile once. Its width is a
 * fraction of the tile's diagonal rather than a pixel figure, so it reads the same on a small
 * square tile and on a tall panoramic one.
 */
private const val SHARPEN_SWEEP_BAND_FRACTION = 0.55f

/**
 * How long the glare takes. Slow enough to actually be seen - the previous hairline sweep
 * was over almost before it registered, and a fast one reads as a flicker.
 */
private const val SHARPEN_SWEEP_MILLIS = 980

/**
 * Opacity of the glare's tinted flanks - the parts either side of the highlight, fading to
 * nothing at the band's edges.
 *
 * **Higher than [CORE_ALPHA]**, and that ordering is the whole point: this is the stop that
 * carries the user's chosen colour. While the white core was the brighter of the two, every
 * colour in the set looked identical - the white simply washed the tint out.
 */
private const val TINT_ALPHA = 0.55f

/**
 * Opacity of the band's white core - a highlight, not the main event.
 *
 * Kept below [TINT_ALPHA] so the chosen colour reads, but present: without any core the band
 * stops looking like a reflection and starts looking like a coloured stripe.
 */
private const val CORE_ALPHA = 0.40f

/**
 * How much the tile grows during the reveal, then eases back to 1.0.
 *
 * Small on purpose: a grid tile that visibly swells would be distracting next to the dozen
 * that are not animating, and a staggered grid reflows on size changes. This is applied to
 * the picture's layer only, so the tile's own bounds - and everything laid out against them
 * - never move.
 */
private const val REVEAL_PEAK_SCALE = 1.045f

/** How long the zoom-in takes. */
private const val REVEAL_ZOOM_IN_MILLIS = 180

/** How long the zoom-back takes. */
private const val REVEAL_ZOOM_OUT_MILLIS = 360

/**
 * One tile of the gallery.
 *
 * The aspect ratio comes from the API's `width`/`height` rather than the decoded bitmap, so
 * cells reserve their final size before the image arrives and the grid never jumps.
 *
 * @param fixedAspectRatio forces a uniform 3:4 cell for the fixed-column grids. Those
 *   layouts cannot absorb variable heights the way the staggered one does, so images are
 *   cropped to a constant ratio instead of stretching the row.
 * @param onLongClick optional long-press action, used by screens that offer removal.
 * @param quality which rendition to load; the caller passes the user's grid-quality setting.
 * @param isFavorite whether to draw the filled heart. Null hides the quick action entirely,
 *   which is what the favourites screen wants — there, every tile is already a favourite.
 * @param downloadState what the download shortcut should show. Null hides it.
 * @param onToggleFavorite quick favourite action, independent of opening the post.
 * @param onFavoriteLongPress long press on the heart; opens the folder picker.
 * @param onDownload quick download action, independent of opening the post.
 * @param onDownloadLongPress long press on the download button; opens the collection
 *   picker.
 */
@Composable
fun PostCard(
    post: Post,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fixedAspectRatio: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    quality: ImageQuality = ImageQuality.SAMPLE,
    isFavorite: Boolean? = null,
    downloadState: QuickDownloadState? = null,
    onToggleFavorite: (() -> Unit)? = null,
    onFavoriteLongPress: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onDownloadLongPress: (() -> Unit)? = null,
    /**
     * Gutter of the grid this tile sits in, in dp.
     *
     * Only used to work out the tile's pixel width for the image request. Passed in rather
     * than measured with BoxWithConstraints: inside a lazy staggered grid, measuring forces
     * a second layout pass per tile whose height depends on its content, and the size churn
     * that follows scrambled the grid's scroll position.
     */
    gridSpacing: Int = DEFAULT_GRID_SPACING,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    // From the shell, not a parameter - see [LocalProgressiveImages]. Defaults to false, so
    // every grid renders exactly as it did before when the setting is off.
    val progressiveLoad = LocalProgressiveImages.current
    val preloader = remember(context) { ImagePreloader(context) }
    // The reveal animation runs in its own scope: it is triggered from an image callback,
    // not from composition, so there is no `LaunchedEffect` to hang it on.
    val scope = rememberCoroutineScope()

    val ratio = if (fixedAspectRatio) {
        FIXED_CELL_RATIO
    } else {
        post.aspectRatio.coerceIn(MIN_RATIO, MAX_RATIO)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // Clipped to the card, not merely rounded. `clip` alone shapes the background and
            // the image but does not stop a child from drawing *outside* the bounds - and the
            // quick-action column is positioned from the top-right corner, so anything that
            // pushed it upward escaped the tile and painted over the row above it. Bounding it
            // here keeps every part of the tile inside its own cell.
            .clip(RoundedCornerShape(12.dp))
            .clipToBounds()
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            ),
    ) {
        // `remember` on the request and the url is what keeps scrolling smooth. Building an
        // ImageRequest on every recomposition allocates a new key, so Coil treats each
        // frame as a fresh load and restarts the crossfade - which is exactly the stutter
        // a long page produces. Keyed on the two inputs that actually change.
        val imageUrl = remember(post.id, quality) { post.imageUrl(quality) }

        // ## The two-step reveal, for a grid tile
        //
        // Off unless the shell says the setting is on (see [LocalProgressiveImages]). The
        // shape is: draw the cheapest rendition immediately, and *upgrade* to [quality] once
        // that has been fetched. A slow connection then shows something recognisable in a
        // second or two instead of a screenful of grey rectangles.
        //
        // The upgrade is deliberately one-way: once the tile has moved to the chosen
        // rendition it never falls back, so the picture cannot flicker between two images.
        val fallbackQuality = remember(post.id, quality, progressiveLoad) {
            if (progressiveLoad) quality.fallbackQuality(post) else null
        }
        val fallbackUrl = remember(post.id, fallbackQuality) {
            fallbackQuality?.let(post::imageUrl).orEmpty()
        }
        // Starts true when there is nothing cheaper to show - which is also what makes the
        // default (off) path behave exactly as it always has.
        var showTarget by remember(post.id, imageUrl, progressiveLoad) {
            mutableStateOf(fallbackUrl.isBlank())
        }
        val displayUrl = if (showTarget || fallbackUrl.isBlank()) imageUrl else fallbackUrl

        // The request names its target pixels, but the SIZE is not measured here.
        //
        // An earlier version wrapped this in a `BoxWithConstraints` to learn the cell's
        // width. That was wrong for a lazy staggered grid: BoxWithConstraints reports its
        // own constraints, and inside a staggered grid the height of a cell depends on the
        // height of what it contains - so reading the width forced a second measure pass
        // per tile, and on a long list the resulting size churn scrambled the grid's scroll
        // position (a downward swipe could land the user back at the top).
        //
        // Instead the size is derived from the density-scaled density-independent cell
        // width, which is what the layout already uses to place tiles. No measurement, no
        // extra pass, and the decode target is still the same number of pixels.
        val screenWidthDp = configuration.screenWidthDp
        val widthPx = remember(density, screenWidthDp, gridSpacing) {
            // Two columns, `gridSpacing` between them and the same on each side - see the
            // grid's contentPadding and horizontalArrangement.
            //
            // Only a decode target, so an inexact figure is harmless: the image is clipped
            // to the cell either way and Coil rounds the result down to a power of two
            // anyway. Being wrong here would cost a little memory, never correctness - which
            // is the whole reason this is preferred over measuring the cell.
            val cellDp = ((screenWidthDp - gridSpacing * 3) / 2).coerceAtLeast(1)
            with(density) { cellDp.dp.roundToPx() }
        }
        val heightPx = remember(widthPx, ratio) { (widthPx / ratio).toInt() }

        // Fetches [quality] in the background so the swap below is a cache hit rather than a
        // second network wait. Keyed on the target URL, not the visible one, so swapping the
        // soft picture for the sharp one cannot restart it.
        //
        // ### Order and cancellation
        //
        // The cheap rendition is requested by the visible `AsyncImage` below, which starts on
        // the first composition frame - so something is on screen regardless of what this
        // effect is doing. This effect only *upgrades* the tile: it fetches the chosen
        // rendition, gated to a couple at a time so a screenful does not swamp the pipe, and
        // then flips the tile over to it.
        //
        // Both halves are cancellable, and that is the point. A tile scrolled out of the
        // composition cancels its prefetch (and its waiter in the gate queue), so a flick
        // past a hundred tiles leaves almost nothing behind - only the handful still on
        // screen continue. The visible request is likewise cancelled by Coil when the tile
        // disposes.
        //
        // When the chosen rendition is already on disk the prefetch is a cache hit and
        // returns at once, `showTarget` flips, and the cheap rendition that was mid-flight
        // is dropped: the sharp image was never going to be beaten by a soft one.
        // ## Only fetch for tiles the user is actually looking at
        //
        // A lazy grid keeps a tile composed for a while after it scrolls away - that buffer
        // is what makes scrolling smooth - so "am I composed?" is the wrong question. The
        // grid publishes the tiles that are really on screen (plus a row of margin) and this
        // reads its own id out of that set.
        //
        // A tile that has been scrolled past therefore stops *before* its prefetch starts,
        // and a tile that scrolls back in starts it again - `isVisible` is an effect key, so
        // re-entering the viewport re-runs this. Skipping is not a failure: the cheap
        // rendition already on screen stays put, and nothing is spent on a picture the user
        // has moved away from.
        //
        // When no grid publishes a set (any screen that does not opt in), [isPostVisible]
        // answers true and behaviour is exactly as before.
        val isVisible = isPostVisible(post.id)
        LaunchedEffect(post.id, imageUrl, fallbackUrl, widthPx, heightPx, isVisible) {
            if (fallbackUrl.isBlank() || showTarget) return@LaunchedEffect
            if (widthPx <= 0 || heightPx <= 0) return@LaunchedEffect
            // Off screen: do not start. A prefetch already in flight is cancelled when this
            // effect re-runs, which is what stops a fast flick from leaving a queue of
            // downloads behind it.
            if (!isVisible) return@LaunchedEffect
            // Checked before the prefetch, not after: a tile whose chosen rendition is
            // already in the memory cache goes straight to it, without ever flashing the
            // cheap one - and without the pulse below, because there was no cheap picture
            // on screen to be improved by it.
            if (preloader.isCached(imageUrl)) {
                showTarget = true
                return@LaunchedEffect
            }
            val fetched = withContext(Dispatchers.IO) {
                preloader.preload(post, quality, widthPx, heightPx)
            }
            // Only flip on a real success. A failed prefetch leaves the cheap rendition on
            // screen rather than the tile's error state - a deck of soft pictures is better
            // than a screenful of error placeholders.
            if (fetched) showTarget = true
        }

        val request = remember(displayUrl, widthPx, heightPx) {
            ImageRequest.Builder(context)
                // Which rendition is decided by the caller from the user's grid-quality
                // setting; `preview_url` (150px) is too small for a ~500px cell.
                .data(displayUrl)
                .crossfade(true)
                // EXACT: decode for these pixels and no more. Also lets Coil pick a
                // sampled decode path instead of loading the full bitmap and scaling it.
                .size(widthPx, heightPx)
                .precision(Precision.EXACT)
                .build()
        }

        // ### Announcing that the picture is on screen
        //
        // The glare plays when the tile's picture lands - whether it arrived straight from the
        // network or replaced a cheap rendition. Firing on "the image loaded" rather than
        // on "the quality was upgraded" is what makes this work with the progressive-load
        // switch *off* too: a tile that just shows the picture should still get the moment of
        // arrival.
        //
        // It plays **once per tile**: `revealed` latches on first completion and never
        // clears, so scrolling back to a tile the user has already seen does not replay it.
        // A grid where every re-entry flickered light would be exhausting.
        //
        // The configuration comes from the shell via [LocalRevealGlare] - colour family,
        // strength and band width, all user-chosen. What is not configurable is the shape:
        // a diagonal band with a white core that slides once and leaves.
        val glare = LocalRevealGlare.current
        val sharpenSweep = remember { Animatable(0f) }
        // The zoom half of the reveal: the picture swells slightly and eases back.
        val revealScale = remember { Animatable(1f) }
        // Whether this picture has already played its reveal is not kept here - see
        // [RevealMemory] for why a `remember` flag could not work: a lazy grid disposes the
        // tiles that scroll off screen, so the flag was rebuilt on every re-entry and the
        // glare fired again each time the user scrolled back.

        // Triggered from the image's own onSuccess below rather than from a state flag.
        //
        // Only the **chosen** rendition counts: with progressive loading on, the cheap
        // preview would otherwise trigger a second glare mid-flight, and two glares in a row
        // is noise rather than a moment. See [onImageLoaded].
        val playReveal = {
            // `consume` both asks and marks: true the first time this post arrives at this
            // quality in this spot, false for every later onSuccess - including the ones
            // fired when the tile is disposed and re-created by a scroll. The spot is part
            // of the key so the detail page gets its own reveal even at the same quality.
            if (RevealMemory.consume(post.id, quality, RevealMemory.RevealSpot.GRID)) {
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
                        // Snap back to idle so an idle tile composes nothing - see the
                        // overlay.
                        sharpenSweep.snapTo(0f)
                    }
                    launch {
                        // In, then back out: the tile grows a touch and settles to rest.
                        // Starting from the resting value is what makes the swell visible.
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
        val scale by revealScale.asState()

        AsyncImage(
            model = request,
            contentDescription = "post ${post.id}",
            contentScale = ContentScale.Crop,
            // Fires when the picture is actually on screen - the moment the glare is
            // announcing. See [playReveal].
            //
            // Only counts when the tile is showing its **chosen** rendition. With progressive
            // loading on, the cheap preview also lands here first; playing the glare for it
            // would put a second one in the middle of the swap, which is noise rather than
            // a moment. `displayUrl == imageUrl` is exactly "this is the chosen rendition".
            onSuccess = { if (displayUrl == imageUrl) playReveal() },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                // The placeholder colour is *not* inside the scaled layer: it is what shows
                // through while the picture is still arriving, and scaling it would make the
                // empty tile breathe. Only the picture settles.
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        )

        // The glare itself. Drawn over the picture, beneath the badges and quick actions so
        // the controls are never obscured, and only while it is running - an idle tile (which
        // is nearly always) composes nothing extra at all.
        //
        // ## The loading bar, and why it cannot overlap the glare
        //
        // The bar is drawn only while bytes are still moving for the **chosen** rendition.
        // The moment the transfer ends the tracker drops the entry, the bar vanishes, and
        // only then does `onSuccess` fire and the glare start. The two are never on screen
        // together - see [revealed], which latches on completion and gates the glare.
        //
        // Only the chosen rendition is tracked (`imageUrl`), never the fallback: with
        // progressive loading on, the cheap preview arrives first, and drawing a bar for it
        // would show the bar starting over in the middle of the tile's life.
        //
        // A cached picture has no in-flight bytes at all, so the bar never appears for it -
        // which is right: there is no wait to make legible.
        //
        // Read from the tracker state map. Reading it here is what recomposes the tile as
        // the number moves; the tile is redrawn, not relaid out - the bar is drawn, not
        // laid out.
        // ### Why this reads `imageUrl` and not `displayUrl`
        //
        // The bytes being waited for are always the **chosen** rendition's - with progressive
        // loading on they are fetched by the preloader, which requests `imageUrl` too. An
        // earlier version gated on `displayUrl == imageUrl`, which is false for exactly that
        // case (displayUrl is the cheap fallback), so the bar never appeared while a fallback
        // was showing: the one scenario it was written for.
        //
        // Never drawn for the cheap rendition itself: it lands first and quickly, and a bar
        // for it would appear and then restart the instant the real image began.
        val progressPrefs = LocalLoadProgress.current
        val loadFraction = if (progressPrefs.enabled) {
            ImageProgressTracker.progressOf(imageUrl)
        } else {
            null
        }
        val barColor = progressPrefs.color?.tint() ?: glare.color.tint()

        // One wide diagonal band, not a hairline: a thin sweep along the bottom edge was
        // tried first and vanished in practice - it was too small to notice on a tile the
        // eye is only passing over, and it read like a progress bar. A broad band sliding
        // across the whole picture is unmissable, and because it travels rather than grows it
        // reads as a highlight passing over a finished photo rather than as loading.
        //
        // Its colour is a cool neutral white - see [GLARE_TINT] - transparent at both edges of
        // the band, so there is a soft leading and trailing edge instead of a hard stripe.
        if (sweepProgress > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawWithContent {
                        drawContent()
                        val w = size.width
                        val h = size.height
                        // The band slides across the tile on the diagonal, so everything is
                        // expressed in terms of that diagonal: the unit vector along it, and
                        // the projected extent of the tile on it. A band narrower than the
                        // diagonal is a band, not a wash over the whole picture.
                        val diagonal = hypot(w, h)
                        val ux = w / diagonal
                        val uy = h / diagonal
                        // The user's width: 0.5 is the tuned default, the ends are "barely
                        // wider than the highlight" and "a wash across most of the tile".
                        val bandWidth = diagonal *
                            (SHARPEN_SWEEP_BAND_FRACTION * (0.5f + glare.width))
                        // Travel far enough to clear both corners: the band is fully outside
                        // the tile at progress 0 and again at progress 1, so nothing is left
                        // half-lit at either end.
                        val travel = diagonal + bandWidth * 2f
                        // Distance along the diagonal to the band's leading edge.
                        val head = travel * sweepProgress
                        // The gradient axis runs *along* the diagonal, and the band is the
                        // span between two stops on it. Both edges fade out, so the band
                        // has no hard boundary to look like a stripe.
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
                                    // The tint side of the band, in the chosen colour. Its
                                    // alpha is now *higher* than the core's, which is what
                                    // makes the chosen colour visible at all: while the white
                                    // core was the brightest stop, every colour in the set
                                    // looked the same behind it.
                                    tint.copy(alpha = tintAlpha),
                                    // The highlight: a white core, present but no longer
                                    // brighter than the tint around it.
                                    Color.White.copy(alpha = coreAlpha),
                                    tint.copy(alpha = tintAlpha),
                                    Color.Transparent,
                                ),
                                // `start`/`end` are points on the tile, so the diagonal unit
                                // vector scaled by distance gives them.
                                start = Offset(ux * startDist, uy * startDist),
                                end = Offset(ux * endDist, uy * endDist),
                            ),
                            topLeft = Offset.Zero,
                            size = Size(w, h),
                        )
                    },
            )
        }

        // The loading bar. Drawn along the bottom edge of the tile and only while its bytes
        // are still moving - see the note above about why it and the glare never coexist.
        //
        // Two shapes:
        // * a known total -> a bar that fills from the left, which is the honest reading of
        //   "how much longer";
        // * no total (a chunked response) -> a short segment sliding back and forth, the
        //   standard way to say "still going" without inventing a denominator.
        if (loadFraction != null) {
            val thickness = progressPrefs.thicknessDp.dp
            IndeterminateOrFraction(
                fraction = loadFraction,
                color = barColor,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(thickness),
            )
        }

        // Animated/video posts only have a still preview here; flag them so the tile is not
        // mistaken for a broken image.
        if (post.isVideo || post.isAnimatedImage) {
            Badge(
                text = if (post.isVideo) "VIDEO" else "GIF",
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
            )
        }

        // Quick actions sit in the top-right corner, stacked vertically so the two targets
        // never overlap each other on a narrow cell. They are drawn over the image rather
        // than in a strip below it, so the grid keeps its height.
        //
        // The column is sized to wrap, never to a fixed box. A hard `size(QUICK_ACTION_SIZE
        // * 2)` looked right but was one gap short of holding two buttons: the overflow went
        // *upward* out of the tile, and on the first row that landed in the status bar, where
        // it appeared as a fragment of a button floating above the grid.
        if (isFavorite != null || downloadState != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (isFavorite != null && onToggleFavorite != null) {
                    QuickAction(
                        onClick = onToggleFavorite,
                        onLongClick = onFavoriteLongPress,
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("card_favorite_${post.id}"),
                    ) {
                        Icon(
                            imageVector = if (isFavorite) {
                                Icons.Filled.Favorite
                            } else {
                                Icons.Filled.FavoriteBorder
                            },
                            contentDescription = if (isFavorite) "取消收藏" else "收藏",
                            tint = if (isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White
                            },
                            modifier = Modifier.size(QUICK_ACTION_ICON),
                        )
                    }
                }

                if (downloadState != null && onDownload != null) {
                    QuickAction(
                        onClick = onDownload,
                        onLongClick = onDownloadLongPress,
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("card_download_${post.id}"),
                    ) {
                        when (downloadState) {
                            QuickDownloadState.IDLE -> Icon(
                                // A custom vector: material-icons-core only offers a bare
                                // chevron, which reads as "expand" next to the heart.
                                painter = painterResource(R.drawable.ic_download),
                                contentDescription = "下载",
                                tint = Color.White,
                                modifier = Modifier.size(QUICK_ACTION_ICON),
                            )

                            // A spinner in the same slot rather than a different glyph, so
                            // the button does not jump or change size while working.
                            QuickDownloadState.RUNNING -> CircularProgressIndicator(
                                modifier = Modifier.size(QUICK_ACTION_ICON),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )

                            QuickDownloadState.DONE -> Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "已下载",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(QUICK_ACTION_ICON),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** What the download shortcut shows for a post. */
enum class QuickDownloadState {
    IDLE,
    RUNNING,
    DONE,
}

/**
 * One round shortcut button.
 *
 * Deliberately 32dp: large enough to hit reliably on a ~500px-wide cell, small enough that
 * two of them plus padding do not cover a meaningful part of the artwork. The scrim behind
 * the glyph is what keeps it visible over both light and dark images.
 *
 * Tap and hold mirror the detail toolbar exactly — tap performs the action into the current
 * default, hold chooses the destination. Without this the grid's shortcuts would be the
 * only place in the app where the gesture did nothing.
 */
@Composable
private fun QuickAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(QUICK_ACTION_SIZE)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = Color.Black.copy(alpha = 0.55f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private val QUICK_ACTION_SIZE = 32.dp
private val QUICK_ACTION_ICON = 18.dp

