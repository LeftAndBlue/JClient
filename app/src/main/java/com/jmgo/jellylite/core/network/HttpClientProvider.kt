package com.jmgo.jellylite.core.network

import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * OkHttp 单例工厂（DESIGN §1.2）。
 * 提高单主机并发上限（默认仅 5），防止同源 Jellyfin 海报缩略图批量拉取阻塞详情/起播 JSON 请求。
 */
object HttpClientProvider {

    fun create(authInterceptor: AuthInterceptor): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .addInterceptor(authInterceptor)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
