package com.jmgo.jellylite.core.auth

import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.JellyfinApiException
import com.jmgo.jellylite.core.network.JellyfinUrls
import com.jmgo.jellylite.core.network.dto.AuthenticateByNameRequest
import com.jmgo.jellylite.core.network.dto.AuthenticationResult
import com.jmgo.jellylite.core.network.dto.PublicSystemInfo
import com.jmgo.jellylite.core.network.dto.QuickConnectAuthRequest
import com.jmgo.jellylite.core.network.dto.QuickConnectResult
import kotlinx.coroutines.CancellationException

/**
 * 认证流程编排仓库（DESIGN §2 & §3.2-A）。
 * 支持账密登录与电视友好的 Quick Connect 扫码/短码登录。
 */
class AuthRepository(
    private val authStore: AuthStore,
    private val apiClient: JellyfinApiClient
) {

    suspend fun checkServer(serverUrl: String): PublicSystemInfo {
        val normalized = JellyfinUrls.normalizeServerUrl(serverUrl)
        return apiClient.getPublicSystemInfo(normalized)
    }

    /**
     * 校验并返回可用的服务器规范化地址；若首选协议连接失败且非鉴权层响应（401/403），
     * 在后台自动尝试另一协议（`http://` ⇄ `https://`）兜底，减少用户手动判断协议的负担。
     */
    suspend fun resolveServerUrl(
        serverUrl: String,
        allowSchemeFallback: Boolean = true
    ): String {
        val primary = JellyfinUrls.normalizeServerUrl(serverUrl)
        try {
            apiClient.getPublicSystemInfo(primary)
            return primary
        } catch (ce: CancellationException) {
            throw ce
        } catch (primaryError: Throwable) {
            val isAuthResponse = primaryError is JellyfinApiException &&
                (primaryError.code == 401 || primaryError.code == 403)
            if (allowSchemeFallback && !isAuthResponse) {
                val fallback = JellyfinUrls.alternateSchemeUrl(primary)
                if (!fallback.isNullOrBlank()) {
                    try {
                        apiClient.getPublicSystemInfo(fallback)
                        return fallback
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // 回退协议仍失败时抛出原始错误，保持报错信息符合用户输入预期
                    }
                }
            }
            throw primaryError
        }
    }

    suspend fun loginByName(
        serverUrl: String,
        username: String,
        password: String
    ): AuthenticationResult {
        val normalized = JellyfinUrls.normalizeServerUrl(serverUrl)
        val result = apiClient.authenticateByName(
            normalized,
            AuthenticateByNameRequest(username = username, pw = password)
        )
        persistAuthResult(normalized, username, result)
        return result
    }

    suspend fun quickConnectInitiate(serverUrl: String): QuickConnectResult {
        val normalized = JellyfinUrls.normalizeServerUrl(serverUrl)
        return apiClient.initiateQuickConnect(normalized)
    }

    suspend fun quickConnectPoll(serverUrl: String, secret: String): QuickConnectResult {
        val normalized = JellyfinUrls.normalizeServerUrl(serverUrl)
        return apiClient.pollQuickConnect(normalized, secret)
    }

    suspend fun quickConnectAuthenticate(
        serverUrl: String,
        secret: String
    ): AuthenticationResult {
        val normalized = JellyfinUrls.normalizeServerUrl(serverUrl)
        val result = apiClient.authenticateWithQuickConnect(
            normalized,
            QuickConnectAuthRequest(secret = secret)
        )
        persistAuthResult(normalized, result.user?.name.orEmpty(), result)
        return result
    }

    suspend fun logout() {
        authStore.clear()
    }

    private suspend fun persistAuthResult(
        serverUrl: String,
        fallbackUserName: String,
        result: AuthenticationResult
    ) {
        val token = result.accessToken?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("登录响应缺少 AccessToken")
        val userId = result.user?.id?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("登录响应缺少 User.Id")
        val userName = result.user.name?.takeIf { it.isNotBlank() } ?: fallbackUserName
        val deviceId = authStore.deviceId()

        authStore.save(
            ServerConfig(
                serverUrl = serverUrl,
                userId = userId,
                userName = userName,
                accessToken = token,
                deviceId = deviceId
            )
        )
    }
}
