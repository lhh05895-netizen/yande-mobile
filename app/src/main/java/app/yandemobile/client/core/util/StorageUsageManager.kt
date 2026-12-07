package app.yandemobile.client.core.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import app.yandemobile.client.core.database.dao.DownloadDao
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reports how much storage the app is actually using.
 *
 * Deliberately a separate class from [ImageCacheManager], because the two measure different
 * things and conflating them is the mistake this feature was extracted from:
 *
 * * **Cache** - throwaway copies of images the user has browsed. Reclaimable at any moment,
 *   losing nothing. Bounded by a user-chosen ceiling.
 * * **Storage** - the bytes the user has actually spent: downloaded images in
 *   `Pictures/<collection>`, and the record of them. Deleting this *is* data loss.
 *
 * Nothing here deletes anything, and no ceiling is enforced. It is a read-out.
 */
class StorageUsageManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /** The three figures the settings row shows. */
    data class StorageUsage(
        val downloadedBytes: Long,
        val databaseBytes: Long,
    ) {
        val totalBytes: Long get() = downloadedBytes + databaseBytes
    }

    /**
     * Measures both halves.
     *
     * Runs on [ioDispatcher]: the download figure touches MediaStore once per row and the
     * database figure stats four files.
     */
    suspend fun measure(): StorageUsage = withContext(ioDispatcher) {
        StorageUsage(
            downloadedBytes = measureDownloads(),
            databaseBytes = measureDatabase(),
        )
    }

    /**
     * Sums the size of every downloaded image.
     *
     * The download rows do not carry a size column, so each one is resolved against
     * MediaStore through the URI it stored. That is one binder round-trip per row - roughly
     * a hundred milliseconds for a few hundred downloads - which is why this runs off the
     * main thread and is measured on demand rather than observed.
     *
     * If that ever becomes noticeable the fix is a `sizeBytes` column written at download
     * time, not a cache here: a cached figure would go stale the moment the user deleted a
     * photo from the gallery, and there is no cheap way to notice that happening.
     */
    private suspend fun measureDownloads(): Long {
        val rows = runCatching { downloadDao.getAll() }.getOrElse { emptyList() }
        return rows.sumOf { entity ->
            fileSizeOf(entity.uri)
        }
    }

    /**
     * Size of the file behind [uri], or 0 when it cannot be read.
     *
     * Two kinds of URI appear in the column: a MediaStore `content://` URI on API 29+, and a
     * `file://` path on API 28 and below, where downloads still wrote straight to external
     * storage. Both are handled, because a device that upgraded with old downloads predating
     * MediaStore would otherwise report them as zero bytes.
     *
     * A missing file resolves to 0 rather than throwing: the row is meant to be a rough
     * honest figure, and a photo deleted from the gallery should simply stop counting.
     */
    private fun fileSizeOf(uri: String): Long {
        if (uri.isBlank()) return 0L
        return runCatching {
            val parsed = Uri.parse(uri)
            when (parsed.scheme) {
                ContentResolver.SCHEME_CONTENT -> contentSize(parsed)
                ContentResolver.SCHEME_FILE -> parsed.path?.let { File(it).length() } ?: 0L
                else -> 0L
            }
        }.onFailure { error ->
            Log.w(TAG, "could not measure $uri", error)
        }.getOrDefault(0L)
    }

    private fun contentSize(uri: Uri): Long =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (column < 0 || !cursor.moveToFirst() || cursor.isNull(column)) {
                    0L
                } else {
                    cursor.getLong(column)
                }
            } ?: 0L

    /**
     * Size of the Room database and its companions.
     *
     * `-wal` and `-shm` are included because on a live connection the WAL can hold more
     * recent writes than the main file, and `.backup` because [app.yandemobile.client.core.database.DatabaseBackup]
     * keeps a snapshot on disk. Reporting only `yande.db` would understate real usage by
     * whatever has not been checkpointed yet.
     */
    private fun measureDatabase(): Long {
        val databaseFile = runCatching { context.getDatabasePath(DATABASE_NAME) }
            .getOrNull()
            ?: return 0L
        val directory = databaseFile.parentFile ?: return 0L
        val baseName = databaseFile.name

        return DATABASE_COMPANION_SUFFIXES.sumOf { suffix ->
            runCatching { File(directory, baseName + suffix).length() }.getOrDefault(0L)
        }
    }

    companion object {
        private const val TAG = "StorageUsageManager"

        /** Must match the name passed to the Room builder. */
        private const val DATABASE_NAME = "yande.db"

        /** The main file plus everything SQLite and the backup snapshot may leave beside it. */
        private val DATABASE_COMPANION_SUFFIXES = listOf("", "-wal", "-shm", ".backup")
    }
}
