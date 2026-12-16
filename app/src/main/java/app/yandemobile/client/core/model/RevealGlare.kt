package app.yandemobile.client.core.model

/**
 * The "a picture just arrived" glare that plays over a tile or a detail page once the
 * chosen rendition is on screen.
 *
 * ## What is configurable, and what is not
 *
 * The colour family, how strong it is and how wide the band is - those are taste, so they
 * are here. What is *not* configurable is the shape: a diagonal band with a white core and
 * tinted flanks, sliding once and leaving. That shape is what makes it read as light passing
 * over a photo rather than as a coloured stripe, and every value baked into it was chosen
 * against that reading.
 *
 * ## Why a small set of named presets and not a colour picker
 *
 * A full picker would let the glare be set to a colour that is invisible over a white
 * artwork or garish over a dark one - and the preview the user is judging it against is a
 * grid of photographs, not a swatch. A handful of presets that are known to work over both
 * light and dark pictures answers the question the user actually has ("what does it look
 * like") without handing them a way to make it worse.
 */
enum class RevealGlareColor {

    /** A cool, very slightly blue white - the default. Reads as a lens reflection. */
    COOL_WHITE,

    /** Warm, like sunlight on a print. */
    CHAMPAGNE,

    /** Clearly blue, for a cooler cast than [COOL_WHITE]. */
    ICE_BLUE,

    /** Pale green-cyan. */
    MINT,

    /** A soft pink - echoes the app's brand accent without being it. */
    SAKURA,

    /** Pale violet. */
    LAVENDER,

    /** Neutral white, the most restrained of the set. */
    PURE_WHITE,

    /** Warm orange, like a sodium lamp. */
    AMBER,

    /** Clear blue, more saturated than [ICE_BLUE]. */
    AZURE,

    /** Warm green, like a traffic light. */
    JADE,

    /** Saturated pink-red, the strongest of the set. */
    ROSE,

    /** Bright cyan, almost a glow. */
    CYAN,

    /** Deep orange-red, like a sunset. */
    CORAL,

    /** Grass green, clearly different from [MINT]. */
    LIME,
    ;

    companion object {

        val DEFAULT = COOL_WHITE

        /** Reads a stored value, falling back to [DEFAULT] for anything unrecognised. */
        fun fromStorage(raw: String?): RevealGlareColor =
            entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}

/**
 * The user's chosen look for the reveal glare.
 *
 * Stored as one value so the settings screen can present it as a single row, and so a
 * caller reads all three parts together rather than as three unrelated preferences that
 * could be spread across a partial update.
 *
 * @param color which of [RevealGlareColor] to tint the band with.
 * @param intensity 0..1 - how strong the whole effect is. Scales both the tinted flanks and
 *   the white core, so one control works whatever colour is chosen.
 * @param width 0..1 - how wide the band is, relative to the span the presets were tuned
 *   against. 0.5 is the default; the ends are "barely wider than the highlight" and "a wash
 *   across most of the tile".
 */
data class RevealGlare(
    val color: RevealGlareColor = RevealGlareColor.DEFAULT,
    val intensity: Float = DEFAULT_INTENSITY,
    val width: Float = DEFAULT_WIDTH,
) {

    /** All three parts back in range, whatever the caller passed in. */
    fun clamped(): RevealGlare = RevealGlare(
        color = color,
        intensity = intensity.coerceIn(0f, 1f),
        width = width.coerceIn(0f, 1f),
    )

    companion object {

        val DEFAULT = RevealGlare()

        const val DEFAULT_INTENSITY = 0.5f
        const val DEFAULT_WIDTH = 0.5f

        /**
         * Reads the three values back from storage, clamping as it goes.
         *
         * Storage is not trusted: a value written by an older build, or a partial write, must
         * not be able to paint a glare at 400% or negative.
         */
        fun fromStorage(colorRaw: String?, intensityRaw: Float?, widthRaw: Float?): RevealGlare =
            RevealGlare(
                color = RevealGlareColor.fromStorage(colorRaw),
                intensity = intensityRaw ?: DEFAULT_INTENSITY,
                width = widthRaw ?: DEFAULT_WIDTH,
            ).clamped()
    }
}
