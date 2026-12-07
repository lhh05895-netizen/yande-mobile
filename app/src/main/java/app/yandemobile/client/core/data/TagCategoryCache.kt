package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.TagCategory
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-lifetime memory of "what kind of tag is this".
 *
 * `/post.json` reports tags as a bare space-separated string, so the category of a tag is
 * *not* part of a post - the only way to learn it is to ask `/tag.json` one name at a time.
 * Doing that on every page swipe would mean a dozen requests per image and would run the
 * app straight into Moebooru's `421 User Throttled`, so the answers are remembered for as
 * long as the process lives.
 *
 * Deliberately not persisted to Room: the mapping is a property of the server's tag
 * database, not of the user's data. A stale row would be a permanent wrong colour, while a
 * process-scoped cache simply gets refilled after a restart. It also keeps this change off
 * the migration path entirely.
 *
 * Bounded, because a long browsing session can easily touch tens of thousands of distinct
 * tags (`1girl`, `long_hair`, `blue_eyes` ...) and an unbounded map is a slow leak. `null`
 * entries are cached too - a tag the server does not know must not be re-asked on every
 * swipe.
 */
object TagCategoryCache {

    /**
     * Upper bound on remembered tags.
     *
     * Sized against the working set rather than the whole tag database: the general tags
     * that dominate browsing are a small, heavily repeated set, so a few thousand entries
     * already cover almost every hit. Anything beyond it is dropped wholesale rather than
     * evicted one by one - keeping this O(1) is worth more than a perfect hit rate, and
     * refilling from the server is cheap.
     */
    private const val MAX_ENTRIES = 4_000

    /**
     * Cached category per tag name.
     *
     * [TagCategory.UNKNOWN] is a real answer here: it means the server was asked and either
     * did not know the tag or reported a type the app does not map. Absence from this map
     * is what "not asked yet" looks like.
     */
    private val cache = ConcurrentHashMap<String, TagCategory>()

    /** The known category for [tag], or `null` when it has never been looked up. */
    fun get(tag: String): TagCategory? = cache[tag]

    /** Records an answer; [TagCategory.UNKNOWN] is stored like any other. */
    fun put(tag: String, category: TagCategory) {
        if (cache.size >= MAX_ENTRIES) cache.clear()
        cache[tag] = category
    }

    /**
     * Whether [tag] is worth asking the server about.
     *
     * Only blank names are rejected. An earlier version also skipped anything containing
     * `:` on the theory that a colon marked a search operator such as `rating:safe` - which
     * is wrong, and was silently dropping exactly the tags this feature exists to label:
     * yande.re's character and copyright tags routinely carry one, e.g.
     * `chaos_(punishing:_gray_raven)` and `punishing:_gray_raven`.
     *
     * The operators themselves need no guard here anyway: `Mappers.parseTags` already strips
     * `rating:` / `vote:` and friends before a [app.yandemobile.client.core.model.Post] is
     * built, so they never reach this cache.
     */
    fun isLookupCandidate(tag: String): Boolean = tag.isNotBlank()

    /** Test hook: forgets everything. Not used by production code. */
    fun clear() = cache.clear()
}
