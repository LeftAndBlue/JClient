package com.jmgo.jellylite.core.network

import com.jmgo.jellylite.BuildConfig

/**
 * 客户端标识常量（DESIGN §3.1）。
 */
object ClientInfo {
    const val CLIENT: String = "JellyLiteTV"
    const val DEVICE: String = "JMGO-N1S-Pro"
    const val VERSION: String = BuildConfig.VERSION_NAME
}
