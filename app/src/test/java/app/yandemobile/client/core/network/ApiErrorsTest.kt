package app.yandemobile.client.core.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ApiErrorsTest {

    @Test
    fun `unknown host maps to a connection message`() {
        val message = ApiErrors.toUserMessage(UnknownHostException("yande.re"))

        assertEquals("网络不可用，请检查连接", message)
    }

    @Test
    fun `timeout maps to a retry message`() {
        val message = ApiErrors.toUserMessage(SocketTimeoutException())

        assertEquals("请求超时，请稍后重试", message)
    }

    @Test
    fun `plain io failure maps to a generic network message`() {
        assertEquals("网络异常，请稍后重试", ApiErrors.toUserMessage(IOException()))
    }

    @Test
    fun `throttling codes share one message`() {
        // yande.re answers 421 rather than 429 when the client is too eager.
        assertEquals("请求过于频繁，请稍后再试", ApiErrors.toUserMessage(http(421)))
        assertEquals("请求过于频繁，请稍后再试", ApiErrors.toUserMessage(http(429)))
    }

    @Test
    fun `server errors are reported as unavailable`() {
        assertEquals("服务器暂时不可用", ApiErrors.toUserMessage(http(500)))
        assertEquals("服务器暂时不可用", ApiErrors.toUserMessage(http(503)))
    }

    @Test
    fun `absent post is reported as not found`() {
        assertEquals("内容不存在", ApiErrors.toUserMessage(http(404)))
    }

    @Test
    fun `other http codes keep the status visible`() {
        assertEquals("请求失败（HTTP 418）", ApiErrors.toUserMessage(http(418)))
    }

    @Test
    fun `exception message is used when present`() {
        assertEquals("boom", ApiErrors.toUserMessage(IllegalStateException("boom")))
    }

    @Test
    fun `exception without message falls back to a generic text`() {
        assertEquals("未知错误", ApiErrors.toUserMessage(IllegalStateException()))
    }

    /** Builds a real [HttpException] so code() is exercised rather than stubbed. */
    private fun http(code: Int): HttpException = HttpException(
        Response.error<Any>(
            code,
            "{}".toResponseBody("application/json".toMediaType()),
        )
    )
}
