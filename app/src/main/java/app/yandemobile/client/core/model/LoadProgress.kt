package app.yandemobile.client.core.model

/**
 * How the "bytes are still arriving" indicator looks.
 *
 * ## What this is, and what it is not
 *
 * This is the bar that fills while the chosen rendition's bytes are still in flight. It is
 * strictly paired with the reveal glare
 * ([RevealGlare]): the bar is on screen only while bytes are moving, disappears the instant
 * they stop, and the glare only starts once the picture is actually drawn. The two never
 * overlap - see `PostCard` for the ordering.
 *
 * ## Why it exists at all
 *
 * On a slow connection the cheap rendition is already showing, so without this the tile
 * looks finished while the full-quality image is still on its way - and then it silently
 * sharpens. A bar makes the wait legible and gives the reveal something to land on.
 *
 * @param enabled turns the whole indicator off. Independent of the glare: switching this
 *   off leaves the reveal animation untouched.
 * @param color which tint to draw the bar in, or null to follow the glare's colour.
 * @param thicknessDp how thick the bar is, 1..4dp.
 * @param ringSizeDp diameter of the corner ring, 16..48dp. Separate from [thicknessDp]:
 *   one is the stroke, the other the dial it is drawn on.
 */
data class LoadProgress(
    val enabled: Boolean = true,
    /** Null means "use whatever [RevealGlare.color] is" - one choice drives both. */
    val color: RevealGlareColor? = null,
    val thicknessDp: Float = DEFAULT_THICKNESS_DP,
    val ringSizeDp: Float = DEFAULT_RING_SIZE_DP,
) {

    /** Everything back in range, whatever the caller passed in. */
    fun clamped(): LoadProgress = copy(
        thicknessDp = thicknessDp.coerceIn(MIN_THICKNESS_DP, MAX_THICKNESS_DP),
        ringSizeDp = ringSizeDp.coerceIn(MIN_RING_SIZE_DP, MAX_RING_SIZE_DP),
    )

    companion object {

        val DEFAULT = LoadProgress()

        const val DEFAULT_THICKNESS_DP = 2f
        const val MIN_THICKNESS_DP = 1f
        const val MAX_THICKNESS_DP = 4f

        const val DEFAULT_RING_SIZE_DP = 32f
        const val MIN_RING_SIZE_DP = 16f
        const val MAX_RING_SIZE_DP = 64f

        /** Reads the three values back from storage, clamping as it goes. */
        fun fromStorage(
            enabledRaw: Boolean?,
            colorRaw: String?,
            thicknessRaw: Float?,
            ringSizeRaw: Float?,
        ): LoadProgress = LoadProgress(
            enabled = enabledRaw ?: DEFAULT.enabled,
            // Absent means "follow the glare"; a stored value that no longer names a colour
            // falls back to the same, rather than to some arbitrary preset.
            color = colorRaw?.let { RevealGlareColor.entries.firstOrNull { c -> c.name == it } },
            thicknessDp = thicknessRaw ?: DEFAULT_THICKNESS_DP,
            ringSizeDp = ringSizeRaw ?: DEFAULT_RING_SIZE_DP,
        ).clamped()
    }
}
