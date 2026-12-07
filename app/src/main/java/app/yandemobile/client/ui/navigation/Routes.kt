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

/**
 * A saved artist's own screen: cover, notes, and their works from the site.
 *
 * Carries both the row id and the tag name. The id is what the local record is keyed by; the
 * name is what the works request needs, and it is known before the row loads - so the grid
 * can render without waiting for the database, and a record deleted while the screen is open
 * still leaves a usable query behind.
 *
 * @property artistName the yande.re artist tag, used verbatim as the works query.
 */
@Serializable
data class ArtistDetailDestination(
    val artistId: Long,
    val artistName: String,
)
