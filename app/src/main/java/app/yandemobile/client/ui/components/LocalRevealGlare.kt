package app.yandemobile.client.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import app.yandemobile.client.core.model.RevealGlare

/**
 * How the "a picture just arrived" glare looks, provided once by the navigation shell.
 *
 * Same shape as [LocalProgressiveImages]: one wiring point at the shell, so the tiles and
 * the detail page read it without every screen between them passing it along.
 *
 * Defaults to [RevealGlare] - the built-in look - so a screen that never provides it still
 * animates, just with the stock colours. That is unlike [LocalProgressiveImages], whose
 * default is "off": the glare costs nothing, so there is no reason to disable it by default.
 */
val LocalRevealGlare = staticCompositionLocalOf { RevealGlare() }
