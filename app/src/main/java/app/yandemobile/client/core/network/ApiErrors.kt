package app.yandemobile.client.core.network

import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Turns exceptions from the network layer into short, user-facing text.
 *
 * Kept in one place so every screen reports 421 "throttled" the same way instead of
 * leaking `HttpException: HTTP 421` into the UI.
 */
object ApiErrors {

    fun toUserMessage(error: Throwable): String = when {
        error is UnknownHostException -> "网络不可用，请检查连接"
        error is SocketTimeoutException -> "请求超时，请稍后重试"
        error is HttpException -> httpMessage(error.code())
        error is IOException -> "网络异常，请稍后重试"
        else -> error.message?.takeIf { it.isNotBlank() } ?: "未知错误"
    }

    private fun httpMessage(code: Int): String = when (code) {
        421, 429 -> "请求过于频繁，请稍后再试"
        403 -> "访问被拒绝"
        404 -> "内容不存在"
        in 500..599 -> "服务器暂时不可用"
        else -> "请求失败（HTTP $code）"
    }
}
