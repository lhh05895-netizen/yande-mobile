package app.yandemobile.client.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageDownloaderTest {

    @Test
    fun `file name includes the post id and extension`() {
        assertEquals("yande_1273664.jpg", ImageDownloader.fileNameFor(1273664, "jpg"))
    }

    @Test
    fun `extension is lowercased`() {
        assertEquals("yande_1.png", ImageDownloader.fileNameFor(1, "PNG"))
    }

    @Test
    fun `blank extension falls back to jpg`() {
        // Posts occasionally omit file_ext; without a fallback the file would be
        // saved with a trailing dot and the media scanner would mis-detect the type.
        assertEquals("yande_42.jpg", ImageDownloader.fileNameFor(42, ""))
    }

    @Test
    fun `video extensions are preserved`() {
        assertEquals("yande_7.mp4", ImageDownloader.fileNameFor(7, "mp4"))
        assertEquals("yande_8.webm", ImageDownloader.fileNameFor(8, "webm"))
    }
}
