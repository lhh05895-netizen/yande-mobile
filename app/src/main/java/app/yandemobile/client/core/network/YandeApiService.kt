package app.yandemobile.client.core.network

import app.yandemobile.client.core.network.dto.PoolDto
import app.yandemobile.client.core.network.dto.PostDto
import app.yandemobile.client.core.network.dto.TagDto
import app.yandemobile.client.core.network.dto.WikiDto
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * The read-only slice of the Moebooru API used by this app.
 *
 * Everything here is a `GET`; login-dependent write endpoints (voting, favouriting on the
 * server, uploads) are intentionally out of scope.
 *
 * Notes that matter when changing this file:
 * * `limit` is hard capped at 100 by the server.
 * * There is no `offset`; paging is `page` based and very deep pages return an empty array.
 * * `tags` is a single space separated string that also carries the search syntax
 *   (`rating:safe`, `score:>=10`, `order:score`, `-tagme`, wildcards).
 */
interface YandeApiService {

    @GET("post.json")
    suspend fun getPosts(
        @Query("tags") tags: String? = null,
        @Query("limit") limit: Int = DEFAULT_PAGE_SIZE,
        @Query("page") page: Int = 1,
    ): List<PostDto>

    /**
     * Same endpoint as [getPosts], but returns the raw [Response] so the caller can read
     * the `X-Total-Count` header.
     *
     * yande.re (Moebooru) never puts the result count in the body - `/post.json` is a bare
     * JSON array - so this header is the only way to learn the total. The pager asks for a
     * single row and ignores the body entirely: the point is the header, and `limit=1`
     * makes that probe as cheap as the API allows.
     *
     * A separate method rather than a return-type change on [getPosts], because wrapping
     * every list call in a [Response] would push header handling into every caller for the
     * benefit of one.
     */
    @GET("post.json")
    suspend fun getPostCountProbe(
        @Query("tags") tags: String? = null,
        @Query("limit") limit: Int = 1,
        @Query("page") page: Int = 1,
    ): Response<List<PostDto>>

    /**
     * The site's own "popular" lists.
     *
     * These are a different thing from sorting `/post.json` by score: the server computes
     * them per calendar period, so `day=3&month=12&year=2026` returns what was popular on
     * that specific day. A rolling `date:>=` window cannot reproduce a past period.
     *
     * Omitting the date parameters yields the current period.
     */
    @GET("post/popular_by_day.json")
    suspend fun getPopularByDay(
        @Query("year") year: Int,
        @Query("month") month: Int,
        @Query("day") day: Int,
        @Query("limit") limit: Int = POPULAR_PAGE_SIZE,
        @Query("page") page: Int = 1,
    ): List<PostDto>

    /**
     * Weekly popular list. The server anchors the week on the given date, so any date inside
     * the desired week selects it.
     */
    @GET("post/popular_by_week.json")
    suspend fun getPopularByWeek(
        @Query("year") year: Int,
        @Query("month") month: Int,
        @Query("day") day: Int,
        @Query("limit") limit: Int = POPULAR_PAGE_SIZE,
        @Query("page") page: Int = 1,
    ): List<PostDto>

    @GET("post/popular_by_month.json")
    suspend fun getPopularByMonth(
        @Query("year") year: Int,
        @Query("month") month: Int,
        @Query("limit") limit: Int = POPULAR_PAGE_SIZE,
        @Query("page") page: Int = 1,
    ): List<PostDto>

    @GET("tag.json")
    suspend fun getTags(
        @Query("limit") limit: Int = DEFAULT_PAGE_SIZE,
        @Query("page") page: Int = 1,
        /** `count`, `date` or `name`. */
        @Query("order") order: String = "count",
        @Query("name") name: String? = null,
        @Query("name_pattern") namePattern: String? = null,
    ): List<TagDto>

    /** Returns a map of related tag name to a relevance score. */
    @GET("tag/related.json")
    suspend fun getRelatedTags(
        @Query("tags") tags: String,
        /** `general`, `artist`, `copyright` or `character`. */
        @Query("type") type: String = "general",
    ): Map<String, Int>

    @GET("pool.json")
    suspend fun getPools(
        @Query("query") query: String? = null,
        @Query("page") page: Int = 1,
    ): List<PoolDto>

    @GET("pool/show.json")
    suspend fun getPool(
        @Query("id") id: Long,
        @Query("page") page: Int = 1,
    ): PoolDto

    @GET("wiki.json")
    suspend fun getWikis(
        @Query("query") query: String,
        @Query("limit") limit: Int = DEFAULT_PAGE_SIZE,
        @Query("page") page: Int = 1,
    ): List<WikiDto>

    companion object {
        const val BASE_URL = "https://yande.re/"

        /**
         * Server-side maximum per request.
         *
         * Kept as documentation of the hard ceiling rather than as the size actually used;
         * [DEFAULT_PAGE_SIZE] explains why the app asks for less.
         */
        const val PAGE_SIZE_MAX = 100

        /**
         * Rows per request.
         *
         * Chosen for frame rate, not for reach. Paging is `page`-indexed and the server
         * stops returning rows past a depth limit, so a bigger page does reach further -
         * but every fetched row is also decoded and laid out, and 60 at once produced
         * visible hitches when a page was appended mid-scroll. 40 was smooth.
         *
         * The depth this gives up is real but small: page size 40 still reaches several
         * thousand posts, which is far past what anyone scrolls in a session.
         */
        const val DEFAULT_PAGE_SIZE = 40

        /** The popular endpoints return at most 40 rows per page. */
        const val POPULAR_PAGE_SIZE = 40
    }
}
