package app.yandemobile.client.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TagQueryTest {

    @Test
    fun `empty query has no expression and empty key`() {
        val query = TagQuery()

        assertTrue(query.isEmpty)
        assertNull(query.expression)
        assertEquals("", query.key)
    }

    @Test
    fun `expression joins tags with single spaces`() {
        val query = TagQuery(listOf("hatsune_miku", "solo"))

        assertEquals("hatsune_miku solo", query.expression)
        assertEquals("hatsune_miku solo", query.key)
    }

    @Test
    fun `parse collapses whitespace and drops duplicates`() {
        val query = TagQuery.parse("  hatsune_miku \t solo \n hatsune_miku  ")

        assertEquals(listOf("hatsune_miku", "solo"), query.tags)
    }

    @Test
    fun `parse returns empty query for blank input`() {
        assertEquals(TagQuery(), TagQuery.parse(null))
        assertEquals(TagQuery(), TagQuery.parse(""))
        assertEquals(TagQuery(), TagQuery.parse("    "))
    }

    @Test
    fun `plus appends new tags in order`() {
        val query = TagQuery().plus("hatsune_miku").plus("solo")

        assertEquals(listOf("hatsune_miku", "solo"), query.tags)
        assertEquals("hatsune_miku solo", query.expression)
    }

    @Test
    fun `plus ignores duplicates and blanks`() {
        val base = TagQuery(listOf("solo"))

        assertEquals(base, base.plus("solo"))
        assertEquals(base, base.plus("   "))
        // Identity, not just equality: a no-op must not allocate a new list.
        assertSame(base, base.plus("solo"))
    }

    @Test
    fun `minus removes a tag`() {
        val query = TagQuery(listOf("hatsune_miku", "solo")).minus("solo")

        assertEquals(listOf("hatsune_miku"), query.tags)
    }

    @Test
    fun `minus keeps query unchanged when tag is absent`() {
        val base = TagQuery(listOf("solo"))

        assertEquals(base, base.minus("missing"))
    }

    @Test
    fun `removing the last tag yields an unfiltered query`() {
        val query = TagQuery(listOf("solo")).minus("solo")

        assertTrue(query.isEmpty)
        assertNull(query.expression)
    }

    @Test
    fun `parse preserves search operators`() {
        // rating:, score: and a leading minus are server syntax and must survive intact.
        val query = TagQuery.parse("rating:safe score:>=10 -tagme")

        assertEquals(listOf("rating:safe", "score:>=10", "-tagme"), query.tags)
    }

    @Test
    fun `different tag sets produce different keys`() {
        val a = TagQuery(listOf("a", "b"))
        val b = TagQuery(listOf("b", "a"))

        // Order is meaningful to the server (order:/sort operators), so the keys must
        // differ even though the same tags are present.
        assertTrue(a.key != b.key)
    }

    @Test
    fun `parse then expression round trips`() {
        val raw = "hatsune_miku solo"

        assertEquals(raw, TagQuery.parse(raw).expression)
    }
}
