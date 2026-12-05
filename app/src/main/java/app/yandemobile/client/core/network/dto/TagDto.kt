package app.yandemobile.client.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One entry of `GET /tag.json` or the value list of `GET /tag/related.json`.
 *
 * The related-tags endpoint returns a *map* of tag name to score, not this shape, so that
 * response is decoded as `Map<String, Int>` instead.
 */
@Serializable
data class TagDto(
    val id: Long = 0L,
    val name: String = "",
    val count: Long = 0L,
    /** 0 general, 1 artist, 3 copyright, 4 character, 5 style. */
    val type: Int = 0,
    val ambiguous: Boolean = false,
)

/** Typed accessor for the numeric `type` field so UI code never hard-codes magic numbers. */
enum class TagType(val apiValue: Int) {
    GENERAL(0),
    ARTIST(1),
    COPYRIGHT(3),
    CHARACTER(4),
    STYLE(5),
    UNKNOWN(-1);

    companion object {
        fun fromApiValue(value: Int): TagType = entries.firstOrNull { it.apiValue == value } ?: UNKNOWN
    }
}

/** One entry of `GET /wiki.json`. */
@Serializable
data class WikiDto(
    val id: Long = 0L,
    val title: String = "",
    val body: String = "",
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("updated_at") val updatedAt: Long = 0L,
    val version: Int = 0,
)
