package app.yandemobile.client.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/**
 * Everything [PagerBar] needs to render.
 *
 * The bar holds no state of its own and never fetches anything: it draws whatever this
 * snapshot says and reports taps. That is what lets the same component sit on top of three
 * screens with completely different data sources - a paged network feed, a Room-backed
 * favourites list and a Room-backed download list - without knowing about any of them.
 *
 * @property currentPage 1-based page the user is currently looking at. On every screen this
 *   is derived from scroll position, so it follows free scrolling instead of only changing
 *   when a button is pressed.
 * @property totalPages how many pages exist, or **null when unknown**. Null is a real state,
 *   not a placeholder for zero: the network feed only learns its total from an optional
 *   response header, and inventing a number would offer jumps onto empty pages.
 * @property hasPrevious whether a previous page exists *and* can be reached.
 * @property hasNext as above, for the forward direction. False only when the user is
 *   genuinely on the last page - a final page holding a single entry is still reachable, so
 *   it must not report false while the user is before it.
 * @property isLoading true while a page transition is in progress; all four buttons are
 *   disabled so a burst of taps cannot queue conflicting requests.
 * @property lastLoadedPage the furthest page currently in memory.
 *
 *   The "last" button means "the end of what I have loaded", not "the end of the archive".
 *   The archive has no discoverable end (see [totalPages]), but the loaded range always does,
 *   and it is the range that is useful: after scrolling from page 1 down to page 4 and back
 *   up to page 2, this is what takes the user back to page 4 in one tap.
 */
data class PagerUiState(
    val currentPage: Int = 1,
    val totalPages: Int? = null,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val isLoading: Boolean = false,
    val lastLoadedPage: Int = 1,
) {
    val canGoPrevious: Boolean get() = hasPrevious && !isLoading
    val canGoNext: Boolean get() = hasNext && !isLoading

    /**
     * True when there is somewhere further forward *in memory* to go.
     *
     * Unlike [canGoNext], this does not need a known total: the loaded range is always
     * known, so the button is live whenever the user has scrolled back from the furthest
     * page they had reached.
     */
    val canGoLast: Boolean get() = !isLoading && currentPage < lastLoadedPage

    /**
     * Typing a page number only needs *a* page number, not a known total.
     *
     * Requiring a total used to make the picker unreachable on the main feed, where the
     * server never reports one - the one screen that needs it most. Jumping to page 500 is
     * perfectly well defined without knowing whether there are 500 or 5000 pages: the
     * request either returns rows or comes back empty, and the latter is handled as "no
     * such page".
     */
    val canJump: Boolean get() = !isLoading

    /**
     * Centred label: "3 / 125" when the total is known, otherwise just "第 3 页".
     *
     * The denominator only appears when it is real; the app never guesses one.
     */
    val label: String
        get() = totalPages?.let { "$currentPage / $it" } ?: "第 $currentPage 页"
}

/**
 * Floating page control that sits above the bottom navigation bar.
 *
 * ## The problem this bar has to solve
 *
 * It floats over photographs. Any single fixed colour therefore fails somewhere: a light
 * translucent surface over a bright sky makes dark text vanish, and a dark translucent
 * surface over a black photo makes light text vanish. Legibility cannot come from picking a
 * better constant - it has to come from a surface that adapts.
 *
 * ## How the surface adapts
 *
 * The bar keeps its glass quality but stops relying on a *fixed* opacity:
 *
 * * **Denser where it matters.** The fill is stronger than a pure "frosted" panel
 *   ([GLASS_OPACITY]) because the thing behind it is unpredictable photography, not a neat
 *   wallpaper. It still lets colour and shape through - which is what makes it read as
 *   glass - but the noise is flattened enough for a small glyph to stay crisp.
 * * **A vertically graded fill.** Slightly darker at the bottom edge, lighter at the top,
 *   which gives the pill a sense of thickness. The gradient is subtle: it must not be read
 *   as two colours.
 * * **A theme-aware tint, not a fixed one.** Light themes get a near-white glass with a
 *   dark ink; dark themes get a near-black glass with a light ink. Both are *derived* from
 *   the scheme, so a custom or AMOLED palette is honoured instead of overridden.
 * * **An edge that is visible in both directions.** A hairline of the opposite tone plus a
 *   soft shadow detaches the bar from whatever is behind it, so its boundary never
 *   disappears into a similarly coloured photo.
 *
 * The foreground is then chosen against the *composited* fill - what the eye actually sees
 * after the glass is laid over the content - rather than against the raw theme colour. That
 * is the difference between "the theme says this text is dark" and "this text is readable
 * here".
 *
 * ## Layout and behaviour are untouched
 *
 * Same height, same pill radius, same four buttons, same centre target, same callbacks. Only
 * what is drawn changed.
 */
@Composable
fun PagerBar(
    state: PagerUiState,
    onFirst: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onLast: () -> Unit,
    onJump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showJumpDialog by remember { mutableStateOf(false) }

    if (showJumpDialog) {
        PagerJumpDialog(
            currentPage = state.currentPage,
            totalPages = state.totalPages,
            onDismiss = { showJumpDialog = false },
            onConfirm = { page ->
                showJumpDialog = false
                onJump(page)
            },
        )
    }

    val scheme = MaterialTheme.colorScheme

    // Whether the active palette is a light one. Read from the surface colour rather than
    // from `isSystemInDarkTheme()`, because the app lets the user force light over a dark
    // system (and AMOLED over both) - the theme that is *rendering* is the one that decides.
    val lightTheme = scheme.surface.luminance() > 0.5f

    // The glass. In a light theme the fill is near-white; in a dark one it is near-black,
    // keeping a hint of the theme's own surface so a tinted scheme still reads as itself.
    //
    // Opacity is higher than a decorative frosted panel would use, and deliberately so: the
    // backdrop here is arbitrary photography, not a controlled gradient, and text has to
    // stay crisp over a bright sky as well as a dark night scene.
    val glassBase = if (lightTheme) {
        Color.White.copy(alpha = GLASS_OPACITY)
    } else {
        scheme.surface.copy(alpha = GLASS_OPACITY_DARK)
    }

    // Composited against the theme background: the colour the bar presents when nothing
    // interesting is behind it. Used only to *choose* a foreground, never drawn.
    val effectiveFill = glassBase.compositeOver(scheme.background)
    val fillIsLight = effectiveFill.luminance() > 0.5f
    // Foreground is derived from the composited fill rather than from `onSurface`, so the
    // contrast holds even if a palette pairs colours unusually.
    val ink = if (fillIsLight) {
        Color(0xFF141414)
    } else {
        Color(0xFFF2F2F2)
    }
    // Disabled glyphs keep the same hue and lose contrast, which is the readable way to say
    // "unavailable" - a dimmed grey over glass looked like a rendering glitch.
    val inkDisabled = ink.copy(alpha = DISABLED_ALPHA)

    // A hairline in the opposite tone: dark on light glass, light on dark glass. One pixel
    // of contrast is what stops the pill's outline from dissolving into a photo of a similar
    // colour, and it costs nothing in size.
    val edge = if (fillIsLight) {
        Color.Black.copy(alpha = 0.10f)
    } else {
        Color.White.copy(alpha = 0.14f)
    }

    // Shadow: always neutral black. On a light theme that is the conventional drop shadow;
    // on a dark one it reads as an ambient occlusion under the pill, which is what keeps it
    // separated from near-black photography. Tinting it with the scheme would make it
    // disappear exactly where the bar needs it most.
    val shadowTint = Color.Black

    // The gradient: a touch more solid at the bottom edge gives the pill a glass thickness
    // without turning it into two visible bands.
    val glassBrush = Brush.verticalGradient(
        colors = listOf(
            glassBase.copy(alpha = glassBase.alpha * TOP_FILL_RATIO),
            glassBase,
        ),
    )

    Box(
        modifier = modifier
            .height(Sizes.pagerBar)
            .shadow(
                elevation = SHADOW_ELEVATION,
                shape = Radius.pillShape,
                ambientColor = shadowTint,
                spotColor = shadowTint,
            )
            .clip(Radius.pillShape)
            // Painted ourselves rather than through a Surface: Surface composites a tonal
            // elevation overlay over the colour it is given, and that overlay is opaque -
            // which turns a translucent fill into a solid one and defeats the whole point.
            .background(glassBrush)
            .border(width = 1.dp, color = edge, shape = Radius.pillShape)
            .testTag(TAG_PAGER_BAR),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            PagerButton(
                icon = PagerIcons.ChevronsLeft,
                description = "第一页",
                enabled = state.canGoPrevious,
                onClick = onFirst,
                tint = ink,
                disabledTint = inkDisabled,
                testTag = TAG_PAGER_FIRST,
            )

            PagerButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                description = "上一页",
                enabled = state.canGoPrevious,
                onClick = onPrevious,
                tint = ink,
                disabledTint = inkDisabled,
                testTag = TAG_PAGER_PREV,
            )

            // The centre: the current position is the thing being read, so it carries the
            // weight. Tapping it opens the numeric picker.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(Sizes.pagerBar)
                    .clip(Radius.pillShape)
                    .then(
                        if (state.canJump) {
                            Modifier.clickable { showJumpDialog = true }
                        } else {
                            Modifier
                        }
                    )
                    .semantics {
                        contentDescription = if (state.canJump) {
                            "${state.label}，点击跳转页码"
                        } else {
                            state.label
                        }
                    }
                    .testTag(TAG_PAGER_LABEL),
                contentAlignment = Alignment.Center,
            ) {
                if (state.isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        // Explicitly tinted: the Material default is the scheme primary,
                        // which can land on the glass with almost no contrast.
                        color = ink,
                    )
                } else {
                    Text(
                        text = state.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = ink,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(min = 72.dp),
                    )
                }
            }

            PagerButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                description = "下一页",
                enabled = state.canGoNext,
                onClick = onNext,
                tint = ink,
                disabledTint = inkDisabled,
                testTag = TAG_PAGER_NEXT,
            )

            PagerButton(
                icon = PagerIcons.ChevronsRight,
                description = "最后一页",
                enabled = state.canGoLast,
                onClick = onLast,
                tint = ink,
                disabledTint = inkDisabled,
                testTag = TAG_PAGER_LAST,
            )
        }
    }
}

/**
 * One arrow.
 *
 * [IconButton] centres a 48dp minimum touch target, which is the accessibility floor; the
 * visible glyph is smaller, so the buttons do not crowd the 44dp bar while the tappable
 * area still meets the guideline.
 *
 * Both tints are passed in rather than read from the theme here: they are computed once, by
 * the bar, against the glass it actually drew. Reading `onSurface` per button is what made
 * disabled glyphs look identical to enabled ones in some palettes.
 */
@Composable
private fun PagerButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tint: Color,
    disabledTint: Color,
    testTag: String,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .defaultMinSize(minWidth = Sizes.touchTarget, minHeight = Sizes.touchTarget)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) tint else disabledTint,
            // Larger than the app's standard 24dp glyph. These arrows are read at a glance
            // while the eye is still on the image above, and the bar's own glass gives them
            // less contrast than a solid toolbar would - the extra few dp is what makes the
            // direction obvious without having to look directly at the button.
            modifier = Modifier.size(PAGER_ICON_SIZE),
        )
    }
}

/**
 * Fill opacity of the glass in a light theme.
 *
 * High enough that a bright photo behind the bar cannot wash the ink out, low enough that
 * shapes and colour clearly show through - which is what separates glass from a solid pill.
 * This is the number to lower for a frostier look and raise for a more legible one.
 */
private const val GLASS_OPACITY = 0.86f

/**
 * Fill opacity of the glass in a dark theme.
 *
 * Slightly lower than the light value: a dark fill already flattens a photo's brightness, so
 * it can afford to let more of the image through before light ink stops being readable.
 */
private const val GLASS_OPACITY_DARK = 0.82f

/**
 * How solid the very top of the gradient is, relative to the rest of the fill.
 *
 * A small difference only - the intent is the impression of a curved glass edge, not a
 * two-tone bar.
 */
private const val TOP_FILL_RATIO = 0.90f

/** Opacity of a glyph whose action is unavailable. Clearly dimmer, still legible. */
private const val DISABLED_ALPHA = 0.32f

/**
 * Size of the pager's arrow glyphs.
 *
 * Above the app's standard 24dp on purpose. These are read peripherally - the eye is on the
 * image, not on the bar - and the translucent glass gives them less contrast than a solid
 * toolbar would. 28dp keeps them inside the 44dp bar while making the direction legible at
 * a glance.
 */
private val PAGER_ICON_SIZE = 28.dp

/**
 * Shadow depth.
 *
 * Softer than the previous 6dp: the bar already carries a hairline edge, and stacking a
 * strong shadow on top of it made the pill look heavy over dark photography.
 */
private val SHADOW_ELEVATION = 4.dp

const val TAG_PAGER_BAR = "pager_bar"
const val TAG_PAGER_FIRST = "pager_first"
const val TAG_PAGER_PREV = "pager_prev"
const val TAG_PAGER_LABEL = "pager_label"
const val TAG_PAGER_NEXT = "pager_next"
const val TAG_PAGER_LAST = "pager_last"
