package com.jmgo.jellylite.core.image

import android.content.Context
import coil3.ImageLoader
import okhttp3.OkHttpClient

/**
 * Coil 3 全局 ImageLoader 工厂（DESIGN §1.2 & §2 Image 模块）。
 * 注意：框架阶段不让 Application 实现 SingletonImageLoader.Factory，避免冷启动触发 TODO。
 */
object JellyImageLoader {

    fun create(context: Context, okHttpClient: OkHttpClient): ImageLoader {
        TODO("M1: 配置 Coil3 OkHttpNetworkFetcherFactory、内存/磁盘缓存及禁用硬件大图抖动")
    }
}
