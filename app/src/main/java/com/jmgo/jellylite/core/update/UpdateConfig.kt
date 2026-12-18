package com.jmgo.jellylite.core.update

import com.jmgo.jellylite.BuildConfig

/**
 * GitHub 发行版内置更新常量配置。
 */
object UpdateConfig {
    val apiLatestUrl: String =
        "https://api.github.com/repos/${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}/releases/latest"
    const val MANIFEST_ASSET: String = "update.json"
    val userAgent: String = "JellyLiteTV/${BuildConfig.VERSION_NAME}"
}
