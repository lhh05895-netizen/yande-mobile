package app.yandemobile.client.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Double-chevron glyphs for the pager's jump-to-end buttons.
 *
 * Defined here instead of pulled from `material-icons-extended` for one reason: that
 * artifact is roughly 4 MB of vector definitions added to a release APK that already ships
 * R8-minified, and it would be added to draw exactly two shapes.
 *
 * The paths are the standard Material "double chevron" outline on the same 24x24 viewport
 * every other icon in the app uses, so the four pager buttons read as one family:
 *
 * ```
 * 首页  «      上一页  ‹      下一页  ›      末页  »
 * ```
 *
 * Four distinct silhouettes matter more than usual here - a pager whose first and previous
 * buttons look alike is one mistaken tap away from losing the user's place.
 */
object PagerIcons {

    /** « - two chevrons pointing left. */
    val ChevronsLeft: ImageVector by lazy { doubleChevron(left = true) }

    /** » - two chevrons pointing right. */
    val ChevronsRight: ImageVector by lazy { doubleChevron(left = false) }

    private fun doubleChevron(left: Boolean): ImageVector =
        ImageVector.Builder(
            name = if (left) "PagerChevronsLeft" else "PagerChevronsRight",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // Two strokes at the same angle, offset along x. Drawn as one path so the whole
            // glyph scales and tints as a single shape.
            //
            // The offset is wider than the original -7: the thicker strokes below need more
            // room between them, or the pair reads as a smear instead of two chevrons.
            if (left) {
                chevronPath(xShift = 0f)
                chevronPath(xShift = -7.2f)
            } else {
                chevronPathMirrored(xShift = 0f)
                chevronPathMirrored(xShift = 7.2f)
            }
        }.build()

    private fun ImageVector.Builder.chevronPath(xShift: Float) {
        path(
            fill = SolidColor(Color.Black),
            // Tint is applied by Icon; this is only the source colour of the shape.
        ) {
            // Thicker than the Material outline (about 1.0px stroke at this viewport).
            // These glyphs sit on translucent glass over photography, where a hairline
            // arrow loses its silhouette; widening the stroke restores it without
            // increasing the icon's box or crowding the bar.
            moveTo(15.71f + xShift, 7.41f)
            lineTo(14f + xShift, 5.70f)
            lineTo(7.29f + xShift, 12.44f)
            lineTo(14f + xShift, 19.17f)
            lineTo(15.71f + xShift, 17.46f)
            lineTo(10.72f + xShift, 12.44f)
            close()
        }
    }

    private fun ImageVector.Builder.chevronPathMirrored(xShift: Float) {
        path(fill = SolidColor(Color.Black)) {
            // Mirror of the left chevron about x = 12.
            moveTo(8.29f + xShift, 7.41f)
            lineTo(10f + xShift, 5.70f)
            lineTo(16.71f + xShift, 12.44f)
            lineTo(10f + xShift, 19.17f)
            lineTo(8.29f + xShift, 17.46f)
            lineTo(13.28f + xShift, 12.44f)
            close()
        }
    }
}
