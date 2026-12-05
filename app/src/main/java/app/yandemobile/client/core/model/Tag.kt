package app.yandemobile.client.core.model

data class Tag(
    val id: Long,
    val name: String,
    val count: Long?,
    val type: TagCategory,
    val ambiguous: Boolean,
)

enum class TagCategory {
    GENERAL,
    ARTIST,
    COPYRIGHT,
    CHARACTER,
    STYLE,
    UNKNOWN,
}

/** A related tag plus its relevance score, from `GET /tag/related.json`. */
data class RelatedTag(
    val name: String,
    val score: Int,
)
