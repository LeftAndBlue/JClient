package com.jmgo.jellylite.core.image

import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.request.crossfade
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/**
 * Coil 3 全局 ImageLoader 工厂（DESIGN §1.2 & §2 Image 模块）。
 * 配置 15% 内存缓存、256MB 磁盘缓存、关闭 crossfade 动画、全局开启 GPU 硬件位图（消除滚动期 CPU→GPU 纹理上传毛刺）
 * 并允许 RGB_565 降低 4K 桌面内存占用（仅需读取像素的页面如音乐页取色局部关闭硬件位图）。
 */
object JellyImageLoader {

    private const val DISK_CACHE_BYTES = 256L * 1024 * 1024

    fun create(context: Context, okHttpClient: OkHttpClient): ImageLoader {
        val appCtx = context.applicationContext
        return ImageLoader.Builder(appCtx)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(appCtx, 0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(appCtx.cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(DISK_CACHE_BYTES)
                    .build()
            }
            .crossfade(false)
            .allowHardware(true)
            .allowRgb565(true)
            .build()
    }
}
