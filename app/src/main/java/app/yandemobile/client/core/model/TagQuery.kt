package app.yandemobile.client.core.model

/**
 * A multi-tag search expression.
 *
 * yande.re takes tags as one space separated string that doubles as the query language
 * (`rating:safe`, `score:>=10`, `order:score`, `-tagme`). This type owns the rules for
 * building that string so no screen has to hand-roll concatenation and get the spacing
 * wrong.
 *
 * Order is preserved and duplicates are rejected: the server treats a repeated tag as a
 * no-op, and the UI should not show the same chip twice.
 */
data class TagQuery(val tags: List<String> = emptyList()) {

    val isEmpty: Boolean get() = tags.isEmpty()

    /** The value passed to the `tags` query parameter, or `null` when there is no filter. */
    val expression: String? get() = if (tags.isEmpty()) null else tags.joinToString(SEPARATOR)

    /**
     * Identifies this gallery in [app.yandemobile.client.core.data.GallerySession].
     *
     * Built from the normalised expression so trivially different whitespace collapses to
     * the same key while a genuinely different tag set stays separate.
     */
    val key: String get() = expression.orEmpty()

    /** Adds a tag, ignoring blanks and duplicates. */
    fun plus(tag: String): TagQuery {
        val normalised = normalise(tag) ?: return this
        if (tags.contains(normalised)) return this
        return copy(tags = tags + normalised)
    }

    /** Removes a tag; a no-op when it is not present. */
    fun minus(tag: String): TagQuery {
        val normalised = normalise(tag) ?: return this
        if (!tags.contains(normalised)) return this
        return copy(tags = tags - normalised)
    }

    companion object {
        private const val SEPARATOR = " "

        /**
         * Parses a raw expression such as `hatsune_miku  solo -tagme`.
         *
         * Whitespace is collapsed and empty tokens dropped, which is what keeps [key]
         * stable across reformatting.
         */
        fun parse(raw: String?): TagQuery {
            if (raw.isNullOrBlank()) return TagQuery()
            val tokens = raw.split(' ', '\t', '\n')
                .mapNotNull { normalise(it) }
                .distinct()
            return TagQuery(tokens)
        }

        private fun normalise(token: String): String? =
            token.trim().takeIf { it.isNotEmpty() }
    }
}
