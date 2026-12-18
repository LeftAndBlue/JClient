package com.jmgo.jellylite.core.update

import com.jmgo.jellylite.BuildConfig

/**
 * Gitee 发行版内置更新常量配置（DESIGN §7）。
 */
object UpdateConfig {
    val apiLatestUrl: String =
        "https://gitee.com/api/v5/repos/${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}/releases/latest"
    const val MANIFEST_ASSET: String = "update.json"
    val userAgent: String = "JellyLiteTV/${BuildConfig.VERSION_NAME}"
}
