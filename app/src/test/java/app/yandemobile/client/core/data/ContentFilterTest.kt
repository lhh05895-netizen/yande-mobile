package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.Rating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentFilterTest {

    @Test
    fun `safe rejects everything above safe`() {
        assertTrue(ContentFilter.SAFE.permits(Rating.SAFE))
        assertFalse(ContentFilter.SAFE.permits(Rating.QUESTIONABLE))
        assertFalse(ContentFilter.SAFE.permits(Rating.EXPLICIT))
    }

    @Test
    fun `sensitive-only is the exact inverse of safe`() {
        // The two filters must never both permit a post, and together they must cover every
        // rating. A gap here would make a post disappear from both views.
        Rating.entries.forEach { rating ->
            val safe = ContentFilter.SAFE.permits(rating)
            val sensitive = ContentFilter.QUESTIONABLE_AND_EXPLICIT.permits(rating)

            assertTrue("$rating permitted by nobody", safe || sensitive)
            assertFalse("$rating permitted by both", safe && sensitive)
        }
    }

    @Test
    fun `all permits every rating`() {
        Rating.entries.forEach { rating ->
            assertTrue(ContentFilter.ALL.permits(rating))
        }
    }

    @Test
    fun `middle filter stops at explicit`() {
        assertTrue(ContentFilter.SAFE_AND_QUESTIONABLE.permits(Rating.SAFE))
        assertTrue(ContentFilter.SAFE_AND_QUESTIONABLE.permits(Rating.QUESTIONABLE))
        assertFalse(ContentFilter.SAFE_AND_QUESTIONABLE.permits(Rating.EXPLICIT))
    }

    @Test
    fun `moving from safe to all asks for confirmation`() {
        // Admitting explicit for the first time is the case the dialog exists for.
        assertTrue(ContentFilter.ALL.widens(ContentFilter.SAFE))
        assertTrue(ContentFilter.ALL.widens(ContentFilter.SAFE_AND_QUESTIONABLE))
    }

    @Test
    fun `narrowing back never asks for confirmation`() {
        assertFalse(ContentFilter.SAFE.widens(ContentFilter.ALL))
        assertFalse(ContentFilter.SAFE_AND_QUESTIONABLE.widens(ContentFilter.ALL))
    }

    @Test
    fun `selecting the sensitive-only view asks for confirmation`() {
        // Not a widening in the rating sense, but it hides everything currently on screen,
        // which is startling enough to deserve one.
        assertTrue(
            ContentFilter.QUESTIONABLE_AND_EXPLICIT.widens(ContentFilter.SAFE)
        )
        assertTrue(
            ContentFilter.QUESTIONABLE_AND_EXPLICIT.widens(ContentFilter.ALL)
        )
    }

    @Test
    fun `choosing the active filter is not a change`() {
        ContentFilter.entries.forEach { filter ->
            assertFalse(filter.widens(filter))
        }
    }

    @Test
    fun `unknown stored value falls back to safe`() {
        // A preference written by a future build must not open the app up wide.
        assertEquals(ContentFilter.SAFE, ContentFilter.fromStorage("SOMETHING_NEW"))
        assertEquals(ContentFilter.SAFE, ContentFilter.fromStorage(null))
    }

    @Test
    fun `stored value round-trips`() {
        ContentFilter.entries.forEach { filter ->
            assertEquals(filter, ContentFilter.fromStorage(filter.name))
        }
    }
}
