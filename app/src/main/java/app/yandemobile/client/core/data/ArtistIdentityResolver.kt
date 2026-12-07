package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.Tag
import app.yandemobile.client.core.model.TagCategory

/**
 * Works out which of a post's tags name the person who drew it.
 *
 * **Why this is not just `post.author`.** The API's `author` field is the *uploader* - the
 * account that posted the image to the site - not the artist. Treating it as the artist is
 * the single most likely way for this feature to go wrong, and it would go wrong silently:
 * a wrong name that looks plausible, saved into the user's collection, and used later as a
 * search query that returns somebody else's work.
 *
 * **Why a lookup is needed at all.** `/post.json` reports tags as one space-separated
 * string with no categories. The only authoritative source for "is this tag an artist tag"
 * is `/tag.json`, whose `type` field is 1 for artists. So the answer is always a lookup,
 * never a guess from the tag's shape or position.
 *
 * **Why resolution is bounded.** A post can carry forty tags, and a lookup per tag would be
 * forty requests per image - straight into Moebooru's `421 User Throttled`. Three layers
 * keep that from happening:
 *
 *  1. [TagCategoryCache] answers anything already seen. Common artist tags are added to it by
 *     ordinary browsing, so most posts resolve without a request at all.
 *  2. Tags the caller has *already* classified (the detail screen classifies the first
 *     dozen for its tag panel) are used as-is.
 *  3. Only if neither found anything is the rest of the tag list swept, once, with results
 *     cached - so following one artist does not cost a sweep for the next image by them.
 *
 * A post genuinely tagged `tagme` or with no artist tag yields an empty list. That is a
 * correct answer, not a failure: the caller hides its affordance rather than inventing one.
 *
 * The lookup itself is injected as [lookupTag] rather than taking a `PostRepository`, so the
 * decision rules can be tested exhaustively without a network or a mocking library - both of
 * which this project deliberately does not have.
 */
class ArtistIdentityResolver(
    private val lookupTag: suspend (String) -> Tag?,
) {

    /** Production wiring: ask the real repository. */
    constructor(repository: PostRepository) : this(
        lookupTag = { name ->
            repository.getTags(name = name, limit = LOOKUP_LIMIT)
                .getOrNull()
                ?.firstOrNull { it.name.equals(name, ignoreCase = true) }
        },
    )

    /**
     * The artist tags on [post], per the rules above.
     *
     * @param alreadyClassified categories the caller has already resolved, keyed by tag.
     *   Passed in so the detail screen's existing lookups are reused instead of repeated.
     * @param allowFullSweep whether step 3 may run. The detail screen passes true; callers
     *   that merely want a cheap answer (a card, a preview) can pass false and accept an
     *   empty result rather than pay for requests.
     */
    suspend fun resolve(
        post: Post,
        alreadyClassified: Map<String, TagCategory> = emptyMap(),
        allowFullSweep: Boolean = true,
    ): List<String> {
        if (post.tags.isEmpty()) return emptyList()

        // Layer 1 + 2: whatever is already known, from the caller or the shared cache.
        val known = post.tags.filter { tag ->
            val category = alreadyClassified[tag] ?: TagCategoryCache.get(tag)
            category == TagCategory.ARTIST
        }
        if (known.isNotEmpty()) return known

        // Layer 3: one sweep over the rest. Ordered so the result is stable across calls,
        // since the server's tag order is alphabetical and `filter` preserves it.
        if (!allowFullSweep) return emptyList()
        val unknown = post.tags.filter { tag ->
            val category = alreadyClassified[tag] ?: TagCategoryCache.get(tag)
            // A tag the cache knows is *not* an artist needs no second look; only genuinely
            // unasked tags are worth a request.
            category == null
        }
        return sweep(unknown)
    }

    /**
     * Asks about each of [tags] and returns the artist ones.
     *
     * Sequential rather than a fan-out. This runs at most once per post and only when a
     * post's artist is genuinely unknown; a dozen concurrent lookups is exactly the shape
     * of traffic that gets a client throttled, and the caller is already willing to wait
     * for the answer. Results go through [TagCategoryCache], so the cost is paid once per
     * distinct tag for the life of the process.
     */
    private suspend fun sweep(tags: List<String>): List<String> {
        if (tags.isEmpty()) return emptyList()
        val artists = mutableListOf<String>()
        for (tag in tags) {
            if (!TagCategoryCache.isLookupCandidate(tag)) continue
            val found = lookupTag(tag)
            // A tag the server does not know is recorded as UNKNOWN so it is not asked
            // about again - absence from the cache means "not asked yet", which is a
            // different state.
            TagCategoryCache.put(tag, found?.type ?: TagCategory.UNKNOWN)
            if (found?.type == TagCategory.ARTIST) artists += found.name
        }
        return artists
    }

    private companion object {
        /**
         * Slack on the exact-match query, matching the detail screen's own lookup. One row
         * is the expected answer; a few more allows for the server returning a near-miss
         * alongside it without turning the call into a search.
         */
        const val LOOKUP_LIMIT = 5
    }
}
