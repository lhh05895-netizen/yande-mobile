package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.ImageUrls
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.Rating
import app.yandemobile.client.core.model.Tag
import app.yandemobile.client.core.model.TagCategory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The rules that keep this feature from following the wrong person.
 *
 * `ArtistIdentityResolver` is the only place that decides "who drew this", so its failure
 * modes are the ones that matter: labelling an uploader as an artist, or inventing an
 * artist for a post that has none. Both are covered below, along with the bounded-lookup
 * behaviour that keeps a post with forty tags from becoming forty requests.
 */
class ArtistIdentityResolverTest {

    /** Tag name to category, as `/tag.json` would report it. */
    private lateinit var serverTags: MutableMap<String, TagCategory>

    /** Every tag name the resolver actually asked the server about. */
    private lateinit var requested: MutableList<String>

    private lateinit var resolver: ArtistIdentityResolver

    @Before
    fun setUp() {
        // The cache is process-wide, so a test that leaves entries behind would silently
        // pass a later one. Clearing it is the difference between testing the resolver and
        // testing the previous test's leftovers.
        TagCategoryCache.clear()
        serverTags = mutableMapOf()
        requested = mutableListOf()
        resolver = ArtistIdentityResolver(
            lookupTag = { name ->
                requested += name
                serverTags[name]?.let { category ->
                    Tag(id = 1, name = name, count = 10, type = category, ambiguous = false)
                }
            }
        )
    }

    @Test
    fun `an artist tag is resolved as the artist`() = runTest {
        serverTags["wlop"] = TagCategory.ARTIST

        val artists = resolver.resolve(postWith(tags = listOf("original", "wlop", "1girl")))

        assertEquals(listOf("wlop"), artists)
    }

    @Test
    fun `the uploader field is never used as the artist`() = runTest {
        // The post's `author` says "some_uploader" while the real artist tag is elsewhere.
        // Treating the uploader as the artist is the failure this test exists to prevent,
        // and it would be invisible without an assertion like this one.
        serverTags["wlop"] = TagCategory.ARTIST

        val artists = resolver.resolve(
            postWith(tags = listOf("original", "wlop"), author = "some_uploader")
        )

        assertEquals(listOf("wlop"), artists)
        assertTrue(
            "the uploader must never appear as an artist",
            artists.none { it == "some_uploader" },
        )
    }

    @Test
    fun `a post with only general tags yields no artist`() = runTest {
        // `author` is set, and it would be very easy to fall back to it here. Not falling
        // back is the point: the caller hides its affordance rather than offering to follow
        // somebody who may not be the artist at all.
        listOf("original", "1girl", "blue_eyes").forEach {
            serverTags[it] = TagCategory.GENERAL
        }

        val artists = resolver.resolve(
            postWith(tags = listOf("original", "1girl", "blue_eyes"), author = "uploader")
        )

        assertEquals(emptyList<String>(), artists)
    }

    @Test
    fun `a tag the server does not know is not an artist`() = runTest {
        // Absent from `serverTags` means `/tag.json` returned nothing for it. Unknown is a
        // real answer and must not be treated as "artist".
        val artists = resolver.resolve(postWith(tags = listOf("nonexistent_tag")))

        assertEquals(emptyList<String>(), artists)
    }

    @Test
    fun `an artist tag beyond the first twelve is still found`() = runTest {
        // yande.re returns tags alphabetically, so an artist tag is frequently outside the
        // dozen the detail screen classifies for its tag panel. Missing this case would
        // silently hide the follow button on a large share of posts.
        val filler = (1..20).map { "general_tag_$it" }
        filler.forEach { serverTags[it] = TagCategory.GENERAL }
        serverTags["zzz_artist"] = TagCategory.ARTIST

        val artists = resolver.resolve(postWith(tags = filler + "zzz_artist"))

        assertEquals(listOf("zzz_artist"), artists)
    }

    @Test
    fun `categories the caller already resolved are reused without a request`() = runTest {
        val artists = resolver.resolve(
            post = postWith(tags = listOf("original", "wlop")),
            alreadyClassified = mapOf(
                "original" to TagCategory.GENERAL,
                "wlop" to TagCategory.ARTIST,
            ),
        )

        assertEquals(listOf("wlop"), artists)
        assertTrue(
            "a tag the caller already classified must not be looked up again; asked: $requested",
            requested.isEmpty(),
        )
    }

    @Test
    fun `a cached answer is reused instead of asking again`() = runTest {
        serverTags["wlop"] = TagCategory.ARTIST
        val post = postWith(tags = listOf("original", "wlop"))

        resolver.resolve(post)
        val askedFirstTime = requested.size
        requested.clear()
        resolver.resolve(post)

        assertTrue("the first resolve should have asked", askedFirstTime > 0)
        assertTrue(
            "the second resolve must come from cache, asked: $requested",
            requested.isEmpty(),
        )
    }

    @Test
    fun `a known-general tag is not re-queried`() = runTest {
        // The sweep only chases tags it has never seen. Re-asking about `original` on every
        // post would multiply traffic by the size of the general tag vocabulary.
        serverTags["original"] = TagCategory.GENERAL
        resolver.resolve(postWith(tags = listOf("original")))
        requested.clear()

        resolver.resolve(postWith(tags = listOf("original")))

        assertTrue(
            "a cached general tag must not be re-queried; asked: $requested",
            requested.isEmpty(),
        )
    }

    @Test
    fun `the full sweep can be declined`() = runTest {
        // Callers that only want a cheap answer pass allowFullSweep = false and accept an
        // empty result rather than paying for requests.
        serverTags["wlop"] = TagCategory.ARTIST

        val artists = resolver.resolve(
            post = postWith(tags = listOf("original", "wlop")),
            allowFullSweep = false,
        )

        assertEquals(emptyList<String>(), artists)
        assertTrue(
            "no request may be made without the sweep; asked: $requested",
            requested.isEmpty(),
        )
    }

    @Test
    fun `a post with no tags resolves to nothing without asking`() = runTest {
        val artists = resolver.resolve(postWith(tags = emptyList()))

        assertEquals(emptyList<String>(), artists)
        assertTrue(requested.isEmpty())
    }

    @Test
    fun `multiple artists are all returned`() = runTest {
        // A collaboration post carries more than one artist tag; the UI offers a choice
        // rather than picking one.
        serverTags["artist_a"] = TagCategory.ARTIST
        serverTags["artist_b"] = TagCategory.ARTIST

        val artists = resolver.resolve(postWith(tags = listOf("artist_a", "artist_b", "original")))

        assertEquals(listOf("artist_a", "artist_b"), artists)
    }

    @Test
    fun `a blank tag is skipped without asking`() = runTest {
        val artists = resolver.resolve(postWith(tags = listOf("", "  ")))

        assertEquals(emptyList<String>(), artists)
        assertTrue("blank tags must not be sent to the server; asked: $requested", requested.isEmpty())
    }

    // --- Fixtures -----------------------------------------------------------

    private fun postWith(
        tags: List<String>,
        author: String = "",
    ) = Post(
        id = 1,
        tags = tags,
        rating = Rating.SAFE,
        score = 0,
        width = 100,
        height = 100,
        fileSize = 0,
        fileExtension = "jpg",
        source = null,
        md5 = "",
        author = author,
        createdAt = 0,
        hasChildren = false,
        parentId = null,
        urls = ImageUrls("", "", "", ""),
    )
}
