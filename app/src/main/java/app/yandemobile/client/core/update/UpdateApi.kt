package app.yandemobile.client.core.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET

/**
 * The release feed, served as a plain static JSON file.
 *
 * Deliberately *not* the GitHub REST API. Anonymous calls to `api.github.com` are capped at
 * 60 requests per hour **per IP address**, and a phone on a carrier network shares that
 * budget with every other app behind the same NAT, so the updater routinely answered 403
 * and told the user to "try again in 23 minutes". A static file has no quota at all, needs
 * no token (which would have shipped inside the APK and been extracted anyway), and cannot
 * rate-limit a user no matter how often they tap check.
 *
 * The file lives on GitHub Pages and is published by [UpdateFeedSample] below.
 */
@Serializable
data class ReleaseFeed(
    /** Newest published version, e.g. `"1.0.2"`. A leading `v` is tolerated. */
    val version: String = "",

    /** Release notes, shown in the update sheet. Falls back to [version] when blank. */
    val notes: String = "",

    /** Direct link to the universal APK. Required. */
    @SerialName("apkUrl") val apkUrl: String = "",

    /** APK size in bytes, used for the download progress bar. `0` when unknown. */
    @SerialName("apkSize") val apkSize: Long = 0,
)

interface UpdateApi {

    /**
     * Reads the static feed.
     *
     * Single-object `GET` rather than a list: the file describes exactly one current
     * release, so there is no draft/prerelease filtering or "pick the newest" step left to
     * get wrong. Rolling back is republishing an older version into the same file.
     */
    @GET(ENDPOINT)
    suspend fun getFeed(): ReleaseFeed

    companion object {
        /**
         * Where the feed lives.
         *
         * GitHub Pages serves this from the `gh-pages` branch of the same repository. It is
         * a CDN-backed static file, so it costs nothing per request and cannot be rate
         * limited. Publishing a release means overwriting `update.json` and uploading the
         * APK next to it.
         */
        const val OWNER = "lhh05895-netizen"
        const val REPO = "yande-mobile"
        const val FEED_URL = "https://$OWNER.github.io/$REPO/update.json"

        /** Relative to [YandeNetworkModule.UPDATE_BASE_URL] leading slash. */
        const val ENDPOINT = "update.json"

        /** Asset name filter, so a stray `.zip` is not offered as an update. */
        const val APK_SUFFIX = ".apk"
    }
}

/**
 * Copy-paste starting point for `update.json`.
 *
 * Kept in the source tree because the feed is hand-published: when a release ships, this
 * object is what gets edited and uploaded, and having it here means the exact field names
 * are never guessed from memory. Not referenced at runtime.
 */
internal object UpdateFeedSample {
    const val JSON = """
{
  "version": "1.0.2",
  "notes": "本次更新优化了一些内容。",
  "apkUrl": "https://github.com/lhh05895-netizen/yande-mobile/releases/download/v1.0.2/yande-mobile-1.0.2.apk",
  "apkSize": 3284955
}
"""
}
