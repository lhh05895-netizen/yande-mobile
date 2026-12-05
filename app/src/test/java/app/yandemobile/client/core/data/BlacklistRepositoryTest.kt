package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.ImageUrls
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.Rating
import org.junit.Assert.assertEquals
import org.junit.Test

class BlacklistRepositoryTest {

    @Test
    fun `negative expression prefixes every tag`() {
        assertEquals("-guro -scat", BlacklistRepository.negativeExpression(listOf("guro", "scat")))
    }

    @Test
    fun `empty blacklist produces no expression`() {
        // Callers concatenate unconditionally, so an empty list must yield an empty string
        // rather than a stray space.
        assertEquals("", BlacklistRepository.negativeExpression(emptyList()))
    }

    @Test
    fun `posts carrying a blocked tag are dropped`() {
        val posts = listOf(
            postWith(id = 1, tags = listOf("guro", "original")),
            postWith(id = 2, tags = listOf("original")),
            postWith(id = 3, tags = listOf("scat")),
        )

        val kept = BlacklistRepository.applyTo(posts, listOf("guro", "scat"))

        assertEquals(listOf(2L), kept.map { it.id })
    }

    @Test
    fun `an empty blacklist leaves the list untouched`() {
        val posts = listOf(postWith(1, listOf("guro")), postWith(2, emptyList()))

        val kept = BlacklistRepository.applyTo(posts, emptyList())

        // Same instance: no filtering happened at all.
        assertEquals(posts, kept)
    }

    @Test
    fun `a post with no tags survives any blacklist`() {
        val posts = listOf(postWith(1, emptyList()))

        assertEquals(posts, BlacklistRepository.applyTo(posts, listOf("guro")))
    }

    @Test
    fun `matching is exact, not substring`() {
        // Blocking "guro" must not also hide "guro_style" or "not_guro"; a substring match
        // would silently over-block tags the user never asked to hide.
        val posts = listOf(
            postWith(1, listOf("guro_style")),
            postWith(2, listOf("not_guro")),
        )

        val kept = BlacklistRepository.applyTo(posts, listOf("guro"))

        assertEquals(listOf(1L, 2L), kept.map { it.id })
    }

    private fun postWith(id: Long, tags: List<String>) = Post(
        id = id,
        tags = tags,
        rating = Rating.SAFE,
        score = 0,
        width = 100,
        height = 100,
        fileSize = 0,
        fileExtension = "jpg",
        source = null,
        md5 = "",
        author = "",
        createdAt = 0,
        hasChildren = false,
        parentId = null,
        urls = ImageUrls("", "", "", ""),
    )
}
