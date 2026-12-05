package app.yandemobile.client.core.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET

/** The slice of the GitHub Releases API this app needs. */
@Serializable
data class GithubRelease(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("body") val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("prerelease") val prerelease: Boolean = false,
    @SerialName("draft") val draft: Boolean = false,
    val assets: List<GithubAsset> = emptyList(),
)

@Serializable
data class GithubAsset(
    @SerialName("name") val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0,
)

interface UpdateApi {

    /**
     * Recent releases for the project.
     *
     * A list rather than `releases/latest` because that endpoint excludes prereleases and
     * 404s on repositories that have only ever published them. Drafts and prereleases are
     * filtered in code.
     */
    @GET(ENDPOINT)
    suspend fun getReleases(): List<GithubRelease>

    companion object {
        /**
         * Where release metadata is read from.
         *
         * The repository must stay public: the updater calls the anonymous GitHub API with
         * no token, and a private repository answers 404 to that request, which the user
         * sees as "未找到发布源".
         */
        const val OWNER = "lhh05895-netizen"
        const val REPO = "yande-mobile"
        const val ENDPOINT = "repos/$OWNER/$REPO/releases"

        /** Asset name filter, so a stray `.zip` in a release is not offered as an update. */
        const val APK_SUFFIX = ".apk"

        /** Releases are public metadata, so no session is involved. */
        const val GITHUB_ACCEPT = "application/vnd.github+json"
    }
}
