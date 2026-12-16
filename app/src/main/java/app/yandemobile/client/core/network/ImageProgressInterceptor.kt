package app.yandemobile.client.core.network

import app.yandemobile.client.core.util.ImageProgressTracker
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import java.io.IOException

/**
 * Counts the bytes of every image response as they are read, and publishes the fraction to
 * [ImageProgressTracker].
 *
 * ## Why an OkHttp interceptor
 *
 * Coil's API has no progress callback: it reports started, succeeded, failed - nothing in
 * between. The one place where "how many bytes have arrived" is actually knowable is the
 * socket, so that is where this hooks in. It also means **one implementation covers both
 * loading paths**: the visible `AsyncImage` request and [app.yandemobile.client.core.util.ImagePreloader]
 * both go through the same client.
 *
 * ## Why the body is wrapped rather than read
 *
 * Reading the body here would consume it before Coil could decode the picture. So the
 * response is returned with a body that forwards to the original and counts as it goes -
 * the decoder pulls bytes, this tallies them, and every `read` call reports the new total.
 *
 * ## Why it only reports, and never fails a request
 *
 * A progress bar is not worth a broken download. Every measurement is defensive: a response
 * with no `Content-Length`, a body that has already been read, a malformed length - all
 * leave the tracker untouched rather than raising.
 */
class ImageProgressInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful) return response

        val url = chain.request().url.toString()
        // `contentLength()` returns -1 when the header is absent, which the tracker treats
        // as "no denominator" - see [ImageProgressTracker.report].
        val total = response.body?.contentLength() ?: -1L
        val original = response.body ?: return response

        // Reported before any byte is read so the bar appears immediately - otherwise a slow
        // connection would look idle until the first read lands.
        ImageProgressTracker.report(url, bytesRead = 0L, total = total)

        val counting = CountingResponseBody(original, url, total)
        return response.newBuilder().body(counting).build()
    }

    /**
     * A pass-through body that tallies bytes.
     *
     * The count lives in the [ForwardingSource] rather than in a field here because OkHttp
     * reads the body through its source, and that is the only place that sees each chunk.
     */
    private class CountingResponseBody(
        private val delegate: ResponseBody,
        private val url: String,
        private val total: Long,
        private var reported: Long = 0L,
    ) : ResponseBody() {

        override fun contentType(): MediaType? = delegate.contentType()

        override fun contentLength(): Long = delegate.contentLength()

        override fun source(): BufferedSource =
            delegate.source().let { source ->
                object : ForwardingSource(source) {
                    override fun read(sink: okio.Buffer, byteCount: Long): Long {
                        val read = super.read(sink, byteCount)
                        if (read == -1L) {
                            // End of stream. The tile that was waiting on this has the
                            // picture now; the entry is dropped by the fetcher's finally, but
                            // clearing here as well keeps the bar from lingering between the
                            // last byte and the decode finishing.
                            ImageProgressTracker.clear(url)
                        } else {
                            reported += read
                            ImageProgressTracker.report(url, reported, total)
                        }
                        return read
                    }
                }.buffer()
            }

        override fun close() {
            // Always drop the entry, whatever happened to the transfer - a failure or a
            // cancellation never reaches the `read == -1` branch above, and a stale entry
            // would leave a bar frozen on screen for ever.
            ImageProgressTracker.clear(url)
            try {
                delegate.close()
            } catch (_: IOException) {
                // Closing a body that is already being torn down must not mask the real
                // failure; there is nothing useful to do with this one.
            }
        }
    }
}
