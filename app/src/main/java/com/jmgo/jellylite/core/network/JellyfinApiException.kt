package com.jmgo.jellylite.core.network

import java.io.IOException

/**
 * Jellyfin HTTP 非 2xx 响应异常（DESIGN §3.2）。
 */
class JellyfinApiException(
    val code: Int,
    message: String
) : IOException("HTTP $code: $message")
