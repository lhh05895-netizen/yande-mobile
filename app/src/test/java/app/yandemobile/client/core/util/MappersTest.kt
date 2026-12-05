package app.yandemobile.client.core.util

import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Rating
import app.yandemobile.client.core.network.dto.PostDto
import app.yandemobile.client.core.util.Mappers.parseTags
import app.yandemobile.client.core.util.Mappers.toPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MappersTest {

    @Test
    fun `parseTags drops search operators and deduplicates`() {
        val raw = "hatsune_miku vocaloid rating:safe vote:+ score:>=10 hatsune_miku -tagme"
        val tags = parseTags(raw)

        assertEquals(listOf("hatsune_miku", "vocaloid", "score:>=10", "-tagme"), tags)
    }

    @Test
    fun `parseTags tolerates empty and blank input`() {
        assertEquals(emptyList<String>(), parseTags(""))
        assertEquals(emptyList<String>(), parseTags("   "))
    }

    @Test
    fun `rating maps api letters`() {
        assertEquals(Rating.SAFE, Rating.fromApiValue("s"))
        assertEquals(Rating.QUESTIONABLE, Rating.fromApiValue("q"))
        assertEquals(Rating.EXPLICIT, Rating.fromApiValue("e"))
        assertEquals(Rating.UNKNOWN, Rating.fromApiValue(null))
        assertEquals(Rating.UNKNOWN, Rating.fromApiValue(""))
    }

    @Test
    fun `post with mostly missing fields still maps`() {
        val post = PostDto(id = 42, previewUrl = "https://x/preview.jpg").toPost()

        assertEquals(42L, post.id)
        assertEquals(Rating.UNKNOWN, post.rating)
        assertTrue(post.tags.isEmpty())
        assertEquals("https://x/preview.jpg", post.urls.preview)
    }

    @Test
    fun `aspect ratio falls back when dimensions are missing`() {
        val post = PostDto(id = 1).toPost()

        assertEquals(0.7f, post.aspectRatio, 0.0001f)
    }

    @Test
    fun `image quality falls back from empty sample url`() {
        val post = PostDto(
            id = 1,
            previewUrl = "preview",
            sampleUrl = "",
            jpegUrl = "jpeg",
            fileUrl = "original",
        ).toPost()

        assertEquals("preview", post.urls.preview)
        assertEquals("jpeg", post.imageUrl(ImageQuality.SAMPLE))
        assertEquals("original", post.imageUrl(ImageQuality.ORIGINAL))
    }

    @Test
    fun `video extensions are detected`() {
        assertTrue(postWithExt("mp4").needsVideoPlayer)
        assertTrue(postWithExt("webm").needsVideoPlayer)
        assertTrue(postWithExt("gif").isAnimatedImage)
        assertTrue(postWithExt("mp4").isVideo)
    }

    private fun postWithExt(ext: String) = PostDto(id = 1, fileExt = ext).toPost()
}
