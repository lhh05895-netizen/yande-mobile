package app.yandemobile.client.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.yandemobile.client.BuildConfig
import app.yandemobile.client.core.database.DatabaseBackup
import app.yandemobile.client.core.network.ApiErrors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException
import java.io.File

/** Result of asking the server whether a newer build exists. */
sealed interface UpdateCheck {
    data class Available(val release: AvailableRelease) : UpdateCheck
    data object UpToDate : UpdateCheck
    data class Failure(val message: String) : UpdateCheck
}

data class AvailableRelease(
    val version: String,
    val notes: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

/** Progress of the in-app APK download. */
sealed interface UpdateDownload {
    data object Idle : UpdateDownload
    data class Running(val percent: Int) : UpdateDownload
    data class Ready(val file: File) : UpdateDownload
    data class Failed(val message: String) : UpdateDownload
}

/**
 * Checks for, downloads and installs a newer APK.
 *
 * ## Install flow
 *
 * Downloading is ordinary OkHttp work. Installing is not: Android will only launch a
 * package installer for an APK that is exposed through a `FileProvider` content URI, and
 * only if the user has granted this app the "install unknown apps" permission. Both steps
 * are surfaced rather than hidden:
 *
 * * [canRequestInstall] tells the UI whether to open the system settings screen instead of
 *   attempting an install that would silently do nothing.
 * * [install] returns a result so the caller can explain a refusal.
 *
 * The APK is written to app-private `cacheDir`, which keeps it out of reach of any other
 * app; `FileProvider` grants the installer read access to exactly that one URI.
 */
class UpdateManager(
    private val context: Context,
    private val api: UpdateApi,
    private val okHttpClient: () -> OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val _download = MutableStateFlow<UpdateDownload>(UpdateDownload.Idle)
    val download: StateFlow<UpdateDownload> = _download.asStateFlow()

    /** True when the user has already allowed this app to install packages. */
    fun canRequestInstall(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            // Pre-O the permission is granted at install time.
            true
        }

    /** Opens the system screen where the user grants "install unknown apps". */
    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    suspend fun check(): UpdateCheck = withContext(ioDispatcher) {
        runCatching {
            val releases = api.getReleases()
            val current = Version.parse(BuildConfig.VERSION_NAME)
                ?: return@runCatching UpdateCheck.Failure("无法读取当前版本")

            // Newest non-draft, non-prerelease release with an APK attached.
            val candidate = releases
                .asSequence()
                .filterNot { it.draft || it.prerelease }
                .mapNotNull { release ->
                    val version = Version.parse(release.tagName) ?: return@mapNotNull null
                    val asset = release.assets.firstOrNull {
                        it.name.endsWith(UpdateApi.APK_SUFFIX, ignoreCase = true)
                    } ?: return@mapNotNull null
                    Triple(release, version, asset)
                }
                .maxByOrNull { it.second }

                ?: return@runCatching UpdateCheck.UpToDate

            if (candidate.second <= current) {
                return@runCatching UpdateCheck.UpToDate
            }

            UpdateCheck.Available(
                AvailableRelease(
                    version = candidate.second.toString(),
                    notes = candidate.first.body.takeIf { it.isNotBlank() }
                        ?: candidate.first.name,
                    downloadUrl = candidate.third.downloadUrl,
                    sizeBytes = candidate.third.size,
                )
            )
        }.getOrElse { error ->
            UpdateCheck.Failure(describe(error))
        }
    }

    /**
     * Turns an updater failure into text a user can act on.
     *
     * Shares [ApiErrors] with the rest of the app so a dropped connection reads the same
     * here as it does in the gallery, then adds the three cases only this screen can hit:
     * a 404 means the release feed is misconfigured, and a 403 from GitHub is almost always
     * rate limiting rather than a permissions problem.
     */
    private fun describe(error: Throwable): String = when {
        error is HttpException && error.code() == 404 ->
            "未找到发布源，请先配置更新仓库"

        error is HttpException && error.code() == 403 ->
            rateLimitMessage(error)

        else -> ApiErrors.toUserMessage(error)
    }

    /**
     * Explains a 403 using the reset time GitHub sends with it.
     *
     * The anonymous release feed allows 60 requests per hour per IP, shared by every app
     * behind that address, so a shared network can exhaust it during normal use. Naming
     * the wait makes the failure actionable instead of mysterious.
     */
    private fun rateLimitMessage(error: HttpException): String {
        val resetAt = error.response()?.headers()?.get("X-RateLimit-Reset")?.toLongOrNull()
        val minutes = resetAt
            ?.let { (it - System.currentTimeMillis() / 1000).coerceAtLeast(0) / 60 }
            ?.toInt()

        return if (minutes != null && minutes > 0) {
            "检查过于频繁，请 $minutes 分钟后再试"
        } else {
            "检查过于频繁，请稍后再试"
        }
    }

    /**
     * Downloads the APK.
     *
     * Progress is reported at whole-percent steps. The existing APK is deleted first so a
     * half-finished download from a previous attempt can never be installed.
     */
    suspend fun downloadApk(release: AvailableRelease): UpdateDownload =
        withContext(ioDispatcher) {
            _download.value = UpdateDownload.Running(0)

            runCatching {
                val target = apkFile()
                if (target.exists()) target.delete()

                val request = Request.Builder()
                    .url(release.downloadUrl)
                    .header("User-Agent", RELEASE_USER_AGENT)
                    // GitHub returns an HTML error page without this.
                    .header("Accept", "application/octet-stream")
                    .build()

                okHttpClient().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("下载失败（HTTP ${response.code}）")
                    }

                    val body = response.body
                    val total = body.contentLength()
                    var read = 0L
                    var lastPercent = -1

                    body.byteStream().use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                read += count

                                if (total > 0) {
                                    val percent =
                                        ((read * 100) / total).toInt().coerceIn(0, 100)
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        _download.value = UpdateDownload.Running(percent)
                                    }
                                }
                            }
                        }
                    }
                }

                _download.value = UpdateDownload.Ready(apkFile())
                _download.value
            }.getOrElse { error ->
                val failure = UpdateDownload.Failed(error.message ?: "下载出错")
                _download.value = failure
                failure
            }
        }

    fun resetDownload() {
        _download.value = UpdateDownload.Idle
    }

    /**
     * Launches the package installer.
     *
     * A database snapshot is written *before* control leaves the app. The new build may
     * ship a schema this one cannot read, and once the installer finishes there is no code
     * left running that could take a backup. Failing the install when the snapshot cannot
     * be written is deliberate: an update the user cannot roll back is worse than an
     * update they have to retry.
     *
     * @return the failure reason, or null when the installer was launched.
     */
    suspend fun install(file: File): String? = withContext(ioDispatcher) {
        if (!canRequestInstall()) {
            return@withContext "请先允许本应用安装未知来源应用"
        }

        // Off the main thread: this copies the database file.
        if (!DatabaseBackup.snapshot(context)) {
            return@withContext "无法备份本地数据，已取消安装"
        }

        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.update.fileprovider",
                file,
            )

            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME_TYPE)
                // Without these the installer cannot read the content URI.
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            context.startActivity(intent)
            null
        }.getOrElse { error ->
            error.message ?: "无法启动安装程序"
        }
    }

    /**
     * Cache location for the downloaded APK.
     *
     * `cacheDir` rather than external storage: the file is only needed long enough for the
     * installer to read it, and app-private storage needs no permission on any API level.
     */
    private fun apkFile(): File = File(context.cacheDir, APK_FILE_NAME)

    private companion object {
        const val APK_FILE_NAME = "update.apk"
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        const val BUFFER_SIZE = 8 * 1024

        /** GitHub's CDN serves release assets to any client, but a UA is still polite. */
        const val RELEASE_USER_AGENT = "YandeApp-Updater/1.0"
    }
}
