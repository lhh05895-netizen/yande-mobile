package app.yandemobile.client.core.util

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import app.yandemobile.client.core.database.entity.DownloadEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Keeps the downloads table and the phone's gallery in step, in **both** directions.
 *
 * Before this class the app treated the downloads table as a record of what it had once
 * written, and the gallery as the user's own territory: removing a row left the file
 * behind, and removing the file from the gallery left the row behind. Both halves of that
 * split were deliberate, and both turned out to be the surprising choice — a download
 * screen listing images that are no longer on the phone is exactly as wrong as a "delete"
 * button that does not delete anything.
 *
 * **No permission is required for either direction**, which is why the shared probe in
 * [isStillPresent] is used instead of scanning the gallery:
 *
 * * Deleting on API 29+ goes through [MediaStore.Images.Media.EXTERNAL_CONTENT_URI] with
 *   the row's own URI. This app wrote every one of these rows itself (with `IS_PENDING`),
 *   so it owns them and may remove them without `READ_MEDIA_IMAGES`.
 * * Deleting on API 24-28 is a plain [File.delete] in the public Pictures directory, which
 *   the manifest already guards with `WRITE_EXTERNAL_STORAGE` capped at API 28.
 * * Probing opens the recorded URI. Reading a URI this app owns needs no permission;
 *   the result is a plain "this URI is gone" answer rather than a listing of the user's
 *   library, so nothing about their other photos is ever touched.
 */
class DownloadedFileStore(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /** What [delete] managed to do, so the UI can tell the truth in its message. */
    enum class DeleteOutcome {
        /** The bytes are gone (or were already gone) and the row may be dropped. */
        DELETED,

        /**
         * The file exists but this app is not allowed to remove it.
         *
         * Reachable when the user re-saved or moved the image themselves: it is then their
         * media, not ours, and quietly deleting it would be the one thing worse than
         * leaving it. The caller removes the row anyway and says so.
         */
        NOT_PERMITTED,

        /** Nothing was there to delete; the row is stale and should be dropped. */
        ALREADY_GONE,
    }

    /**
     * Removes the image this row describes from the device.
     *
     * Safe to call for rows in any state:
     * * a row that never reached DONE has an empty URI and no file — [DeleteOutcome.ALREADY_GONE].
     * * a row whose file the user already deleted — [DeleteOutcome.ALREADY_GONE].
     */
    suspend fun delete(entity: DownloadEntity): DeleteOutcome = withContext(ioDispatcher) {
        val raw = entity.uri
        // A pending or failed row never wrote a file, so there is nothing to remove.
        if (raw.isBlank()) return@withContext DeleteOutcome.ALREADY_GONE

        val uri = runCatching { raw.toUri() }.getOrNull()
            ?: return@withContext DeleteOutcome.ALREADY_GONE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            deleteViaMediaStore(uri)
        } else {
            deleteFromPublicPictures(uri)
        }
    }

    /**
     * Whether the file behind a row is still on the device.
     *
     * Used by the reconcile pass: a row whose file has disappeared should disappear too.
     * Implemented as an open rather than a query so it answers the same question on every
     * API level and needs no read permission — see the class comment.
     */
    suspend fun isStillPresent(entity: DownloadEntity): Boolean = withContext(ioDispatcher) {
        val raw = entity.uri
        if (raw.isBlank()) return@withContext false

        val uri = runCatching { raw.toUri() }.getOrNull() ?: return@withContext false

        // A file:// URI from API <= 28 can be checked without opening it, which is both
        // cheaper and immune to a file existing while being unreadable.
        if (uri.scheme == "file") {
            val path = uri.path ?: return@withContext false
            return@withContext File(path).exists()
        }

        // content:// — two independent ways this can be gone, and both must be ruled out.
        //
        // Opening the stream is NOT enough on its own. A user deleting an image from the
        // gallery app does not drop the MediaStore row; Android 11+ moves the file into the
        // recycling bin and merely sets is_trashed = 1. The bytes are still readable through
        // the same URI, so a stream-only probe happily reports "present" for an image the
        // user has already deleted — which is exactly the bug this guard exists to catch.
        //
        // Reading the row needs no permission: it is addressed by its own URI, which this
        // app owns, rather than by querying the collection, which would need
        // READ_MEDIA_IMAGES on API 33+.
        if (isTrashed(uri)) return@withContext false

        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                // Reading one byte proves the handle is live without pulling a whole
                // image into memory; the return value is irrelevant to the answer.
                stream.read()
                true
            } ?: false
        }.getOrDefault(false)
    }

    /**
     * Whether MediaStore has moved this row to the recycling bin.
     *
     * The column only exists from API 29, and only from API 30 does a trashed row keep a
     * readable URI — but asking unconditionally is harmless: on older releases the query
     * throws for the unknown column and the caller falls back to the stream probe.
     */
    private fun isTrashed(uri: Uri): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false

        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Images.Media.IS_TRASHED),
                null,
                null,
                null,
            )?.use { cursor ->
                cursor.moveToFirst() && cursor.getInt(0) == 1
            } ?: false
        }.getOrDefault(false)
    }

    // --- API 29+ ---------------------------------------------------------------

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun deleteViaMediaStore(uri: Uri): DeleteOutcome {
        val resolver = context.contentResolver

        // Scoped to the row's own URI. Deleting with a null where-clause on the collection
        // would wipe the whole table.
        val deleted = runCatching { resolver.delete(uri, null, null) }.getOrNull()

        if (deleted != null && deleted > 0) return DeleteOutcome.DELETED

        // `delete` reports 0 both for "no such row" and for "not ours to delete", so the
        // two are told apart by asking whether the row still resolves at all.
        return if (rowExists(uri)) DeleteOutcome.NOT_PERMITTED else DeleteOutcome.ALREADY_GONE
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun rowExists(uri: Uri): Boolean = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.Images.Media._ID),
            null,
            null,
            null,
        )?.use { cursor -> cursor.moveToFirst() } ?: false
    }.getOrDefault(false)

    // --- API 24-28 -------------------------------------------------------------

    /**
     * The legacy path: the file is a real path under the public Pictures directory.
     *
     * Deleting it is enough to free the bytes, but the gallery app caches its own index, so
     * the media scanner has to be told the file is gone or the thumbnail lingers until the
     * next reboot. That is the same reason [ImageDownloader] scans after writing.
     */
    private fun deleteFromPublicPictures(uri: Uri): DeleteOutcome {
        val path = when (uri.scheme) {
            "file" -> uri.path
            // MediaStore-style URIs can still appear on API <= 28 if the app ran there
            // after being upgraded from a newer install; fall back to deleting by row.
            "content" -> {
                val deleted = runCatching {
                    context.contentResolver.delete(uri, null, null)
                }.getOrNull()
                if (deleted != null) {
                    return if (deleted > 0) {
                        DeleteOutcome.DELETED
                    } else {
                        DeleteOutcome.ALREADY_GONE
                    }
                }
                return DeleteOutcome.NOT_PERMITTED
            }

            else -> null
        }

        if (path.isNullOrBlank()) return DeleteOutcome.ALREADY_GONE

        val file = File(path)
        if (!file.exists()) return DeleteOutcome.ALREADY_GONE

        val removed = runCatching { file.delete() }.getOrDefault(false)
        if (!removed) return DeleteOutcome.NOT_PERMITTED

        MediaScannerConnection.scanFile(
            context,
            arrayOf(file.absolutePath),
            null,
            null,
        )
        return DeleteOutcome.DELETED
    }
}
