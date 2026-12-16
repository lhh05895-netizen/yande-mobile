package app.yandemobile.client.core.util

import app.yandemobile.client.core.model.ImageQuality

/**
 * Which pictures have already played their "arrived" reveal, so it is never replayed.
 *
 * ## Why this has to outlive the composition
 *
 * The natural place for a once-only flag is `remember` next to the tile - and that was the
 * first version, and it was wrong. A lazy grid **disposes** the tiles that scroll off screen;
 * when they come back they are composed from scratch, every `remember` starts over, and the
 * glare fired again on every re-entry. Scrolling down and back up turned the whole grid into
 * a light show.
 *
 * `rememberSaveable` would not fix it either - that survives a configuration change, not
 * the lazy layout's disposal.
 *
 * So the flag is kept here instead: process-wide, and never cleared. It is deliberately not
 * persisted to disk - a picture arriving is an event of *this* session, and a fresh launch
 * showing the glare again is correct.
 *
 * ## Where a picture arrived
 *
 * The grid tile and the detail page each get their own reveal for the same work. They are
 * two different views of it - a tile being glanced at in a grid, and the same work opened
 * full screen - and the second is a new arrival even when both draw the same rendition. So
 * the key carries [RevealSpot] as well as the post.
 *
 * The quality rides along in the key too. Flipping the detail page's quality (the toolbar
 * toggle) lands a different picture than the one that just played, and that is a new
 * arrival as well; the same quality arriving again is not.
 *
 * Kept off the URL on purpose: the URL changes as a tile sharpens (cheap rendition first,
 * then the chosen one), and a flag keyed on it was rebuilt at exactly that moment.
 */
object RevealMemory {

    /** Where a picture arrived: in the grid, or opened full screen. */
    enum class RevealSpot {
        /** A tile in a grid, ranking, favourites or history list. */
        GRID,

        /** The detail pager. */
        DETAIL,
    }

    /** One post, at one quality, in one place. */
    private data class Key(
        val postId: Long,
        val quality: ImageQuality,
        val spot: RevealSpot,
    )

    private val played = mutableSetOf<Key>()

    /**
     * Marks [postId] as having played at [spot], and answers whether it should play now.
     *
     * One call, so a caller cannot accidentally ask without marking: true the first time,
     * false for ever after.
     */
    @Synchronized
    fun consume(
        postId: Long,
        quality: ImageQuality,
        spot: RevealSpot,
    ): Boolean = played.add(Key(postId, quality, spot))

    /** Drops every record - for tests and for a deliberate reset. */
    @Synchronized
    fun clear() {
        played.clear()
    }
}
