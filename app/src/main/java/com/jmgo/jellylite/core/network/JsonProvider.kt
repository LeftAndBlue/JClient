package com.jmgo.jellylite.core.network

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * 全局 kotlinx.serialization JSON 配置（DESIGN §1.1）。
 */
object JsonProvider {

    @OptIn(ExperimentalSerializationApi::class)
    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
}
