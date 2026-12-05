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
    val bottomBar = 56.dp
    val topBar = 56.dp
    val shimmerLineHeight = 12.dp
}
