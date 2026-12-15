package app.yandemobile.client.ui.components

import androidx.compose.runtime.compositionLocalOf

/**
 * Whether grid tiles and detail pages show a cheap rendition first and swap in the chosen
 * one once it has been fetched.
 *
 * Provided once by the navigation shell and read by every
 * [app.yandemobile.client.feature.gallery.components.PostCard] and
 * [app.yandemobile.client.feature.detail.components.ZoomableImage], rather than threaded
 * through four grid screens as a parameter. Same arrangement as
 * [app.yandemobile.client.ui.navigation.LocalChromeChannel] and
 * [app.yandemobile.client.ui.navigation.LocalPagerJumpBus]: one wiring point at the shell,
 * no plumbing in between.
 *
 * **Defaults to false, on purpose.** The enabled path issues an extra request per image
 * (cheap one first, chosen one after), which on a metered connection is a real cost. Off
 * means every screen behaves exactly as it did before this existed - the composables read
 * this to decide whether to do anything new at all.
 *
 * Reads the settings value, which comes from
 * [app.yandemobile.client.core.data.SettingsRepository.progressiveDetailLoad].
 */
val LocalProgressiveImages = compositionLocalOf { false }
