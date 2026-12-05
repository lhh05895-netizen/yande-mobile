package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.SortOrder
import app.yandemobile.client.core.model.TagQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class GalleryQueryTest {

    private fun fixedNow(): Calendar = Calendar.getInstance().apply {
        set(2026, 11, 5, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun build(
        contentFilter: ContentFilter = ContentFilter.SAFE,
        tags: List<String> = emptyList(),
        blocked: List<String> = emptyList(),
        filter: PostFilter = PostFilter.Default,
    ): String? = GalleryQuery.build(
        contentFilter = contentFilter,
        query = TagQuery(tags),
        blockedTags = blocked,
        filter = filter,
        now = fixedNow(),
    )

    @Test
    fun `safe filter alone yields the rating term`() {
        assertEquals("rating:safe", build())
    }

    @Test
    fun `blocked tags are appended as negative terms`() {
        val expression = build(blocked = listOf("guro", "scat"))

        assertEquals("rating:safe -guro -scat", expression)
    }

    @Test
    fun `blacklist survives alongside user tags`() {
        val expression = build(tags = listOf("hatsune_miku"), blocked = listOf("guro"))

        assertEquals("rating:safe hatsune_miku -guro", expression)
    }

    @Test
    fun `blocked tag and user tag do not collide`() {
        // A user who searches for a tag they also blocked gets an impossible query, which
        // the server answers with an empty list. That is the honest outcome; silently
        // dropping either term would hide what is going on.
        val expression = build(tags = listOf("guro"), blocked = listOf("guro"))

        assertEquals("rating:safe guro -guro", expression)
    }

    @Test
    fun `empty blacklist adds no stray separator`() {
        val expression = build(tags = listOf("solo"), blocked = emptyList())

        assertEquals("rating:safe solo", expression)
        assertFalse(expression!!.contains("  "))
    }

    @Test
    fun `all content filter omits the rating gate`() {
        val expression = build(contentFilter = ContentFilter.ALL, tags = listOf("solo"))

        assertEquals("solo", expression)
    }

    @Test
    fun `middle content filter excludes explicit only`() {
        val expression = build(contentFilter = ContentFilter.SAFE_AND_QUESTIONABLE)

        assertEquals("-rating:explicit", expression)
    }

    @Test
    fun `sensitive-only filter excludes safe`() {
        // The exact inverse of the default gate. Written as a negation because the API has
        // no union operator: `rating:q rating:e` would require both at once.
        val expression = build(contentFilter = ContentFilter.QUESTIONABLE_AND_EXPLICIT)

        assertEquals("-rating:safe", expression)
    }

    @Test
    fun `sheet filters come after the blacklist`() {
        val expression = build(
            tags = listOf("solo"),
            blocked = listOf("guro"),
            filter = PostFilter(sortOrder = SortOrder.SCORE),
        )!!

        // Order matters for readability and for matching the site's own URL shape.
        assertTrue(expression.indexOf("-guro") < expression.indexOf("order:score"))
    }

    @Test
    fun `nothing to filter yields null rather than an empty string`() {
        // A null tells Retrofit to omit the parameter entirely, which is what the front page
        // wants; an empty string would send `tags=`.
        assertEquals(null, build(contentFilter = ContentFilter.ALL))
    }
}
