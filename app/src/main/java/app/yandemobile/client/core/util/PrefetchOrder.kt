package app.yandemobile.client.core.util

/**
 * Which picture the prefetch queue serves first, as a small set of bands.
 *
 * ## Why bands and not a plain index
 *
 * [PrefetchQueue] serves the lowest `order` first. An index alone says "top of this list
 * before bottom of this list", which is right within one screen - but it says nothing about
 * *which list*. Measured: opening the detail page after flicking through the grid left that
 * one picture queued behind the tiles of the screen the user had just left, so the thing
 * they were looking at was the last to arrive.
 *
 * So the order carries both facts in one number, and the bands are far enough apart that no
 * index can cross one:
 *
 * ```
 * 000 .. 099   the detail page - the one picture the user is looking at
 * 100 .. 999   tiles in the current screenful, by position
 * 1000 ..      tiles in the look-ahead margin, by position
 * ```
 *
 * A smaller number is served first; a caller adds its own index inside the band.
 */
object PrefetchOrder {

    /** The detail page: one picture, and the only thing on screen. */
    const val DETAIL = 0

    /** Tiles of the screen the user is looking at. Add the tile's index. */
    const val CURRENT_SCREEN = 100

    /** Tiles in the look-ahead margin of that screen. Add the tile's index. */
    const val MARGIN = 1000

    /** A list with no meaningful position - served after everything above. */
    const val LIST = MARGIN
}
