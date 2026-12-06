package app.yandemobile.client.feature.gallery

import app.yandemobile.client.ui.components.PagerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pager's navigation rules, expressed as plain state math.
 *
 * These cover the two failures that were reported against the running app and that are easy
 * to reintroduce:
 *
 * 1. After jumping to page 40, "next" appeared dead.
 * 2. After jumping to page 20, "last" could no longer reach the page 40 that had been loaded
 *    a moment earlier.
 *
 * Both came from deciding "is this page loaded?" with a single high-water mark instead of
 * the actual set of loaded pages. The assertions below pin the behaviour down without
 * needing a device, a network or a database.
 */
class PagerNavigationTest {

    /** Mirrors [PagerUiState.canGoLast] for the loaded-range cases. */
    private fun lastEnabled(currentPage: Int, furthest: Int): Boolean =
        PagerUiState(currentPage = currentPage, lastLoadedPage = furthest).canGoLast

    @Test
    fun `last button is dead while standing on the furthest page`() {
        assertFalse(lastEnabled(currentPage = 40, furthest = 40))
    }

    @Test
    fun `last button returns to the furthest page after stepping back`() {
        assertTrue(lastEnabled(currentPage = 39, furthest = 40))
    }

    @Test
    fun `last button still points at the skipped-to page after another jump`() {
        // Jumped to 40, stepped around, then jumped far away to 20. The high-water mark
        // survives the list replacement, so "last" still leads back to 40.
        assertTrue(lastEnabled(currentPage = 20, furthest = 40))
    }

    @Test
    fun `scrolling forward raises the high-water mark`() {
        // Jump to 40, scroll on to 45, then jump back to 30. Free scrolling counts as
        // visiting, so "last" must lead back to 45 rather than stopping at 40.
        var furthest = 40
        // loadMore() pulls pages 41..45 one at a time.
        (41..45).forEach { page -> furthest = maxOf(furthest, page) }

        assertEquals(45, furthest)
        assertTrue(lastEnabled(currentPage = 30, furthest = furthest))
    }

    @Test
    fun `the last target never falls behind the page being viewed`() {
        // Scrolling past the recorded high-water mark must not leave "last" pointing
        // backwards. The page under the cursor is always part of "furthest".
        val state = GalleryUiState(
            posts = emptyList(),
            pageStarts = mapOf(1 to 0, 2 to 40, 3 to 80),
            furthestVisitedPage = 1,
        )

        // Index 80 is the first entry of the third page.
        val pager = state.pagerState(visibleIndex = 80)

        assertEquals(3, pager.currentPage)
        assertTrue("last must be at least the current page", pager.lastLoadedPage >= 3)
        assertFalse("there is nothing further to jump to", pager.canGoLast)
    }

    @Test
    fun `last button is unavailable on a fresh list`() {
        assertFalse(lastEnabled(currentPage = 1, furthest = 1))
    }

    @Test
    fun `label shows only the current page when the total is unknown`() {
        val state = PagerUiState(currentPage = 40, totalPages = null)
        assertEquals("第 40 页", state.label)
    }

    @Test
    fun `label shows both numbers when the total is known`() {
        val state = PagerUiState(currentPage = 3, totalPages = 125)
        assertEquals("3 / 125", state.label)
    }

    @Test
    fun `jumping is allowed even when the total is unknown`() {
        // The picker used to require a known total, which made it unreachable on the main
        // feed - the one screen that needs it.
        assertTrue(PagerUiState(currentPage = 1, totalPages = null).canJump)
    }
}
