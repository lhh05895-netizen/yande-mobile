package app.yandemobile.client.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.roundToInt

/**
 * The strip above a screen's grid: its top bar, plus whatever navigation chrome belongs to
 * that screen (folder chips, period tabs, and so on).
 *
 * ## Why this is not a Scaffold `topBar`
 *
 * A Scaffold top bar is laid out above the content and reserves its height for ever. This
 * one has to leave the layout entirely when the user scrolls down - that is about 56dp of
 * images per row at two columns, and the argument that made the bottom bar slide away
 * applies at the top just as well.
 *
 * So the header is drawn *over* the content and moved up by its own height when hidden
 * (the caller applies that translation; this composable only measures itself and collapses
 * its status-bar inset). The content is never resized: every screen keeps its grid at full
 * height and simply moves it up by the header's own height (see [headerCoveredPixels]), so
 * there is no re-measure of the lazy layout when the header leaves.
 *
 * ## Immersive status bar
 *
 * While [hidden], the header's own status-bar inset collapses to zero, so the caller's
 * translation can carry it completely off screen and the grid reaches the strip just below
 * the system icons. That strip is the system's, and [StatusBarGuard] keeps it, because
 * artwork scrolled under the clock would simply be covered by it.
 *
 * @param heightPx reports the measured header height so the list's scroll focus can follow
 *   it. Called on every measure, because the value changes when the search field expands,
 *   when active-filter chips appear, or after a configuration change.
 * @param hidden whether the header is currently off screen.
 */
@Composable
fun CollapsingTopHeader(
    hidden: Boolean,
    heightPx: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    // A solid backdrop, in the theme's surface colour rather than whatever the window happens
    // to be. The header floats over the grid, so without it the tiles showed through the bar
    // itself and, on a light theme, that read as a white band across the top of the screen.
    //
    // `Surface` rather than a bare background: it keeps the bar opaque while it slides, which
    // is what makes the reveal look like a bar moving rather than tiles fading in behind text.
    //
    // ## Why there is no status-bar inset here
    //
    // The header deliberately does *not* reserve the status bar itself. The caller places it
    // below the system icons with a single `headerShownOffset` translation, and adding an
    // inset here as well counted that distance twice: the bar ended up sitting one status
    // bar *below* where it belonged, floating in the middle of the screen with the grid
    // visible above it. One owner for the inset, and it is the caller.
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { heightPx(it.height) },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * One bar's worth of the top chrome, with the system's status-bar inset removed.
 *
 * ## The inset that has to be undone here
 *
 * `TopAppBar` applies `TopAppBarDefaults.windowInsets` on its own, and that inset is the
 * status bar. Inside this component that is wrong three times over:
 *
 * 1. The caller has already placed the whole header below the status bar with
 *    `headerShownOffset`, so the bar would sit one status bar lower than the clock.
 * 2. The gap the inset reserves is *inside* the bar's opaque surface, so it shows as empty
 *    space with the grid visible above it - a bar that looks like it floats in mid-screen.
 * 3. `heightPx` then includes that phantom gap, and every offset derived from the height
 *    (the hide translation, the grid's top margin) inherits the error.
 *
 * Clearing the window insets makes the bar exactly as tall as its content. The header's
 * surface then starts at y = status-bar height and ends where the bar does - nothing wasted
 * above it, nothing overlapping it.
 */
/**
 * The `windowInsets` every `TopAppBar` inside a [CollapsingTopHeader] must use.
 *
 * ## The inset that has to be undone
 *
 * `TopAppBar` defaults to `TopAppBarDefaults.windowInsets`, and that inset *is* the status
 * bar. Inside this header that is wrong three times over:
 *
 * 1. The caller has already placed the whole header below the status bar with
 *    `headerShownOffset`, so the bar would land one status bar lower than the clock.
 * 2. The height that inset reserves is *inside* the bar's opaque surface, so it shows as
 *    empty space with the grid still visible above it - a bar that appears to float in the
 *    middle of the screen rather than sit at the top.
 * 3. `heightPx` then includes that phantom gap, and every offset derived from it (the hide
 *    translation, the grid's top margin) inherits the error.
 *
 * Passing this instead makes the bar exactly as tall as what it draws, so the header's
 * surface starts at `y = status bar` and ends where the bar ends.
 */
val HeaderBarWindowInsets: WindowInsets = WindowInsets(0, 0, 0, 0)

/**
 * The `colors` every `TopAppBar` inside a [CollapsingTopHeader] must use.
 *
 * ## Why the default is wrong here
 *
 * `TopAppBarDefaults.topAppBarColors()` paints the bar with `colorScheme.surface`, while
 * [CollapsingTopHeader] paints the surface *around* it with `colorScheme.background`. In
 * the light theme both are pure white, so the seam is invisible and the mistake survived.
 * In the dark theme they are `#1E1E1E` and `#141414` - a ten-step luminance gap that reads
 * as a lighter band across the top of every screen, separating the title from the chip
 * strip directly beneath it, which belongs to the same header.
 *
 * `surface` deliberately stays lighter than `background` for real elevated elements (the
 * bottom bar, sheets), so the fix cannot be to collapse the two tokens. Instead the bar is
 * told to use the same colour as the header that hosts it, which is what makes the header
 * read as one continuous strip in both themes.
 */
@Composable
fun headerBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.background,
    scrolledContainerColor = MaterialTheme.colorScheme.background,
)

/**
 * A soft, edgeless scrim over the status bar.
 *
 * ## Why this and not an opaque strip
 *
 * The status bar has to be readable - the clock and the icons are drawn in the theme's
 * foreground colour, which knows nothing about the photo underneath. The obvious fix is to
 * paint a solid strip there, and it is the wrong one: a filled band is exactly the chrome
 * this change exists to remove, and against artwork it reads as the image abruptly *ending*
 * at a hard horizontal line.
 *
 * A gradient solves the same problem without the hard edge. It darkens (on a light theme) or
 * lightens (on a dark one) only the first few pixels, fades to nothing well before the strip
 * ends, and never reaches full opacity - so every pixel of the image is still visible and
 * there is no line anywhere. It trades a small amount of contrast for the absence of a
 * visible seam, which is the right trade for a bar this thin.
 */
@Composable
fun StatusBarScrim(
    modifier: Modifier = Modifier,
) {
    // Follows the theme rather than always darkening: on a light theme the icons are dark and
    // need a lighter-to-darker counterweight, on a dark theme they are light and need the
    // opposite. Getting this backwards makes the clock vanish in exactly the cases the scrim
    // was added for.
    val background = MaterialTheme.colorScheme.background

    // Resolved once per theme colour, not once per draw. `luminance()` is a few arithmetic
    // ops and the brush allocates a list, which is tolerable in composition but was being
    // re-evaluated on every recomposition of every screen that carries a header - and the
    // gradient itself was rebuilt inside `drawWithContent`, i.e. on every frame the scrim
    // was invalidated. Both are pure functions of the theme, so they are keyed on it.
    val brush = remember(background) {
        val light = background.luminance() > 0.5f
        val tint = if (light) Color.Black else Color.White
        val peak = if (light) 0.38f else 0.28f
        Brush.verticalGradient(
            // Three stops, the last fully transparent: the fade is spread over the
            // strip so no single row is ever much darker than the one above it.
            colors = listOf(
                tint.copy(alpha = peak),
                tint.copy(alpha = peak * 0.4f),
                Color.Transparent,
            ),
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars)
            .drawWithContent {
                drawContent()
                drawRect(brush = brush)
            },
    )
}

/**
 * Where the header must be moved to while it is hidden.
 *
 * Expressed as a `-y` translation of the header's own height: it keeps its slot in the box
 * but is drawn - and, crucially, hit-tested - above the screen's top edge. Sliding it rather
 * than removing it keeps its buttons (back, search, new folder) off screen without leaving
 * live touch targets behind, and makes the reveal animate instead of snap.
 */
fun headerHideOffset(headerHeightPx: Int): Int = -headerHeightPx

/**
 * How long the top chrome takes to move.
 *
 * Shared by the header's own slide and by the content shift underneath it, so the two travel
 * together. If they used different durations the gap between them would open and close for
 * the length of the animation, and at two columns that reads as the grid tearing away from the
 * bar rather than following it.
 *
 * Matches `CHROME_ANIMATION_MILLIS` in the shell, so the *bottom* bar is in step too.
 */
const val CHROME_MOVE_MILLIS = 220

/**
 * Vertical translation the header needs in order to sit where it belongs.
 *
 * Two terms, and both are load-bearing:
 *
 * * While shown, `+statusBarInsetPx` drops it below the clock. The header is positioned at
 *   the very top of the screen so that hiding it is a single clean slide; without this term
 *   its title and buttons would be drawn under the system icons.
 * * While hidden, `-headerHeightPx` carries it off the top edge entirely, so nothing of it
 *   is left over the tiles.
 *
 * The two never apply at once - the status-bar term collapses to zero exactly when the hide
 * term takes over - which is what makes the movement read as one continuous slide rather
 * than a jump.
 */
fun headerOffset(hidden: Boolean, headerHeightPx: Int, statusBarInsetPx: Int): Int =
    if (hidden) headerHideOffset(headerHeightPx) else statusBarInsetPx

/**
 * The single animated progress value every collapsing header is driven by.
 *
 * ## Why this exists
 *
 * [headerOffset] answers "where does the bar belong at the end of the movement". Feeding it
 * straight into `Modifier.offset { }` - which is what every screen did - makes the bar snap:
 * that lambda runs on the layout phase and applies whatever it is handed immediately. The
 * grid beneath it was animated separately over [CHROME_MOVE_MILLIS], so for the length of
 * that animation one surface had already arrived and the other had not.
 *
 * The visible result was artwork appearing *above* where the bar had been: on a downward
 * scroll the bar vanished on the first frame while the grid took another 220ms to rise, and
 * that gap is where tiles showed through where chrome was supposed to be. Scrolling back up
 * had the mirror problem - the bar snapped in over a grid that was still sliding down.
 *
 * ## The fix: one value, two surfaces
 *
 * This returns the progress of the movement (0 = fully shown, 1 = fully hidden) as an
 * *animated* value. Both the bar's translation and the grid's drop are then computed from
 * it, so at every frame of the transition they have each travelled the same fraction of
 * their journey. There is no longer any moment when one has moved and the other has not.
 *
 * Screens must use [headerTranslation] for the bar and scale the grid's drop by this same
 * fraction; see [headerShownFraction].
 */
@Composable
fun rememberHeaderHideFraction(hidden: Boolean): State<Float> =
    animateFloatAsState(
        targetValue = if (hidden) 1f else 0f,
        animationSpec = tween(durationMillis = CHROME_MOVE_MILLIS),
        label = "headerHideFraction",
    )

/**
 * How much of the header is still on screen, as a 0..1 fraction.
 *
 * The grid's drop is `fullShift * headerShownFraction(...)`, which makes it collapse to zero
 * exactly as the bar finishes leaving. Pass the value from [rememberHeaderHideFraction].
 */
fun headerShownFraction(hideFraction: Float): Float = 1f - hideFraction

/**
 * Where the header sits part-way through its slide.
 *
 * Interpolates between the two states [headerOffset] already defines, rather than inventing
 * a third formula: the end points stay owned by [headerOffset] so this component and every
 * screen using it cannot drift apart, and only the journey between them is new.
 *
 * @param hideFraction progress from [rememberHeaderHideFraction].
 */
fun headerTranslation(
    hideFraction: Float,
    headerHeightPx: Int,
    statusBarInsetPx: Int,
): Int {
    val shown = headerOffset(false, headerHeightPx, statusBarInsetPx)
    val hidden = headerOffset(true, headerHeightPx, statusBarInsetPx)
    // Rounded rather than truncated: a truncating cast makes the bar lag half a pixel behind
    // the content on the way in and leads it on the way out, which is exactly the seam this
    // whole component exists to remove.
    return (shown + (hidden - shown) * hideFraction).roundToInt()
}

/**
 * Top padding the scrolling content needs so its first row clears the system status bar.
 *
 * The screens let their grids run to the true top edge - that is what makes the immersive
 * case work - so the status bar would otherwise lie on top of the first tile. Reserving its
 * height as *scroll* padding means the content starts below the clock when the list is at
 * rest and scrolls under it only when the user deliberately pulls further.
 *
 * Sized from the live system inset, so it is zero on a device with no status bar (a
 * full-screen or landscape configuration) and correct on one with a tall notch.
 */
fun headerCoveredPixels(headerHeightPx: Int): Int = headerHeightPx
