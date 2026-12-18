package com.jmgo.jellylite.core.network

import com.jmgo.jellylite.core.auth.AuthStore
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 统一注入 Jellyfin 标准请求头与 Accept 头（DESIGN §3.1）。
 * 运行于 OkHttp 线程池；若请求已自带 Authorization 则直接透传。
 */
class AuthInterceptor(
    private val authStore: AuthStore
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (original.header("Authorization") != null) {
            return chain.proceed(original)
        }

        val deviceId = authStore.cachedDeviceId()
            ?: runBlocking { authStore.deviceId() }
        val token = authStore.currentSession()?.accessToken

        val updated = original.newBuilder()
            .header("Authorization", AuthHeader.build(deviceId = deviceId, token = token))
            .header("Accept", "application/json")
            .build()
        return chain.proceed(updated)
    }
}
