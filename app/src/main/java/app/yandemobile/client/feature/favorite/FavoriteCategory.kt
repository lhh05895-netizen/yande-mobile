package app.yandemobile.client.feature.favorite

/**
 * The two collections the favourites screen can show.
 *
 * Kept apart rather than merged into one list because they are different kinds of thing: a
 * picture is an image the user saved, an artist is a person whose work they follow. Merging
 * them into one grid - even sorted by date - would put a face-sized cover next to a
 * thumbnail and leave the count meaningless.
 */
enum class FavoriteCategory {
    PICTURES,
    ARTISTS,
    ;

    companion object {
        /**
         * Restores the tabs from an index.
         *
         * Out-of-range values fall back to [PICTURES] rather than throwing: the state is
         * restored from a saved bundle, and a stale index from an older build should land
         * somewhere sensible instead of crashing the screen on open.
         */
        fun fromIndex(index: Int): FavoriteCategory =
            entries.getOrNull(index) ?: PICTURES
    }
}
