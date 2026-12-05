package app.yandemobile.client.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One entry of `GET /pool.json`.
 *
 * The `posts` array is only populated when a single pool is requested by id/name through
 * `GET /pool/show.json`, hence the nullable default.
 */
@Serializable
data class PoolDto(
    val id: Long = 0L,
    val name: String = "",
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("updated_at") val updatedAt: Long = 0L,
    val description: String = "",
    @SerialName("is_active") val isActive: Boolean = false,
    @SerialName("is_public") val isPublic: Boolean = false,
    @SerialName("post_count") val postCount: Int = 0,
    val posts: List<PostDto>? = null,
)
