package app.yandemobile.client.ui.navigation

import kotlinx.serialization.Serializable

/** Type-safe navigation destinations. */

// --- Bottom-bar roots -------------------------------------------------------

@Serializable
object DiscoverDestination

@Serializable
object FavoritesDestination

@Serializable
object DownloadsDestination

@Serializable
object SettingsDestination

/** Full-screen tag search. */
@Serializable
object SearchDestination

/** Recently viewed posts. */
@Serializable
object HistoryDestination

// --- Pushed screens ---------------------------------------------------------

/**
 * A gallery filtered by tags and/or sheet filters.
 *
 * Pushed on top of whatever opened it rather than replacing the stack, so pressing back
 * returns to the previous screen with its state intact.
 *
 * @property tags space-separated tag expression.
 * @property filterKey serialized filters; kept as a string so the route survives process
 *   death without a Parcelable.
 */
@Serializable
data class TagGalleryDestination(
    val tags: String,
    val filterKey: String = "",
)

/**
 * @property startIndex index of the tapped post inside its gallery's loaded list.
 * @property galleryKey which gallery the pager swipes through; see
 *   [app.yandemobile.client.core.data.GallerySession].
 */
@Serializable
data class PostDetailDestination(
    val startIndex: Int,
    val galleryKey: String,
)
