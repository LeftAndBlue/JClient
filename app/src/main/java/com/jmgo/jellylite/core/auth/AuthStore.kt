package com.jmgo.jellylite.core.auth

import android.content.Context

/**
 * 本地认证信息持久化存储（DESIGN §1.2 & §2）。
 *
 * 框架选型为 DataStore Preferences（`androidx.security:security-crypto` 已弃用），
 * Token 加密加固方案待定。
 */
class AuthStore(private val context: Context) {

    suspend fun load(): ServerConfig? {
        TODO("M1: 从 DataStore 读取 ServerConfig")
    }

    suspend fun save(config: ServerConfig) {
        TODO("M1: 将 ServerConfig 写入 DataStore")
    }

    suspend fun clear() {
        TODO("M1: 清空已保存的登录态（保留或重置 DeviceId 按策略决定）")
    }

    suspend fun deviceId(): String {
        TODO("M1: 获取或生成并持久化稳定 DeviceId")
    }
}
