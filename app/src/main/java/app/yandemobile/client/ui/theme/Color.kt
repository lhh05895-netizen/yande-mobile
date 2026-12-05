package app.yandemobile.client.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Brand palette.
 *
 * A single saturated accent carries every interactive affordance (selected tabs, radio
 * dots, "done"/"reset" actions, active icon strokes) while everything else stays neutral.
 * That is deliberate: the content is photography, so the chrome must not compete with it.
 * Introducing a second accent colour would make dense grids feel noisy.
 */
val Brand = Color(0xFFFF5C7C)

/** Softer variant for secondary emphasis, e.g. the current value of a filter row. */
val BrandMuted = Color(0xFFFF8095)

/** Very light tint used for selected chips and pressed states. */
val BrandSurface = Color(0xFFFFEEF1)

/** Primary text: titles, filter labels, pagination numbers. */
val Ink = Color(0xFF212121)

/** Secondary text: hints, unselected values, metadata. */
val InkMuted = Color(0xFF9E9E9E)

/** Tertiary: disabled glyphs and the divider between filter sections. */
val InkFaint = Color(0xFFE0E0E0)

val Surface = Color(0xFFFFFFFF)

/** Scrim behind modal sheets; keeps the underlying grid readable but clearly inactive. */
val Scrim = Color(0x99000000)

/** Dark theme counterparts. Kept minimal because the app is light-first. */
val BrandDark = Color(0xFFFF7A93)
val BrandSurfaceDark = Color(0xFF3A2228)
val InkDark = Color(0xFFECECEC)
val InkMutedDark = Color(0xFF9A9A9A)
val InkFaintDark = Color(0xFF3A3A3A)
val SurfaceDark = Color(0xFF141414)
val SurfaceDarkElevated = Color(0xFF1E1E1E)

/** Pure black variant for AMOLED panels. */
val SurfaceAmoled = Color(0xFF000000)
val SurfaceAmoledElevated = Color(0xFF0A0A0A)
