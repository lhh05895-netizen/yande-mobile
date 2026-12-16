package app.yandemobile.client.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.yandemobile.client.BuildConfig
import app.yandemobile.client.core.database.DatabaseBackup
import app.yandemobile.client.core.network.ApiErrors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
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

    /**
     * A transfer in progress.
     *
     * @param percent 0..100, or **-1 when the total size is unknown**. Negative is the signal
     *   to show indeterminate progress, and that is not a hack: "how far through am I"
     *   genuinely has no answer when neither the response nor the feed declares a size, and
     *   inventing one is what produced a bar frozen at 0% for an entire download.
     * @param receivedBytes bytes written so far; always meaningful.
     * @param totalBytes the denominator [percent] used, or 0 when there was none.
     */
    data class Running(
        val percent: Int,
        val receivedBytes: Long = 0L,
        val totalBytes: Long = 0L,
    ) : UpdateDownload {
        /** True when [percent] is a real fraction rather than an unknown. */
        val isDeterminate: Boolean get() = percent >= 0
    }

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
 * * [cancelDownload] aborts a transfer, so a dismissed sheet leaves nothing running.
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

    /**
     * Holds the in-flight download, so [cancelDownload] can interrupt a transfer whose bytes
     * have already been written to `cacheDir`.
     *
     * Only the download itself is tracked: it is pure I/O that can be restarted from zero at
     * any moment, so dropping it mid-flight cannot strand the user. [install] is deliberately
     * not cancellable - its intent is handed to the system package installer, which would be
     * left mid-transition.
     */
    private var downloadJob: Job? = null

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
            val feed = api.getFeed()
            val current = Version.parse(BuildConfig.VERSION_NAME)
                ?: return@runCatching UpdateCheck.Failure("无法读取当前版本")

            // `Version.parse` answers null for anything that does not start with a digit, so
            // a blank or half-edited `version` field lands here rather than throwing.
            val published = Version.parse(feed.version)
                ?: return@runCatching UpdateCheck.Failure("更新源缺少有效的版本号")

            // Actionable rather than "up to date": a published release with no link is a
            // feed mistake, and silently claiming the app is current would hide it.
            val downloadUrl = feed.apkUrl.takeIf { it.startsWith("https://") }
                ?: return@runCatching UpdateCheck.Failure("更新源缺少有效的安装包地址")

            // The feed is ordered by the publisher, not computed here, so a stale or
            // half-edited file can only ever yield "up to date" - never an install of an
            // older build.
            if (published <= current) {
                return@runCatching UpdateCheck.UpToDate
            }

            UpdateCheck.Available(
                AvailableRelease(
                    version = published.toString(),
                    notes = feed.notes.takeIf { it.isNotBlank() } ?: "新版本 ${feed.version}",
                    downloadUrl = downloadUrl,
                    // Only ever used to size the progress bar, so an omitted or nonsensical
                    // value is normalised to 0 ("大小未知") instead of reaching the UI.
                    sizeBytes = feed.apkSize.takeIf { it > 0L } ?: 0L,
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
     * here as it does in the gallery, then adds the one case only this screen can hit: a
     * 404 or 403 means the static feed is missing or unpublished, which is a publishing
     * mistake rather than anything the user did.
     *
     * The GitHub-specific rate-limit explanation this function used to carry is gone: a
     * static JSON file has no quota, so "检查过于频繁" could never have been true here.
     *
     * The `SerializationException` branch is reachable because Retrofit hands converter
     * failures straight back to a suspending call: `OkHttpCall.parseResponse` lets the
     * converter's `RuntimeException` escape, and the `await()` adapter resumes the coroutine
     * with it rather than wrapping it. A malformed feed (empty file, HTML error page served
     * as `200`, truncated JSON) therefore arrives here as a `SerializationException` and is
     * reported as a publishing problem, never as a crash.
     */
    private fun describe(error: Throwable): String = when {
        // Nested because the first clause used to return a generic "访问被拒绝" for the very
        // common 403/404 pair; HTTP exceptions still fall through to [ApiErrors] when the
        // code is something else.
        error is HttpException && (error.code() == 404 || error.code() == 403) ->
            "未找到更新源，请稍后再试"

        error is SerializationException ->
            "更新源格式错误，请稍后再试"

        else -> ApiErrors.toUserMessage(error)
    }

    /**
     * Downloads the APK.
     *
     * Progress is reported at whole-percent steps. The existing APK is deleted first so a
     * half-finished download from a previous attempt can never be installed.
     *
     * Runs on its own [Job] so [cancelDownload] can interrupt it. Both the success path and
     * the failure path delete the partial file, and cancellation is rethrown rather than
     * reported as a failure: a cancelled download is a deliberate action, not an error, and
     * swallowing it would leave the caller's busy state owned by a dead coroutine.
     */
    suspend fun downloadApk(release: AvailableRelease): UpdateDownload =
        withContext(ioDispatcher) {
            // `.apply` so the assignment happens inside this coroutine: with `=` the whole
            // chain including this block is a suspending argument, and the job would not be
            // visible to cancelDownload until it had already finished.
            coroutineContext[Job]?.apply { downloadJob = this }
            // -1, not 0: nothing has arrived yet *and* the size is not known yet, so the
            // bar starts indeterminate rather than claiming a determinate zero. It becomes
            // determinate as soon as the response (or the feed) supplies a total - usually
            // on the first read.
            _download.value = UpdateDownload.Running(percent = -1)

            // Size advertised by the server, or 0 when it sent a chunked response. Hoisted
            // out of the response scope so the write can be verified after the stream closes.
            var total = 0L
            var written = false
            try {
                // Fails fast here, not on the caller, when the feed points somewhere OkHttp
                // refuses to parse.
                val request = Request.Builder()
                    .url(release.downloadUrl)
                    .header("User-Agent", RELEASE_USER_AGENT)
                    // GitHub returns an HTML error page without this.
                    .header("Accept", "application/octet-stream")
                    .build()

                val target = apkFile()
                if (target.exists()) target.delete()

                okHttpClient().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("下载失败（HTTP ${response.code}）")
                    }

                    val body = response.body
                    // The denominator for the progress bar, in order of trust.
                    //
                    // * `Content-Length` is exact - it is what the response will actually
                    //   contain.
                    // * **Falling back to the feed's own `sizeBytes` is the fix for a stuck
                    //   "0%":** a release served from a CDN or a redirect is frequently
                    //   chunked, and `contentLength()` then returns -1. The old code clamped
                    //   that to 0 and guarded the whole progress block with `total > 0`, so
                    //   the percentage was never written and the dialog sat at 0% for the
                    //   entire transfer while it downloaded perfectly well behind it.
                    // * Zero only when neither is known; the loop then reports bytes instead
                    //   of inventing a percentage.
                    val declared = release.sizeBytes
                    total = body.contentLength().takeIf { it > 0L }
                        ?: declared.takeIf { it > 0L }
                        ?: 0L
                    var read = 0L
                    var lastPercent = -1

                    // Publish the denominator as soon as it is known, before the first byte.
                    // Without this the dialog would spend its opening frames on the
                    // indeterminate bar and then switch, which reads as a stutter. Now the
                    // shape of the report is decided once, at the start.
                    _download.value = UpdateDownload.Running(
                        percent = if (total > 0L) 0 else -1,
                        receivedBytes = 0L,
                        totalBytes = total,
                    )

                    body.byteStream().use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                read += count

                                if (total > 0) {
                                    // Long maths, so a file over 2 GB cannot overflow the
                                    // Int multiplication the server size implies.
                                    val percent = ((read * 100L) / total).toInt()
                                        .coerceIn(0, 100)
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        _download.value = UpdateDownload.Running(
                                            percent = percent,
                                            receivedBytes = read,
                                            totalBytes = total,
                                        )
                                    }
                                } else {
                                    // No size from either source: publish the byte count so
                                    // the dialog has something that actually moves, rather
                                    // than a frozen "0%".
                                    _download.value = UpdateDownload.Running(
                                        percent = -1,
                                        receivedBytes = read,
                                        totalBytes = 0L,
                                    )
                                }
                            }
                        }
                    }
                }

                written = true

                // Re-read rather than trust the write: a `use` block that closed cleanly can
                // still be followed by a query that shows a truncated file.
                val file = apkFile()
                require(file.isFile && file.length() > 0L) { "下载内容为空" }
                if (total > 0) {
                    require(file.length() == total) { "下载未完成" }
                }

                _download.value = UpdateDownload.Ready(file)
                _download.value
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val failure = UpdateDownload.Failed(error.message ?: "下载出错")
                _download.value = failure
                failure
            } finally {
                // A partial file would otherwise be `cacheDir/update.apk` on the next run and
                // could reach the package installer as a corrupt APK.
                if (!written) runCatching { apkFile().delete() }
                downloadJob = null
            }
        }

    fun resetDownload() {
        _download.value = UpdateDownload.Idle
    }

    /**
     * Aborts a download in progress, e.g. when the sheet is dismissed mid-transfer.
     *
     * The coroutine that called [downloadApk] sees a [CancellationException] and must not
     * treat it as a failure. Safe to call when nothing is running.
     */
    fun cancelDownload() {
        downloadJob?.cancel()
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

        // The system sweeps `cacheDir` while the app is idle, and the Ready phase can outlive
        // a process death. Checked before the snapshot so a vanished APK does not cost the
        // user a needless database copy.
        if (!file.isFile || file.length() == 0L) {
            return@withContext "安装包已失效，请重新下载"
        }

        // The downloaded APK must actually be newer than what is installed.
        //
        // Without this the check is left to the system installer, which sees a package of
        // the same or older version and reports "已安装相同版本" / "已安装更高版本" — accurate
        // but impossible to act on, because it names the *installed* build rather than the
        // fact that the download was stale. Behind a caching proxy that is exactly what
        // happens: the feed advertises the new version while the transfer serves a copy of
        // an older one, and nothing in the app noticed.
        //
        // Caught here it becomes one sentence the user can act on, and the stale file is
        // dropped so a retry cannot reuse it.
        val versionCode = apkVersionCode(file)
        if (versionCode != null && versionCode <= BuildConfig.VERSION_CODE.toLong()) {
            runCatching { file.delete() }
            return@withContext "下载到的安装包是旧版本，请重新下载"
        }

        // Off the main thread: this copies the database file.
        if (!DatabaseBackup.snapshot(context)) {
            return@withContext "无法备份本地数据，已取消安装"
        }

        // Wrapped because `FileProvider` throws `IllegalArgumentException` when the file is
        // outside every `<cache-path>` in file_paths.xml, or when the authority is missing
        // from the merged manifest - both are configuration mistakes that must surface as a
        // message, not as a crash in the middle of an update.
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.update.fileprovider",
                file,
            )

            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME_TYPE)
                // Without the read grant the installer cannot open the content URI; without
                // NEW_TASK it cannot be launched from an application context.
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

    /**
     * Reads the `versionCode` out of a downloaded APK, or null when it cannot be read.
     *
     * `getPackageArchiveInfo` parses the manifest without installing or running anything,
     * which is what makes it usable as a pre-flight check. Null means the file is not a
     * readable APK at all — a truncated download or an HTML error page saved as `.apk` —
     * and the caller treats that as "let the installer decide" rather than pretending to
     * know, because a null here is a different failure from a stale version.
     */
    private fun apkVersionCode(apk: File): Long? = runCatching {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageArchiveInfo(
            apk.absolutePath,
            PackageManager.GET_META_DATA,
        ) ?: return@runCatching null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }.getOrNull()

    private companion object {
        const val APK_FILE_NAME = "update.apk"
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        const val BUFFER_SIZE = 8 * 1024

        /** GitHub's CDN serves release assets to any client, but a UA is still polite. */
        const val RELEASE_USER_AGENT = "YandeApp-Updater/1.0"
    }
}
