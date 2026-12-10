package app.yandemobile.client.core.network

import app.yandemobile.client.BuildConfig
import app.yandemobile.client.core.update.UpdateApi
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Builds the Retrofit stack. Kept free of Android-specific types so it can be reused by
 * plain JVM unit tests.
 */
object YandeNetworkModule {

    /**
     * yande.re rejects requests that carry the OkHttp default user agent, and it throttles
     * aggressive clients. Identify the app and give timeouts that tolerate a slow image board.
     */
    const val USER_AGENT = "YandeApp/1.0 (Android; +https://yande.re/)"

    /** `421 User Throttled` — a non-standard code Moebooru uses for rate limiting. */
    private const val HTTP_USER_THROTTLED = 421
    private const val HTTP_TOO_MANY_REQUESTS = 429

    private const val MAX_RETRIES = 2

    /** Kept short: a dead route should fail fast and let the next address be tried. */
    private const val CONNECT_TIMEOUT_SECONDS = 10L

    /**
     * How many idle connections the pool may hold.
     *
     * Five is OkHttp's own default and is deliberately unchanged. Raising it would only
     * matter for a burst of parallel requests, which is exactly the load this app must not
     * add to a struggling VPN route - see the note on [KEEP_ALIVE_MINUTES].
     */
    private const val KEEP_ALIVE_CONNECTIONS = 5

    /**
     * How long an idle connection stays in the pool. OkHttp defaults to 5.
     *
     * Doubled because of what the per-phase timings showed on a stalling VPN route: a TLS
     * handshake cost 766-2707ms, while the same request reusing a pooled connection answered
     * in 336-511ms. Every reconnect therefore costs the user one to three seconds, and the
     * default five-minute expiry was paying that repeatedly during ordinary browsing.
     *
     * Ten minutes is a balance rather than a maximum: long enough to span a typical reading
     * session without a re-handshake, short enough that a genuinely stale route is not kept
     * alive indefinitely. [PING_INTERVAL_SECONDS] is what catches a connection that dies
     * inside that window.
     */
    private const val KEEP_ALIVE_MINUTES = 10L

    /**
     * HTTP/2 PING cadence.
     *
     * A VPN's NAT can silently drop a mapping while the socket still looks healthy to the
     * kernel, so a request written into it never gets an answer - indistinguishable from a
     * hang until `readTimeout` fires 30 seconds later. Pinging every 30s turns that into a
     * failed stream the pool can evict, so the next request dials fresh instead of waiting
     * out a timeout the user experiences as a frozen screen.
     *
     * Only applies to HTTP/2 (the negotiated protocol in every measured call); HTTP/1.1
     * ignores it, so this cannot break a fallback path.
     */
    private const val PING_INTERVAL_SECONDS = 30L

    private const val ACCEPT_HEADER = "Accept"

    /** Default for every endpoint that is not explicitly marked otherwise. */
    const val JSON_ACCEPT = "application/json"

    /**
     * For endpoints that answer with HTML rather than JSON.
     *
     * `application/json` on `/user/login` makes Moebooru reply `406 Not Acceptable`, so
     * those endpoints override the default from the interceptor above.
     */
    const val HTML_ACCEPT = "text/html,application/xhtml+xml"

    /**
     * Root of the static release feed, which the updater appends `update.json` to.
     *
     * GitHub Pages, not `api.github.com`: static hosting has no per-IP quota, so the
     * updater no longer 403s on shared carrier networks. See [UpdateApi.FEED_URL].
     */
    const val UPDATE_BASE_URL = "https://lhh05895-netizen.github.io/yande-mobile/"

    /** The updater talks to GitHub's CDN, not yande.re, so it identifies itself separately. */
    private const val UPDATE_USER_AGENT = "YandeApp-Updater/1.0"

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        isLenient = true
    }

    fun createOkHttpClient(
        enableLogging: Boolean = BuildConfig.DEBUG,
        /**
         * Session storage for the logged-in account. A plain in-memory jar is used when
         * logged out, which is byte-for-byte the previous behaviour: no cookies are ever
         * written because none are ever set.
         */
        cookieJar: CookieJar = CookieJar.NO_COOKIES,
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            // Dial IPv4 before IPv6; see Ipv4FirstDns for the failure it avoids.
            .dns(Ipv4FirstDns)
            .cookieJar(cookieJar)
            .addInterceptor { chain ->
                val original = chain.request()

                // Only JSON endpoints want `Accept: application/json`. Moebooru's HTML
                // endpoints reject a JSON-only Accept header with `406 Not Acceptable`, so
                // an endpoint that needs something else declares it with @Headers and the
                // default below steps aside.
                //
                // The app is read-only and needs no session, so every endpoint served here
                // is JSON today; the escape hatch stays because it documents the 406 trap.
                val request = original.newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .apply {
                        if (original.header(ACCEPT_HEADER) == null) {
                            header(ACCEPT_HEADER, JSON_ACCEPT)
                        }
                    }
                    .build()
                chain.proceed(request)
            }
            .addInterceptor(ThrottleRetryInterceptor(MAX_RETRIES))
            // A short connect timeout makes a dead IPv6 route fail fast so the IPv4
            // route further down the list gets a chance before the user gives up.
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            // Measured on a VPN route that stalls: TLS handshakes cost 766-2707ms while the
            // same request over a reused connection answers its first byte in 336-511ms. The
            // bottleneck is therefore paying TLS per new connection, not bandwidth, so the
            // cheapest large win is to keep connections alive longer and to notice a dead
            // one quickly.
            //
            // Keep-alive 10 minutes, not the default 5. Each avoided handshake saves the
            // 0.8-2.7s measured above, and reconnect frequency is what made a working node
            // degrade over time.
            .connectionPool(ConnectionPool(KEEP_ALIVE_CONNECTIONS, KEEP_ALIVE_MINUTES, TimeUnit.MINUTES))
            // HTTP/2 PING every 30s. A VPN's NAT can drop a mapping while the socket still
            // looks alive to the kernel, which is indistinguishable from a hang until
            // readTimeout fires 30s later. A ping turns that into a failure the pool can
            // evict, so the next request dials fresh instead of waiting out the timeout.
            .pingInterval(PING_INTERVAL_SECONDS, TimeUnit.SECONDS)

        if (enableLogging) {
            builder.addInterceptor(
                HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
            )
        }
        return builder.build()
    }

    fun createApiService(
        client: OkHttpClient = createOkHttpClient(),
        baseUrl: String = YandeApiService.BASE_URL,
    ): YandeApiService = retrofit(client, baseUrl).create(YandeApiService::class.java)

    /**
     * GitHub Releases reader used by the updater.
     *
     * Its own client rather than the shared one: GitHub is a different host, and the
     * yande.re `User-Agent`/`Accept` headers set by the interceptors above are wrong for it.
     */
    fun createUpdateService(
        baseUrl: String = UPDATE_BASE_URL,
        /**
         * Only needed by a local mock server; the real feed is a static file that needs no
         * auth. When blank - which is every release build - no [UpdateApi] request is
         * authenticated.
         */
        feedAuthToken: String = "",
    ): UpdateApi {
        val client = OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("Accept", JSON_ACCEPT)
                    .header("User-Agent", UPDATE_USER_AGENT)
                    .apply {
                        if (feedAuthToken.isNotBlank()) {
                            header("Authorization", "Bearer $feedAuthToken")
                        }
                    }
                    .build()
                chain.proceed(request)
            }
            .build()

        return retrofit(client, baseUrl).create(UpdateApi::class.java)
    }

    private fun retrofit(client: OkHttpClient, baseUrl: String): Retrofit {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
    }

    /**
     * Retries `421`/`429` with exponential backoff. The interceptor runs on OkHttp's
     * background dispatcher, so sleeping here never blocks the main thread.
     */
    private class ThrottleRetryInterceptor(private val maxRetries: Int) : okhttp3.Interceptor {
        override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
            var attempt = 0
            var response = chain.proceed(chain.request())

            while (
                attempt < maxRetries &&
                (response.code == HTTP_USER_THROTTLED || response.code == HTTP_TOO_MANY_REQUESTS)
            ) {
                response.close()
                Thread.sleep(backoffMillis(attempt))
                attempt++
                response = chain.proceed(chain.request())
            }
            return response
        }

        /** 1s, 2s, 4s ... capped at 8s. */
        private fun backoffMillis(attempt: Int): Long =
            (1000L shl attempt.coerceAtMost(3)).coerceAtMost(8000L)
    }
}
