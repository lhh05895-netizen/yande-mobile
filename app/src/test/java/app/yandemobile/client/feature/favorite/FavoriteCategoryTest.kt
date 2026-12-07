package app.yandemobile.client.feature.favorite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteCategoryTest {

    @Test
    fun `every category has a label`() {
        // The bar renders one segment per entry, so a missing branch would show up as an
        // empty segment rather than as a compile error.
        FavoriteCategory.entries.forEach { category ->
            assertTrue(category.label().isNotBlank())
        }
    }

    @Test
    fun `labels are distinct`() {
        // Two segments reading the same thing would make the control ambiguous.
        val labels = FavoriteCategory.entries.map { it.label() }
        assertEquals(labels.size, labels.distinct().size)
    }

    @Test
    fun `pictures is the default tab`() {
        // Restored from a saved index; anything unknown must land on the picture side,
        // which is the one that always exists.
        assertEquals(FavoriteCategory.PICTURES, FavoriteCategory.fromIndex(0))
        assertEquals(FavoriteCategory.ARTISTS, FavoriteCategory.fromIndex(1))
    }

    @Test
    fun `an out of range index falls back to pictures`() {
        assertEquals(FavoriteCategory.PICTURES, FavoriteCategory.fromIndex(-1))
        assertEquals(FavoriteCategory.PICTURES, FavoriteCategory.fromIndex(99))
    }
}
