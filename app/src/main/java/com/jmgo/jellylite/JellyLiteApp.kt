package com.jmgo.jellylite

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.jmgo.jellylite.core.image.JellyImageLoader

/**
 * 轻量化 Jellyfin TV 客户端入口（DESIGN §1.2）。
 * 实现 Coil 3 SingletonImageLoader.Factory，确保全局图片请求自动携带认证头并复用缓存配置。
 */
class JellyLiteApp : Application(), SingletonImageLoader.Factory {

    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
    }

    override fun newImageLoader(context: Context): ImageLoader =
        JellyImageLoader.create(context, container.okHttpClient)
}
