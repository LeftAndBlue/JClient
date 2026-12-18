package com.jmgo.jellylite.core.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * GitHub REST API Releases 返回体。
 */
@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("assets") val assets: List<GitHubAssetDto>? = null
)

@Serializable
data class GitHubAssetDto(
    @SerialName("name") val name: String? = null,
    @SerialName("browser_download_url") val browserDownloadUrl: String? = null
)
