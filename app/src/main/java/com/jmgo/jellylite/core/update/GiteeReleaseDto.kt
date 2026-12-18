package com.jmgo.jellylite.core.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Gitee OpenAPI v5 Releases 返回体（DESIGN §7）。
 */
@Serializable
data class GiteeReleaseDto(
    @SerialName("tag_name") val tagName: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("assets") val assets: List<GiteeAssetDto>? = null
)

@Serializable
data class GiteeAssetDto(
    @SerialName("name") val name: String? = null,
    @SerialName("browser_download_url") val browserDownloadUrl: String? = null
)
