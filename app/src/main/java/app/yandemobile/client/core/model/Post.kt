package app.yandemobile.client.core.model

/**
 * A post as the app understands it.
 *
 * Deliberately narrower than the wire DTO: the UI only ever needs one image per quality
 * tier plus a bit of metadata, and keeping the two apart means a response shape change
 * stays inside [app.yandemobile.client.core.util.Mappers].
 */
data class Post(
    val id: Long,
    /** Server-provided tag list, already split and rating tags removed. */
    val tags: List<String>,
    val rating: Rating,
    val score: Int,
    val width: Int,
    val height: Int,
    val fileSize: Long,
    val fileExtension: String,
    val source: String?,
    val md5: String,
    /**
     * Who uploaded the post, not who drew it.
     *
     * The API calls this field `author`, which reads as the artist and is why the UI says
     * "上传者" rather than "作者". Renaming the field would mean renaming a column in two
     * Room tables and migrating both, so the clarification lives here and in the label.
     */
    val author: String,
    val createdAt: Long,
    val hasChildren: Boolean,
    val parentId: Long?,
    /** Ordered from cheapest to most expensive; pick with [imageUrl]. */
    val urls: ImageUrls,
) {
    /** Portrait vs landscape, used to size staggered grid cells without layout jumps. */
    val aspectRatio: Float
        get() = if (width > 0 && height > 0) width.toFloat() / height else DEFAULT_ASPECT_RATIO

    val isVideo: Boolean
        get() = fileExtension.equals("mp4", true) || fileExtension.equals("webm", true)

    val isAnimatedImage: Boolean
        get() = fileExtension.equals("gif", true)

    /** True when the original needs the video player rather than Coil. */
    val needsVideoPlayer: Boolean
        get() = isVideo

    fun imageUrl(quality: ImageQuality): String = when (quality) {
        ImageQuality.PREVIEW -> urls.preview
        ImageQuality.SAMPLE -> urls.sample.ifBlank { urls.jpeg.ifBlank { urls.original } }
        ImageQuality.JPEG -> urls.jpeg.ifBlank { urls.sample.ifBlank { urls.original } }
        ImageQuality.ORIGINAL -> urls.original.ifBlank { urls.jpeg.ifBlank { urls.sample } }
    }

    companion object {
        private const val DEFAULT_ASPECT_RATIO = 0.7f
    }
}

/** The four tiers yande.re exposes in a single `/post.json` payload. */
enum class ImageQuality {
    PREVIEW,
    SAMPLE,
    JPEG,
    ORIGINAL,
}

data class ImageUrls(
    val preview: String,
    val sample: String,
    val jpeg: String,
    val original: String,
)

enum class Rating(val apiValue: String) {
    SAFE("s"),
    QUESTIONABLE("q"),
    EXPLICIT("e"),
    UNKNOWN("");

    companion object {
        fun fromApiValue(value: String?): Rating =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: UNKNOWN
    }
}
