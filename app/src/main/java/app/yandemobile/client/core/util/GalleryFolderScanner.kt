package app.yandemobile.client.core.util

import android.os.Environment
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lists folders that already exist under the gallery's `Pictures/` directory.
 *
 * Exists so a download collection can be pointed at a folder the user already has —
 * `Pictures/WeChat`, `Pictures/Screenshots` — instead of always getting a new directory
 * named after the collection. The alternative, letting the app keep inventing folders,
 * leaves the user's downloads split across near-duplicates of albums that were already
 * there.
 *
 * **Reads the filesystem directly, not MediaStore.** Querying image buckets would mean
 * `READ_MEDIA_IMAGES` on API 33+, i.e. a permission prompt for a picker the user may never
 * open. Enumerating a directory needs no such grant on any supported version: `Pictures/`
 * is a shared media directory, and listing its children is allowed without a media-read
 * permission on API 29+, while API 24–28 is covered by the `WRITE_EXTERNAL_STORAGE` this
 * app already holds to download at all.
 *
 * Only *direct* children are returned. `Pictures/<name>` is the shape every collection
 * already uses, and a flat list is a far better picker than a tree for the handful of
 * folders a phone actually has.
 */
object GalleryFolderScanner {

    /**
     * Names of the readable sub-directories of `Pictures/`, sorted.
     *
     * Returns an empty list rather than throwing when the directory is missing or cannot be
     * read. "There is nothing to pick" is a state the caller renders as an empty picker that
     * still allows creating a collection by name — not an error worth interrupting for.
     */
    suspend fun listPicturesSubfolders(
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): List<String> = withContext(ioDispatcher) {
        runCatching {
            @Suppress("DEPRECATION")
            val pictures = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES
            )
            pictures.listFiles()
                ?.asSequence()
                // Hidden folders are not albums anyone picked deliberately; the media
                // scanner creates `.thumbnails` and similar beside real content.
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.map { it.name }
                ?.sorted()
                ?.toList()
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    /**
     * True when the named folder exists under `Pictures/`.
     *
     * Used to annotate the picker, and to explain a stale selection: the user may pick a
     * folder, then delete it from a file manager while the dialog is still open.
     */
    suspend fun exists(
        folderName: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Boolean = withContext(ioDispatcher) {
        runCatching {
            @Suppress("DEPRECATION")
            val pictures = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES
            )
            File(pictures, folderName).isDirectory
        }.getOrDefault(false)
    }
}
