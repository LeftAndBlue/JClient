package com.jmgo.jellylite

import android.app.Application

/**
 * 轻量化 Jellyfin TV 客户端入口（DESIGN §1.2）。
 *
 * onCreate 保持极简，仅提供懒加载 [AppContainer]，不在启动阶段执行网络/存储 TODO。
 */
class JellyLiteApp : Application() {

    val container: AppContainer by lazy { AppContainer(this) }
}
