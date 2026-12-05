package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.Pool
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.RankingKey
import app.yandemobile.client.core.model.RankingPeriod
import app.yandemobile.client.core.model.RelatedTag
import app.yandemobile.client.core.model.Tag
import app.yandemobile.client.core.model.WikiPage
import app.yandemobile.client.core.network.YandeApiService
import app.yandemobile.client.core.util.Mappers.toPool
import app.yandemobile.client.core.util.Mappers.toPosts
import app.yandemobile.client.core.util.Mappers.toRelatedTags
import app.yandemobile.client.core.util.Mappers.toTag
import app.yandemobile.client.core.util.Mappers.toWikiPage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
) {

    suspend fun getPosts(
        tags: String? = null,
        page: Int = 1,
        limit: Int = YandeApiService.DEFAULT_PAGE_SIZE,
    ): Result<List<Post>> = runCatching {
        withContext(ioDispatcher) {
            api.getPosts(tags = tags?.takeIf { it.isNotBlank() }, limit = limit, page = page)
                .toPosts()
                .filter { it.urls.preview.isNotBlank() }
        }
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
            dtos.toPosts().filter { it.urls.preview.isNotBlank() }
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
}
