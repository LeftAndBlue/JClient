package com.jmgo.jellylite.core.network

/**
 * Jellyfin 10.10.x `Authorization: MediaBrowser ...` 请求头构造器（DESIGN §3.1）。
 * 登录前省略 Token 字段；图片与直放流可在 mpv `http-header-fields` 中复用。
 */
object AuthHeader {

    fun build(deviceId: String, token: String? = null): String {
        val base = buildString {
            append("MediaBrowser ")
            append("Client=\"").append(ClientInfo.CLIENT).append("\", ")
            append("Device=\"").append(ClientInfo.DEVICE).append("\", ")
            append("DeviceId=\"").append(deviceId).append("\", ")
            append("Version=\"").append(ClientInfo.VERSION).append("\"")
            if (!token.isNullOrBlank()) {
                append(", Token=\"").append(token).append("\"")
            }
        }
        return base
    }
}
