package app.yandemobile.client.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A post the user has opened, stored so it can be reopened without a search.
 *
 * [postId] is the primary key on purpose: revisiting a post should move it to the top of the
 * list rather than add a second row. That is also what bounds the table — see
 * [app.yandemobile.client.core.data.HistoryRepository] for the trimming rule.
 */
@Entity(tableName = "history")
data class HistoryEntity(
    @PrimaryKey val postId: Long,
    val previewUrl: String,
    val sampleUrl: String,
    val jpegUrl: String,
    val originalUrl: String,
    val width: Int,
    val height: Int,
    val rating: String,
    val score: Int,
    val tags: String,
    val fileExtension: String,
    val source: String?,
    val md5: String,
    val author: String,
    val createdAt: Long,
    /** Last time this post was opened; the list is ordered by it, newest first. */
    val viewedAt: Long,
)
