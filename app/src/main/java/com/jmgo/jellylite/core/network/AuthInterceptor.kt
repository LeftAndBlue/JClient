package com.jmgo.jellylite.core.network

import com.jmgo.jellylite.core.auth.AuthStore
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 统一注入 Jellyfin 标准鉴权请求头（DESIGN §3.1）。
 * 运行于 OkHttp 线程池：
 * 1. 仅在目标请求与当前登录的 serverUrl 同源时才附加 AccessToken，防止向第三方源或新服务器泄露旧凭证；
 * 2. 登录前的预鉴权请求（通过 [HEADER_PREAUTH] 标记）仅注入不含 Token 的 MediaBrowser 标识头；
 * 3. 不强行覆盖 `Accept` 头，避免污染 Coil 图片、Trickplay 拼图与 ExoPlayer 视频分片请求。
 */
class AuthInterceptor(
    private val authStore: AuthStore
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val isPreAuth = original.header(HEADER_PREAUTH) != null
        val cleanedBuilder = if (isPreAuth) {
            original.newBuilder().removeHeader(HEADER_PREAUTH)
        } else {
            original.newBuilder()
        }

        if (original.header("Authorization") != null) {
            return chain.proceed(cleanedBuilder.build())
        }

        val session = authStore.currentSession()
        val sameOrigin = session != null &&
            JellyfinUrls.isSameOrigin(original.url.toString(), session.serverUrl)

        if (!sameOrigin && !isPreAuth) {
            return chain.proceed(cleanedBuilder.build())
        }

        val deviceId = authStore.cachedDeviceId()
            ?: runBlocking { authStore.deviceId() }
        val token = if (sameOrigin && !isPreAuth) session.accessToken else null

        val updated = cleanedBuilder
            .header("Authorization", AuthHeader.build(deviceId = deviceId, token = token))
            .build()
        return chain.proceed(updated)
    }

    companion object {
        const val HEADER_PREAUTH = "X-JellyLite-PreAuth"
    }
}
