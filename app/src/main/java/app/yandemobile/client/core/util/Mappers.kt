package app.yandemobile.client.core.util

import app.yandemobile.client.core.model.ImageUrls
import app.yandemobile.client.core.model.Pool
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.Rating
import app.yandemobile.client.core.model.RelatedTag
import app.yandemobile.client.core.model.Tag
import app.yandemobile.client.core.model.TagCategory
import app.yandemobile.client.core.model.WikiPage
import app.yandemobile.client.core.network.dto.PoolDto
import app.yandemobile.client.core.network.dto.PostDto
import app.yandemobile.client.core.network.dto.TagDto
import app.yandemobile.client.core.network.dto.TagType
import app.yandemobile.client.core.network.dto.WikiDto

/**
 * Wire model to domain model conversion. Every quirk of the API is absorbed here so the
 * rest of the app deals with clean, non-null types.
 */
object Mappers {

    /**
     * The `tags` field mixes real tags with search operators such as `rating:safe` and
     * `vote:+`. Those are not tags, so they are dropped when building the display list.
     */
    private val NON_TAG_PREFIXES = listOf("rating:", "vote:", "vote±", "approver:", "commenter:")

    fun PostDto.toPost(): Post = Post(
        id = id,
        tags = parseTags(tags),
        rating = Rating.fromApiValue(rating),
        score = score,
        width = width,
        height = height,
        fileSize = fileSize,
        fileExtension = fileExt,
        source = source?.takeIf { it.isNotBlank() },
        md5 = md5,
        author = author,
        createdAt = createdAt,
        hasChildren = hasChildren,
        parentId = parentId,
        urls = ImageUrls(
            preview = previewUrl,
            sample = sampleUrl,
            jpeg = jpegUrl,
            original = fileUrl,
        ),
    )

    fun List<PostDto>.toPosts(): List<Post> = map { it.toPost() }

    fun parseTags(raw: String): List<String> =
        raw.split(' ')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { tag -> NON_TAG_PREFIXES.any { tag.startsWith(it) } }
            .distinct()
            .toList()

    fun TagDto.toTag(): Tag = Tag(
        id = id,
        name = name,
        count = count.takeIf { it > 0 },
        type = toTagCategory(),
        ambiguous = ambiguous,
    )

    private fun TagDto.toTagCategory(): TagCategory =
        when (TagType.fromApiValue(type)) {
            TagType.GENERAL -> TagCategory.GENERAL
            TagType.ARTIST -> TagCategory.ARTIST
            TagType.COPYRIGHT -> TagCategory.COPYRIGHT
            TagType.CHARACTER -> TagCategory.CHARACTER
            TagType.STYLE -> TagCategory.STYLE
            TagType.UNKNOWN -> TagCategory.UNKNOWN
        }

    fun Map<String, Int>.toRelatedTags(): List<RelatedTag> =
        entries
            .map { RelatedTag(name = it.key, score = it.value) }
            .sortedByDescending { it.score }

    fun PoolDto.toPool(): Pool = Pool(
        id = id,
        name = name,
        description = description,
        postCount = postCount,
        isActive = isActive,
        isPublic = isPublic,
        posts = posts?.map { it.toPost() }.orEmpty(),
    )

    fun WikiDto.toWikiPage(): WikiPage = WikiPage(
        id = id,
        title = title,
        body = body,
        updatedAt = updatedAt,
    )
}
