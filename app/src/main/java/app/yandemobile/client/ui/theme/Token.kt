package app.yandemobile.client.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Spacing scale.
 *
 * A 4dp base with a short ladder. Screens should compose from these rather than inventing
 * values, otherwise padding drifts between otherwise identical rows.
 */
object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/**
 * Corner radii.
 *
 * The sheets use a large top radius so they read as a lifted surface over the dimmed grid;
 * cards stay at 12dp so a dense grid does not dissolve into a field of pills.
 */
object Radius {
    val card = 12.dp
    val chip = 8.dp
    val button = 12.dp
    val sheet = 24.dp
    val pill = 100.dp

    val cardShape = RoundedCornerShape(card)
    val chipShape = RoundedCornerShape(chip)
    val buttonShape = RoundedCornerShape(button)
    val sheetShape = RoundedCornerShape(topStart = sheet, topEnd = sheet)
    val pillShape = RoundedCornerShape(pill)
}

/**
 * Fixed component sizes.
 *
 * Kept here because the same numbers recur across the gallery, the sheet and the bottom
 * bar; duplicating them is how an app ends up with four slightly different icon sizes.
 */
object Sizes {
    /** Minimum touch target. Anything smaller violates the accessibility guideline. */
    val touchTarget = 48.dp

    val icon = 24.dp
    val iconSmall = 20.dp
    val topBar = 56.dp
    val shimmerLineHeight = 12.dp

    /**
     * Height of the bottom navigation bar below its window inset.
     *
     * Material's [androidx.compose.material3.NavigationBar] hard-codes 80dp, which is more
     * than four short Chinese labels need: the icon-plus-label stack fits comfortably in 64,
     * and every dp here comes straight out of the grid. The bar is therefore hand-rolled in
     * [app.yandemobile.client.ui.components.AppBottomBar] so this number actually applies
     * rather than being clipped by the built-in height.
     *
     * 64dp still leaves each item a 64x~90dp touch area, well above the 48dp minimum.
     */
    val navigationBarHeight = 64.dp

    /**
     * Height of the floating pager bar.
     *
     * Kept below [touchTarget] on purpose: the bar floats over content that the user came
     * to see, so it has to stay compact, but each button inside it still reserves a full
     * 48dp touch target and merely overlaps its neighbours' padding. This is the same
     * trade-off Material makes for a dense toolbar.
     */
    val pagerBar = 44.dp

    /**
     * Extra scroll padding a list adds when the floating pager hangs over it.
     *
     * This is *content padding*, not window padding: the list keeps drawing behind and
     * below the bar (which is what makes the bar look translucent), and this only ensures
     * the last row can be scrolled clear of it. Reserving it as window padding instead is
     * what previously ended the grid at the bar's top edge, leaving the translucent bar
     * hanging over empty background.
     */
    val pagerScrollInset = 44.dp + 16.dp
}
