package app.yandemobile.client.ui.theme

import androidx.compose.ui.graphics.Color
import app.yandemobile.client.core.model.RevealGlareColor

/**
 * The actual colour each [RevealGlareColor] paints with.
 *
 * Lives in the theme package rather than alongside the enum because the enum is persisted
 * state and this is presentation: a build could retune every one of these without migrating
 * anything the user has stored.
 *
 * Every value is a pale, desaturated tint rather than a saturated colour. The glare's white
 * core is what carries the effect; these only tint its flanks, and a saturated flank read as
 * a coloured stripe drawn on the photo - which is exactly what the first version of this got
 * wrong when it used the brand pink.
 */
fun RevealGlareColor.tint(): Color = when (this) {
    RevealGlareColor.COOL_WHITE -> Color(0xFFE8F4FF)
    RevealGlareColor.CHAMPAGNE -> Color(0xFFFFE4B8)
    RevealGlareColor.ICE_BLUE -> Color(0xFFA5D8FF)
    RevealGlareColor.MINT -> Color(0xFFB8F2E6)
    RevealGlareColor.SAKURA -> Color(0xFFFFC9D8)
    RevealGlareColor.LAVENDER -> Color(0xFFD8C8FF)
    RevealGlareColor.PURE_WHITE -> Color(0xFFFFFFFF)
}

/** Label for the settings sheet. */
fun RevealGlareColor.label(): String = when (this) {
    RevealGlareColor.COOL_WHITE -> "冷白"
    RevealGlareColor.CHAMPAGNE -> "香槟金"
    RevealGlareColor.ICE_BLUE -> "冰蓝"
    RevealGlareColor.MINT -> "薄荷"
    RevealGlareColor.SAKURA -> "樱粉"
    RevealGlareColor.LAVENDER -> "淡紫"
    RevealGlareColor.PURE_WHITE -> "纯白"
}
