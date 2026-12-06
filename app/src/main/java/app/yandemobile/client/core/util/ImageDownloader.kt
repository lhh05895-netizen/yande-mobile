package app.yandemobile.client.core.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import app.yandemobile.client.core.network.YandeNetworkModule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream

/**
 * Saves an image into the device gallery.
 *
 * Two code paths exist because the storage APIs genuinely differ:
 * * API 29+ uses scoped storage, so the row is claimed through MediaStore first and the
 *   bytes are streamed into the returned URI. No permission is required.
 * * API 24-28 has no scoped storage for pictures, so the file is written straight to the
 *   public Pictures directory and then handed to the media scanner, otherwise it does not
 *   appear in the gallery app until the next reboot.
 *
 * Callers on API <= 28 must hold WRITE_EXTERNAL_STORAGE; see [requiresLegacyPermission].
 *
 * The album is a parameter rather than a constant: downloads are filed into user-created
 * collections, and each collection is a real sub-folder under Pictures so the gallery app
 * shows it as an album.
 */
class ImageDownloader(
    private val context: Context,
    private val okHttpClient: () -> OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /** Outcome of a download, so the UI can distinguish success from a real failure. */
    sealed interface Result {
        /**
         * @property uri the content:// or file:// handle the app can reopen later; stored
         *   in the downloads table so the list does not have to query MediaStore.
         */
        data class Success(val displayName: String, val uri: String) : Result
        data class Failure(val message: String) : Result
    }

    /** Outcome of a queued download, which additionally reports cancellation. */
    sealed interface ProgressResult {
        data class Success(val displayName: String, val uri: String) : ProgressResult
        data class Failure(val message: String) : ProgressResult
        /** The coroutine was cancelled mid-flight; the caller marks the row CANCELLED. */
        data object Cancelled : ProgressResult
    }

    fun requiresLegacyPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    /**
     * Downloads with progress reporting.
     *
     * @param onProgress invoked with 0..100 as bytes arrive. Deliberately **not** suspend:
     *   it is called from inside a blocking `InputStream.read`, where suspending would mean
     *   nesting a dispatcher hop inside the network read. The caller keeps it cheap by
     *   throttling, which is why the percentages are already deduplicated here.
     *
     *   Cancellation is cooperative: the calling coroutine's cancellation tears down the
     *   suspend function, and the partially written MediaStore row is cleaned up by the same
     *   path that handles a write failure.
     */
    suspend fun downloadWithProgress(
        url: String,
        fileName: String,
        album: String = ALBUM,
        onProgress: (Int) -> Unit,
    ): ProgressResult = withContext(ioDispatcher) {
        if (url.isBlank()) return@withContext ProgressResult.Failure("没有可下载的地址")

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", YandeNetworkModule.USER_AGENT)
            .build()

        try {
            okHttpClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ProgressResult.Failure("下载失败（HTTP ${response.code}）")
                }

                val body = response.body
                val total = body.contentLength()
                val source = body.byteStream()

                val counting = object : InputStream() {
                    private var read = 0L
                    private var lastPercent = -1

                    override fun read(): Int {
                        val b = source.read()
                        if (b >= 0) advance(1)
                        return b
                    }

                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        val n = source.read(buffer, offset, length)
                        if (n > 0) advance(n)
                        return n
                    }

                    override fun close() = source.close()

                    /**
                     * Reports only when the whole-number percentage changes. Without this the
                     * callback would fire once per buffer read, which for a 5 MB file is
                     * thousands of times.
                     */
                    private fun advance(delta: Int) {
                        read += delta
                        // contentLength is -1 when the server omits it; skip reporting
                        // rather than inventing an indeterminate progress bar.
                        if (total <= 0) return
                        val percent = ((read * 100) / total).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }

                val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    saveViaMediaStore(counting, fileName, album)
                } else {
                    saveToPublicPictures(counting, fileName, album)
                }

                when (result) {
                    is Result.Failure -> ProgressResult.Failure(result.message)
                    is Result.Success -> {
                        onProgress(100)
                        ProgressResult.Success(result.displayName, result.uri)
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Rethrown so structured concurrency still sees the cancellation; the caller
            // distinguishes it from a genuine failure.
            throw e
        } catch (e: Exception) {
            ProgressResult.Failure(e.message ?: "下载出错")
        }
    }

    suspend fun download(
        url: String,
        fileName: String,
        album: String = ALBUM,
    ): Result = withContext(ioDispatcher) {
        if (url.isBlank()) return@withContext Result.Failure("没有可下载的地址")

        val request = Request.Builder()
            .url(url)
            // yande.re serves files from a separate host that also wants a real UA.
            .header("User-Agent", YandeNetworkModule.USER_AGENT)
            .build()

        try {
            okHttpClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.Failure("下载失败（HTTP ${response.code}）")
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    saveViaMediaStore(response.body.byteStream(), fileName, album)
                } else {
                    saveToPublicPictures(response.body.byteStream(), fileName, album)
                }
            }
        } catch (e: Exception) {
            Result.Failure(e.message ?: "下载出错")
        }
    }

    /**
     * @param album sub-folder under Pictures. MediaStore creates it on demand, so a newly
     *   created collection needs no pre-registration — the first download into it makes the
     *   album appear in the gallery.
     */
    private fun saveViaMediaStore(input: InputStream, fileName: String, album: String): Result {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeTypeOf(fileName))
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$album")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return Result.Failure("无法创建相册条目")

        return try {
            resolver.openOutputStream(uri)?.use { output -> input.copyTo(output) }
                ?: return Result.Failure("无法写入文件")

            // Clearing IS_PENDING publishes the row, making it visible to gallery apps.
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                null,
                null,
            )
            Result.Success(fileName, uri.toString())
        } catch (e: Exception) {
            // Do not leave a half-written pending row behind.
            resolver.delete(uri, null, null)
            Result.Failure(e.message ?: "写入失败")
        }
    }

    private fun saveToPublicPictures(input: InputStream, fileName: String, album: String): Result {
        return try {
            val picturesDir = picturesDirectory()
            val targetDir = File(picturesDir, album).apply { if (!exists()) mkdirs() }
            val target = File(targetDir, uniqueName(fileName, album))

            target.outputStream().use { output -> input.copyTo(output) }

            // Without this the file exists but is invisible to gallery apps.
            MediaScannerConnection.scanFile(
                context,
                arrayOf(target.absolutePath),
                arrayOf(mimeTypeOf(fileName)),
                null,
            )
            Result.Success(target.name, Uri.fromFile(target).toString())
        } catch (e: Exception) {
            Result.Failure(e.message ?: "写入失败")
        }
    }

    /** Avoids overwriting an existing download when the same post is saved twice. */
    private fun uniqueName(fileName: String, album: String): String {
        val dir = File(picturesDirectory(), album)
        if (!File(dir, fileName).exists()) return fileName

        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var index = 1
        while (File(dir, "$base ($index)$ext").exists()) index++
        return "$base ($index)$ext"
    }

    @Suppress("DEPRECATION")
    private fun picturesDirectory(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)

    private fun mimeTypeOf(fileName: String): String = when {
        fileName.endsWith(".png", true) -> "image/png"
        fileName.endsWith(".gif", true) -> "image/gif"
        fileName.endsWith(".webp", true) -> "image/webp"
        else -> "image/jpeg"
    }

    companion object {
        /**
         * Fallback album, used when no collection is supplied.
         *
         * Kept identical to the name the app used before collections existed, so files
         * downloaded by older versions stay in the folder the UI still points at.
         */
        const val ALBUM = "Yande"

        /** Builds a stable, human-readable file name from a post. */
        fun fileNameFor(postId: Long, extension: String): String {
            val ext = extension.ifBlank { "jpg" }.lowercase()
            return "yande_$postId.$ext"
        }
    }
}
