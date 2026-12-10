package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Pool
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.RankingKey
import app.yandemobile.client.core.model.RankingPeriod
import app.yandemobile.client.core.model.RelatedTag
import app.yandemobile.client.core.model.Tag
import app.yandemobile.client.core.model.WikiPage
import app.yandemobile.client.core.network.ConnectionWarmer
import app.yandemobile.client.core.network.YandeApiService
import app.yandemobile.client.core.util.Mappers.toPool
import app.yandemobile.client.core.util.Mappers.toPosts
import app.yandemobile.client.core.util.Mappers.toRelatedTags
import app.yandemobile.client.core.util.Mappers.toTag
import app.yandemobile.client.core.util.Mappers.toWikiPage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Reads from yande.re and hands the UI plain domain objects.
 *
 * There is no caching layer yet; that arrives with the local-first model in a later stage.
 * Everything is dispatched off the main thread because Retrofit's suspend adapter resumes
 * on the caller's dispatcher.
 */
class PostRepository(
    private val api: YandeApiService,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /**
     * Optional: opens the image host's TLS connection before the grid asks for pictures.
     *
     * Nullable rather than required so plain JVM tests can construct this class without a
     * network stack. The cost of a missing warmer is only that the first image pays the
     * handshake, which is the behaviour that existed before it was added.
     */
    private val warmer: ConnectionWarmer? = null,
) {

    /**
     * Last known total page count per tag expression.
     *
     * The pager needs a total to render "3 / 125", and the only way to get one is an
     * extra request per expression. A gallery reloads its first page on every filter or
     * content-filter change, so probing unconditionally would double the request count of
     * ordinary browsing. Caching by expression keeps that to one probe per distinct search
     * for the lifetime of the process; a stale total is harmless because it only bounds
     * the jump target, and the pager clamps and re-checks on every load.
     */
    private val totalPageCache = ConcurrentHashMap<String, Int>()

    suspend fun getPosts(
        tags: String? = null,
        page: Int = 1,
        limit: Int = YandeApiService.DEFAULT_PAGE_SIZE,
        /**
         * The rendition the grid will ask for. Only used to pick which host to warm.
         *
         * Required, not defaulted, because the two renditions live on *different* hosts:
         * `preview` is served from `assets.yande.re`, while `sample`/`jpeg`/`original` come
         * from `files.yande.re`. Warming the wrong one opens a connection nothing will use,
         * which is exactly the mistake this parameter exists to prevent.
         */
        quality: ImageQuality = ImageQuality.SAMPLE,
    ): Result<List<Post>> = runCatching {
        withContext(ioDispatcher) {
            api.getPosts(tags = tags?.takeIf { it.isNotBlank() }, limit = limit, page = page)
                .toPosts()
                .filter { it.urls.preview.isNotBlank() }
                .also { warmImageHost(it, quality) }
        }
    }

    /**
     * Starts warming the image host the moment a list arrives, for every screen at once.
     *
     * Deliberately here rather than in the gallery, the ranking and favourites separately:
     * all three call this method, the image host is the same for all of them, and the
     * connection pool is process-wide. One call site therefore covers every screen that
     * displays pictures, including the ones that fetch through a different endpoint.
     *
     * Safe to call on every load: the warmer is single-flight and throttled internally, and
     * it returns without doing anything when a connection is already warm.
     */
    private fun warmImageHost(posts: List<Post>, quality: ImageQuality) {
        // The URL the grid will actually load, not `preview` - see [quality].
        val sample = posts.firstOrNull()?.imageUrl(quality)?.takeIf { it.isNotBlank() } ?: return
        val host = runCatching { java.net.URI(sample).host }.getOrNull() ?: return
        warmer?.warm(host, sample)
    }

    /**
     * One page of the site's own popular list for the given calendar period.
     *
     * Routed by [RankingKey.period] because the three periods are separate endpoints, not
     * one endpoint with a `period` parameter.
     */
    suspend fun getPopular(
        key: RankingKey,
        page: Int = 1,
        limit: Int = YandeApiService.POPULAR_PAGE_SIZE,
        /** The rendition the ranking grid will load; see [getPosts]. */
        quality: ImageQuality = ImageQuality.SAMPLE,
    ): Result<List<Post>> = runCatching {
        withContext(ioDispatcher) {
            val dtos = when (key.period) {
                RankingPeriod.DAY -> api.getPopularByDay(
                    year = key.year,
                    month = key.month,
                    day = key.day,
                    limit = limit,
                    page = page,
                )

                RankingPeriod.WEEK -> api.getPopularByWeek(
                    year = key.year,
                    month = key.month,
                    day = key.day,
                    limit = limit,
                    page = page,
                )

                RankingPeriod.MONTH -> api.getPopularByMonth(
                    year = key.year,
                    month = key.month,
                    limit = limit,
                    page = page,
                )
            }
            dtos.toPosts()
                .filter { it.urls.preview.isNotBlank() }
                .also { warmImageHost(it, quality) }
        }
    }

    /**
     * Total number of pages the server would return for [tags].
     *
     * Reads `X-Total-Count` from a `limit=1` probe and divides it by the page size the
     * gallery actually requests, rounding **up** so a partial final page counts as a page:
     * 41 posts at 40 per page is two pages, the second holding one entry.
     *
     * 
     * Returns `null` - never a made-up number - when the header is missing, unparseable, or
     * the request fails. Moebooru normally always sends it, but a proxy or a future server
     * change could drop it, and a fabricated total would make the pager offer jumps that
     * land on an empty page. `null` degrades the pager to showing the current page only.
     *
     * @param extraTags narrower server-side filters layered on top of [tags], such as a
     *   rating or a content blacklist (`-rating:questionable`). They have to be part of the
     *   probe for the count to describe the same list the grid is showing: a count taken
     *   without them is a count of a different search, and the pager would print a
     *   denominator larger than the pages the grid can actually reach.
     */
    suspend fun getTotalPages(
        tags: String?,
        pageSize: Int = YandeApiService.DEFAULT_PAGE_SIZE,
        forceRefresh: Boolean = false,
        extraTags: List<String> = emptyList(),
    ): Result<Int?> {
        // The extra tags are part of the cache key, otherwise the unrestricted probe's
        // answer would be served for a restricted search (or the other way round).
        val probeTags = (listOfNotNull(tags?.takeIf { it.isNotBlank() }) + extraTags)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .takeIf { it.isNotEmpty() }
        val key = probeTags.orEmpty()
        if (!forceRefresh) {
            totalPageCache[key]?.let { return Result.success(it) }
        }

        return runCatching {
            withContext(ioDispatcher) {
                val response = api.getPostCountProbe(tags = probeTags, limit = 1)
                val total = response.headers()[TOTAL_COUNT_HEADER]?.trim()?.toLongOrNull()
                    ?: return@withContext null

                // Long maths because the count is a long and pageSize an Int; a count near
                // Int.MAX_VALUE would silently overflow an Int multiplication.
                val pages = ((total + pageSize - 1) / pageSize).toInt().coerceAtLeast(1)
                totalPageCache[key] = pages
                pages
            }
        }
    }

    suspend fun getTags(
        page: Int = 1,
        order: String = "count",
        namePattern: String? = null,
        /** Substring match on the tag name; this is what autocomplete should use. */
        name: String? = null,
        limit: Int = YandeApiService.DEFAULT_PAGE_SIZE,
    ): Result<List<Tag>> = runCatching {
        withContext(ioDispatcher) {
            api.getTags(
                page = page,
                order = order,
                namePattern = namePattern,
                name = name,
                limit = limit,
            ).map { it.toTag() }
        }
    }

    suspend fun getRelatedTags(tags: String, type: String = "general"): Result<List<RelatedTag>> =
        runCatching {
            withContext(ioDispatcher) { api.getRelatedTags(tags, type).toRelatedTags() }
        }

    suspend fun getPools(query: String? = null, page: Int = 1): Result<List<Pool>> =
        runCatching {
            withContext(ioDispatcher) {
                api.getPools(query = query?.takeIf { it.isNotBlank() }, page = page)
                    .map { it.toPool() }
            }
        }

    suspend fun getPool(id: Long, page: Int = 1): Result<Pool> = runCatching {
        withContext(ioDispatcher) { api.getPool(id, page).toPool() }
    }

    suspend fun getWiki(query: String): Result<List<WikiPage>> = runCatching {
        withContext(ioDispatcher) { api.getWikis(query).map { it.toWikiPage() } }
    }

    private companion object {
        /**
         * Moebooru's result count header.
         *
         * Not part of any documented API contract, but it is what the site's own
         * JavaScript pager reads, and it is the only place the total is exposed.
         */
        const val TOTAL_COUNT_HEADER = "X-Total-Count"
    }
}
