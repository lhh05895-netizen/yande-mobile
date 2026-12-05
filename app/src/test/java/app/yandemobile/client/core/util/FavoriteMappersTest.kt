package app.yandemobile.client.core.util

import app.yandemobile.client.core.model.ImageUrls
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.Rating
import app.yandemobile.client.core.util.FavoriteMappers.toFavoriteEntity
import app.yandemobile.client.core.util.FavoriteMappers.toPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FavoriteMappersTest {

    @Test
    fun `round trip preserves everything the thumbnail needs`() {
        val original = samplePost()
        val restored = original.toFavoriteEntity(savedAt = 1000L).toPost()

        assertEquals(original.id, restored.id)
        assertEquals(original.width, restored.width)
        assertEquals(original.height, restored.height)
        assertEquals(original.rating, restored.rating)
        assertEquals(original.score, restored.score)
        assertEquals(original.tags, restored.tags)
        assertEquals(original.fileExtension, restored.fileExtension)
        assertEquals(original.md5, restored.md5)
        assertEquals(original.author, restored.author)
        assertEquals(original.urls, restored.urls)
    }

    @Test
    fun `tags survive the space separated round trip`() {
        val original = samplePost(tags = listOf("hatsune_miku", "vocaloid", "solo"))
        val restored = original.toFavoriteEntity(0L).toPost()

        assertEquals(listOf("hatsune_miku", "vocaloid", "solo"), restored.tags)
    }

    @Test
    fun `post without tags round trips to an empty list`() {
        // Guards the blank-string special case: split(' ') on "" would yield [""].
        val restored = samplePost(tags = emptyList()).toFavoriteEntity(0L).toPost()

        assertEquals(emptyList<String>(), restored.tags)
    }

    @Test
    fun `rating letter survives`() {
        val restored = samplePost(rating = Rating.EXPLICIT).toFavoriteEntity(0L).toPost()

        assertEquals(Rating.EXPLICIT, restored.rating)
    }

    @Test
    fun `null source stays null`() {
        val restored = samplePost(source = null).toFavoriteEntity(0L).toPost()

        assertNull(restored.source)
    }

    private fun samplePost(
        tags: List<String> = listOf("alp"),
        rating: Rating = Rating.QUESTIONABLE,
        source: String? = "https://example.com/x",
    ) = Post(
        id = 1273664L,
        tags = tags,
        rating = rating,
        score = 13,
        width = 1758,
        height = 2334,
        fileSize = 424_944L,
        fileExtension = "jpg",
        source = source,
        md5 = "a24db89986c8e862eca07d5a76365077",
        author = "klasnic",
        createdAt = 1796406091L,
        hasChildren = false,
        parentId = null,
        urls = ImageUrls(
            preview = "https://assets.yande.re/p.jpg",
            sample = "https://files.yande.re/s.jpg",
            jpeg = "https://files.yande.re/j.jpg",
            original = "https://files.yande.re/f.jpg",
        ),
    )
}
