package com.jmgo.jellylite.core.auth

/**
 * 单服务器单账号持久化配置（DESIGN §2 Auth 模块）。
 */
data class ServerConfig(
    val serverUrl: String,
    val userId: String,
    val userName: String,
    val accessToken: String,
    val deviceId: String
)
