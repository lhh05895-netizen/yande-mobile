package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.Post
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps each gallery's loaded posts in memory so the detail pager can swipe through them
 * without re-fetching, and so returning from a tag gallery restores what was there.
 *
 * State is keyed by gallery identity (the tag expression, or [FRONT_PAGE_KEY] for the
 * unfiltered feed). A single global slot would be wrong: opening a tag gallery from the
 * front page would overwrite the front page's list, and coming back would show the wrong
 * images behind the same scroll offset.
 *
 * Passing the whole list through a navigation argument would also be wrong - route
 * arguments are small primitives and would end up in the back stack Bundle - so routes
 * carry only the gallery key plus an index into whatever this session holds.
 *
 * This is intentionally not a disk cache: it is lost on process death, and the gallery
 * falls back to fetching page 1 in that case.
 */
class GallerySession {

    private val _galleries = MutableStateFlow<Map<String, List<Post>>>(emptyMap())
    val galleries: StateFlow<Map<String, List<Post>>> = _galleries.asStateFlow()

    /**
     * How many entries were dropped by the content filter, per gallery key.
     *
     * Kept beside the posts rather than recomputed, because it cannot be recomputed: the
     * filtered list no longer holds the entries that were removed. Losing it turned the
     * "N entries hidden" footer off the moment a cached view was restored - stepping to a
     * different ranking period and back made the notice vanish, which read as the filter
     * having silently changed.
     */
    private val _hiddenCounts = mutableMapOf<String, Int>()

    /** Posts of one gallery, oldest snapshot first. Empty when nothing has loaded yet. */
    fun postsOf(key: String): List<Post> = _galleries.value[key].orEmpty()

    /** How many entries the filter removed for [key]. Zero when never recorded. */
    fun hiddenOf(key: String): Int = _hiddenCounts[key] ?: 0

    fun postAt(key: String, index: Int): Post? = _galleries.value[key]?.getOrNull(index)

    fun publish(key: String, posts: List<Post>, hidden: Int = 0) {
        _galleries.value = _galleries.value + (key to posts)
        if (hidden > 0) {
            _hiddenCounts[key] = hidden
        } else {
            _hiddenCounts.remove(key)
        }
    }

    /**
     * Forgets one gallery.
     *
     * Used when a screen wants a fresh fetch from a source that is cached on purpose. The
     * ranking screen caches per period so stepping between them is free, but a ranking
     * goes stale, so an explicit refresh has to clear the entry first - otherwise the
     * loader would just read the same list back.
     */
    fun drop(key: String) {
        val current = _galleries.value
        _hiddenCounts.remove(key)
        if (!current.containsKey(key)) return
        _galleries.value = current - key
    }

    /**
     * Drops galleries no longer referenced by the back stack.
     *
     * Without this, every tag the user ever visited would keep up to a few hundred posts
     * (and their image URLs) alive for the whole process lifetime.
     */
    fun retainOnly(keys: Set<String>) {
        val current = _galleries.value
        val pruned = current.filterKeys { it in keys || it == FRONT_PAGE_KEY }
        if (pruned.size != current.size) {
            _galleries.value = pruned
        }
    }

    companion object {
        /** Key for the unfiltered front page. */
        const val FRONT_PAGE_KEY = ""
    }
}
