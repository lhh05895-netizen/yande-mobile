package app.yandemobile.client.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One entry of `GET /post.json`.
 *
 * Moebooru is loose about which fields it emits, so every field is nullable or has a
 * default. Guessing an "always present" field here is what turns a working feed into a
 * `SerializationException` the first time an older, incomplete post shows up.
 */
@Serializable
data class PostDto(
    val id: Long = 0L,
    /** Space separated tag list, e.g. `hatsune_miku vocaloid rating:safe`. */
    val tags: String = "",
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("updated_at") val updatedAt: Long = 0L,
    @SerialName("creator_id") val creatorId: Long? = null,
    @SerialName("approver_id") val approverId: Long? = null,
    val author: String = "",
    val change: Long? = null,
    val source: String? = null,
    val score: Int = 0,
    val md5: String = "",
    @SerialName("file_size") val fileSize: Long = 0L,
    @SerialName("file_ext") val fileExt: String = "",
    @SerialName("file_url") val fileUrl: String = "",
    @SerialName("jpeg_url") val jpegUrl: String = "",
    @SerialName("jpeg_width") val jpegWidth: Int = 0,
    @SerialName("jpeg_height") val jpegHeight: Int = 0,
    @SerialName("jpeg_file_size") val jpegFileSize: Long = 0L,
    @SerialName("sample_url") val sampleUrl: String = "",
    @SerialName("sample_width") val sampleWidth: Int = 0,
    @SerialName("sample_height") val sampleHeight: Int = 0,
    @SerialName("sample_file_size") val sampleFileSize: Long = 0L,
    @SerialName("preview_url") val previewUrl: String = "",
    @SerialName("preview_width") val previewWidth: Int = 0,
    @SerialName("preview_height") val previewHeight: Int = 0,
    @SerialName("actual_preview_width") val actualPreviewWidth: Int = 0,
    @SerialName("actual_preview_height") val actualPreviewHeight: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    /** `"s"` (safe), `"q"` (questionable) or `"e"` (explicit). */
    val rating: String = "",
    @SerialName("is_rating_locked") val isRatingLocked: Boolean = false,
    @SerialName("has_children") val hasChildren: Boolean = false,
    @SerialName("parent_id") val parentId: Long? = null,
    val status: String = "",
    @SerialName("is_pending") val isPending: Boolean = false,
    @SerialName("is_held") val isHeld: Boolean = false,
    @SerialName("is_shown_in_index") val isShownInIndex: Boolean = true,
    @SerialName("is_note_locked") val isNoteLocked: Boolean = false,
    @SerialName("last_noted_at") val lastNotedAt: Long = 0L,
    @SerialName("last_commented_at") val lastCommentedAt: Long = 0L,
)
