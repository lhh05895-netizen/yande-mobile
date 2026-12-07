package app.yandemobile.client.core.data

/**
 * How much disk the image *cache* may occupy.
 *
 * Only the disk cache is configurable. The memory cache has no profile of its own: it holds
 * decoded bitmaps, is sized as a fraction of the runtime heap, and clamped for safety (see
 * [app.yandemobile.client.core.util.ImageLoaderProvider]). Offering the same "2 GB" wording
 * on it would OOM the app on every device.
 *
 * Note this is the cache, not storage: the files here are throwaway copies of images the
 * user has already looked at, kept only so scrolling back does not re-download them.
 * Clearing them loses nothing. Downloaded images live in `Pictures/<collection>` and are not
 * governed by this enum at all.
 *
 * The ladder is coarse on purpose. The question worth asking is "may the cache keep a
 * screen's worth of images, or a week's worth?", not "do I want 780 MB or 820 MB?".
 */
enum class ImageCacheProfile {

    /** One or two screens of browsing. For devices short on space. */
    LIGHT,

    /** The default: a few screens back stays warm. */
    BALANCED,

    /** Lots of scrolling, cache rarely evicted. */
    HEAVY,

    /**
     * Top of the ladder.
     *
     * Deliberately 2 GB rather than the 10 GB the first draft offered: by the time a cache
     * holds 2 GB the user has scrolled past thousands of images, and the answer is to clear
     * it, not to enlarge it. A ceiling no workflow can reach is a setting that exists only
     * to be ignored.
     */
    MAXIMUM,
    ;

    /** The nominal ceiling. See [resolveBytes] for what actually applies. */
    val fixedBytes: Long
        get() = when (this) {
            LIGHT -> 256L shl 20
            BALANCED -> 512L shl 20
            HEAVY -> 1L shl 30
            MAXIMUM -> 2L shl 30
        }

    companion object {

        /**
         * Applied on a fresh install.
         *
         * Was a hard-coded 200 MB, then briefly 1 GB. 512 MB sits between: enough that a
         * session's worth of thumbnails survives, small enough that the default costs a
         * user on a 32 GB phone nothing they did not ask for.
         */
        val DEFAULT = BALANCED

        /**
         * Fraction of *free* space a cache may claim.
         *
         * Half, not all. The cache shares the device with the user's photos, other apps and
         * the download queue; one that takes the last byte turns every unrelated write into
         * a failure, and the system starts deleting `cacheDir` out from under us.
         */
        const val SAFE_FREE_SPACE_SHARE = 0.5

        /**
         * Floor for a downgraded profile.
         *
         * A cache smaller than this misses on nearly every request, so every scroll becomes
         * a re-download - which is worse for the user than the space it saves. Below this
         * the honest move is to keep this much rather than to shrink further.
         */
        const val MIN_FLOOR_BYTES: Long = 64L shl 20

        /**
         * The ceiling this profile actually resolves to, given [freeBytes] available.
         *
         * **A profile is a maximum, not a promise.** On a device with room to spare the
         * nominal value applies and behaviour is predictable; on a nearly full device the
         * cache shrinks automatically instead of filling the disk. Resolving it here rather
         * than asking the user to confirm keeps the decision out of their hands: they asked
         * for "a large cache", not for a specific number of bytes to arbitrate.
         *
         * Pure and device-independent on purpose - [freeBytes] is injected, so every branch
         * is testable on the JVM rather than only on a phone with an almost-full disk.
         *
         * @param freeBytes bytes available on the cache's filesystem, or 0 when unknown.
         */
        fun resolveBytes(profile: ImageCacheProfile, freeBytes: Long): Long {
            val requested = profile.fixedBytes
            // No reading means no reason to second-guess the choice: an unreadable StatFs
            // says nothing about how full the disk is, and silently halving the cache would
            // be a worse failure than trusting the profile.
            if (freeBytes <= 0L) return requested
            val safeCap = (freeBytes * SAFE_FREE_SPACE_SHARE).toLong()
            return requested.coerceAtMost(maxOf(safeCap, MIN_FLOOR_BYTES))
        }

        /**
         * Whether [profile] was downgraded by [resolveBytes] on this device.
         *
         * Drives one piece of UI: the row shows the nominal label, and appends the effective
         * figure only when the two differ. Reporting the nominal value while the cache is
         * actually much smaller would be a worse deception than not offering the choice.
         */
        fun isConstrained(profile: ImageCacheProfile, freeBytes: Long): Boolean =
            resolveBytes(profile, freeBytes) < profile.fixedBytes

        /**
         * Reads a stored profile name.
         *
         * Unknown names fall back to [DEFAULT] rather than throwing. This covers upgrades:
         * an earlier build stored `ONE_GB` / `THREE_GB` / `FIVE_GB` / `TEN_GB` / `UNLIMITED`,
         * none of which exist any more. A cache ceiling is not user data, so quietly
         * returning to the default costs the user nothing and is preferable to a migration
         * whose only job is to translate one number into another.
         */
        fun fromStorage(raw: String?): ImageCacheProfile =
            entries.firstOrNull { it.name == raw } ?: DEFAULT

        /** Short label for the settings row and the picker. */
        fun label(profile: ImageCacheProfile): String = when (profile) {
            LIGHT -> "256 MB"
            BALANCED -> "512 MB"
            HEAVY -> "1 GB"
            MAXIMUM -> "2 GB"
        }

        /**
         * One line explaining what the profile costs or buys.
         *
         * Spelled out rather than left to the number: "512 MB" says nothing about whether
         * that is a lot, and the whole point of the row is to help the user decide.
         */
        fun detail(profile: ImageCacheProfile): String = when (profile) {
            LIGHT -> "只保留最近看过的，占用最少空间"
            BALANCED -> "日常浏览够用，回看不重新下载"
            HEAVY -> "刷图较多时基本不用重新加载"
            MAXIMUM -> "缓存上限；再多也不会有明显提升"
        }
    }
}
