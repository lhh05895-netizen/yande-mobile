package app.yandemobile.client.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import app.yandemobile.client.core.model.LoadProgress

/**
 * How the "bytes are still arriving" bar looks, provided once by the navigation shell.
 *
 * Same arrangement as [LocalProgressiveImages] and [LocalRevealGlare]: one wiring point at
 * the shell, so a tile or the detail page reads it without every screen between them
 * passing it along.
 *
 * Defaults to [LoadProgress] - enabled, stock thickness, colour following the glare.
 */
val LocalLoadProgress = staticCompositionLocalOf { LoadProgress() }
