package app.yandemobile.client.core.update

/**
 * A dotted version number that can be compared.
 *
 * Written by hand rather than pulled from a library because the comparison has exactly two
 * callers and the edge cases are small enough to pin down with tests: a leading `v`, a
 * missing patch component, and any pre-release suffix (`1.0.1-beta`) must all behave.
 *
 * Comparison is numeric per component, not lexicographic: `1.10` is newer than `1.9`, which
 * string comparison gets wrong.
 */
data class Version(val components: List<Int>) : Comparable<Version> {

    override fun compareTo(other: Version): Int {
        val size = maxOf(components.size, other.components.size)
        for (index in 0 until size) {
            // Missing components count as zero so 1.0 and 1.0.0 compare equal.
            val mine = components.getOrElse(index) { 0 }
            val theirs = other.components.getOrElse(index) { 0 }
            if (mine != theirs) return mine.compareTo(theirs)
        }
        return 0
    }

    override fun toString(): String = components.joinToString(".")

    companion object {
        /**
         * Parses `v1.2.3`, `1.2`, `1.2.3-beta`, and `1.2.3 (build 7)`.
         *
         * Returns null for anything without a leading digit, which is how non-version tags
         * such as `nightly` are rejected rather than silently treated as 0.0.0.
         */
        fun parse(raw: String?): Version? {
            if (raw.isNullOrBlank()) return null

            val trimmed = raw.trim().removePrefix("v").removePrefix("V")
            // Keep the leading run of digits and dots; everything from the first other
            // character (a hyphen, a space, a bracket) is a suffix and not part of ordering.
            val numeric = trimmed.takeWhile { it.isDigit() || it == '.' }
            if (numeric.isEmpty()) return null

            val parts = numeric.split('.')
            if (parts.any { it.isEmpty() }) return null

            val components = parts.map { it.toIntOrNull() ?: return null }
            return Version(components)
        }
    }
}
