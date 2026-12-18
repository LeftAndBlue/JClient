package com.jmgo.jellylite.core.auth

import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.AuthenticationResult
import com.jmgo.jellylite.core.network.dto.PublicSystemInfo
import com.jmgo.jellylite.core.network.dto.QuickConnectResult

/**
 * 认证流程编排仓库（DESIGN §2 & §3.2-A）。
 * 支持账密登录与电视友好的 Quick Connect 扫码/短码登录。
 */
class AuthRepository(
    private val authStore: AuthStore,
    private val apiClient: JellyfinApiClient
) {

    suspend fun checkServer(serverUrl: String): PublicSystemInfo {
        TODO("M1: 校验服务器连通性与 Jellyfin 版本 (DESIGN §3.2-A)")
    }

    suspend fun loginByName(
        serverUrl: String,
        username: String,
        password: String
    ): AuthenticationResult {
        TODO("M1: 账密登录并持久化 ServerConfig (DESIGN §3.2-A)")
    }

    suspend fun quickConnectInitiate(serverUrl: String): QuickConnectResult {
        TODO("M1: 发起 Quick Connect 会话获取 Code 与 Secret (DESIGN §3.2-A)")
    }

    suspend fun quickConnectPoll(serverUrl: String, secret: String): QuickConnectResult {
        TODO("M1: 轮询 Quick Connect 授权状态 (DESIGN §3.2-A)")
    }

    suspend fun quickConnectAuthenticate(
        serverUrl: String,
        secret: String
    ): AuthenticationResult {
        TODO("M1: 使用已授权 Secret 换取 AccessToken 并落盘 (DESIGN §3.2-A)")
    }

    suspend fun logout() {
        TODO("M1: 清除本地认证会话")
    }
}
