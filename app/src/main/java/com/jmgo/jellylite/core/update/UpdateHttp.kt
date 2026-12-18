package com.jmgo.jellylite.core.update

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 更新模块独立 HTTP 客户端（不挂载 Jellyfin AuthInterceptor，避免与业务鉴权耦合）。
 */
object UpdateHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
