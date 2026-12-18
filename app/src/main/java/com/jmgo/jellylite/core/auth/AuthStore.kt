package com.jmgo.jellylite.core.auth

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.util.UUID

private val Context.authDataStore by preferencesDataStore(name = "jellylite_auth")

/**
 * 本地认证信息持久化存储（DESIGN §1.2 & §2）。
 * 使用 Android Keystore AES-GCM 加密 AccessToken 后写入 DataStore，并维护轻量内存缓存供同步拦截器读取。
 */
class AuthStore(
    private val context: Context,
    private val tokenCipher: TokenCipher = TokenCipher()
) {

    @Volatile
    private var cachedConfig: ServerConfig? = null

    @Volatile
    private var cachedDeviceId: String? = null

    fun currentSession(): ServerConfig? = cachedConfig

    fun cachedDeviceId(): String? = cachedDeviceId

    suspend fun load(): ServerConfig? {
        val prefs = context.authDataStore.data.first()
        val storedDeviceId = prefs[KEY_DEVICE_ID]
        if (!storedDeviceId.isNullOrBlank()) {
            cachedDeviceId = storedDeviceId
        }

        val serverUrl = prefs[KEY_SERVER_URL]?.takeIf { it.isNotBlank() }
        val userId = prefs[KEY_USER_ID]?.takeIf { it.isNotBlank() }
        val userName = prefs[KEY_USER_NAME]?.takeIf { it.isNotBlank() }
        val tokenEnc = prefs[KEY_TOKEN_ENC]?.takeIf { it.isNotBlank() }
        val deviceId = storedDeviceId?.takeIf { it.isNotBlank() }

        if (serverUrl == null || userId == null || userName == null || tokenEnc == null || deviceId == null) {
            cachedConfig = null
            return null
        }

        val plainToken = tokenCipher.decrypt(tokenEnc)?.takeIf { it.isNotBlank() }
        if (plainToken == null) {
            cachedConfig = null
            return null
        }

        return ServerConfig(
            serverUrl = serverUrl,
            userId = userId,
            userName = userName,
            accessToken = plainToken,
            deviceId = deviceId
        ).also {
            cachedConfig = it
        }
    }

    suspend fun save(config: ServerConfig) {
        val encryptedToken = tokenCipher.encrypt(config.accessToken)
        context.authDataStore.edit { prefs ->
            prefs[KEY_SERVER_URL] = config.serverUrl
            prefs[KEY_USER_ID] = config.userId
            prefs[KEY_USER_NAME] = config.userName
            prefs[KEY_TOKEN_ENC] = encryptedToken
            prefs[KEY_DEVICE_ID] = config.deviceId
        }
        cachedDeviceId = config.deviceId
        cachedConfig = config
    }

    suspend fun clear() {
        context.authDataStore.edit { prefs ->
            prefs.remove(KEY_SERVER_URL)
            prefs.remove(KEY_USER_ID)
            prefs.remove(KEY_USER_NAME)
            prefs.remove(KEY_TOKEN_ENC)
            // 保留 KEY_DEVICE_ID 以保证同一台投影仪在服务端保持设备标识稳定
        }
        cachedConfig = null
    }

    suspend fun deviceId(): String {
        cachedDeviceId?.takeIf { it.isNotBlank() }?.let { return it }

        val existing = context.authDataStore.data.first()[KEY_DEVICE_ID]?.takeIf { it.isNotBlank() }
        if (existing != null) {
            cachedDeviceId = existing
            return existing
        }

        val generated = UUID.randomUUID().toString()
        context.authDataStore.edit { prefs ->
            prefs[KEY_DEVICE_ID] = generated
        }
        cachedDeviceId = generated
        return generated
    }

    companion object {
        private val KEY_SERVER_URL = stringPreferencesKey("server_url")
        private val KEY_USER_ID = stringPreferencesKey("user_id")
        private val KEY_USER_NAME = stringPreferencesKey("user_name")
        private val KEY_TOKEN_ENC = stringPreferencesKey("token_enc")
        private val KEY_DEVICE_ID = stringPreferencesKey("device_id")
    }
}
