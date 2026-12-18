package com.jmgo.jellylite.core.network

import com.jmgo.jellylite.core.auth.AuthStore
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 统一注入 Jellyfin 标准请求头与 Accept 头（DESIGN §3.1）。
 */
class AuthInterceptor(
    private val authStore: AuthStore
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        TODO("M1: 读取当前 DeviceId 与 AccessToken 注入 Authorization: MediaBrowser 头 (DESIGN §3.1)")
    }
}
