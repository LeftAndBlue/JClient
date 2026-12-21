package com.jmgo.jellylite.ui.home

import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.dto.BaseItemDto

/**
 * 首页图片与媒体库货架纯逻辑解析器。
 */
object HomeImageResolver {

    private val EXCLUDED_SHELF_COLLECTION_TYPES = setOf(
        "livetv",
        "playlists",
        "books",
        "folders"
    )

    fun resolveLandscapeImageUrl(serverUrl: String, item: BaseItemDto): String? {
        item.imageTags?.get("Thumb")?.takeIf { it.isNotBlank() }?.let { tag ->
            return ImageUrlBuilder.thumb(serverUrl, item.id, tag, fillWidth = 560, quality = 78)
        }
        val parentThumbId = item.parentThumbItemId?.takeIf { it.isNotBlank() }
        val parentThumbTag = item.parentThumbImageTag?.takeIf { it.isNotBlank() }
        if (parentThumbId != null && parentThumbTag != null) {
            return ImageUrlBuilder.thumb(serverUrl, parentThumbId, parentThumbTag, fillWidth = 560, quality = 78)
        }
        val seriesId = item.seriesId?.takeIf { it.isNotBlank() }
        val seriesThumbTag = item.seriesThumbImageTag?.takeIf { it.isNotBlank() }
        if (seriesId != null && seriesThumbTag != null) {
            return ImageUrlBuilder.thumb(serverUrl, seriesId, seriesThumbTag, fillWidth = 560, quality = 78)
        }
        item.backdropImageTags?.firstOrNull { it.isNotBlank() }?.let { tag ->
            return ImageUrlBuilder.backdrop(serverUrl, item.id, tag, index = 0, fillWidth = 560, quality = 78)
        }
        val parentBackdropTag = item.parentBackdropImageTags?.firstOrNull { it.isNotBlank() }
        val parentBackdropTargetId = item.parentBackdropItemId?.takeIf { it.isNotBlank() } ?: seriesId
        if (parentBackdropTag != null && parentBackdropTargetId != null) {
            return ImageUrlBuilder.backdrop(
                serverUrl,
                parentBackdropTargetId,
                parentBackdropTag,
                index = 0,
                fillWidth = 560,
                quality = 78
            )
        }
        val ownPrimaryTag = item.imageTags?.get("Primary")?.takeIf { it.isNotBlank() }
        if (item.type.equals("Episode", ignoreCase = true) && ownPrimaryTag != null) {
            return ImageUrlBuilder.primary(serverUrl, item.id, ownPrimaryTag, fillWidth = 560, quality = 78)
        }
        if (ownPrimaryTag != null) {
            return ImageUrlBuilder.primary(serverUrl, item.id, ownPrimaryTag, fillWidth = 420, quality = 78)
        }
        val seriesPrimaryTag = item.seriesPrimaryImageTag?.takeIf { it.isNotBlank() }
        if (seriesId != null && seriesPrimaryTag != null) {
            return ImageUrlBuilder.primary(serverUrl, seriesId, seriesPrimaryTag, fillWidth = 420, quality = 78)
        }
        return null
    }

    fun resolvePosterImageUrl(serverUrl: String, item: BaseItemDto): String? {
        item.imageTags?.get("Primary")?.takeIf { it.isNotBlank() }?.let { tag ->
            return ImageUrlBuilder.primary(serverUrl, item.id, tag, fillWidth = 360, quality = 78)
        }
        val seriesId = item.seriesId?.takeIf { it.isNotBlank() }
        val seriesPrimaryTag = item.seriesPrimaryImageTag?.takeIf { it.isNotBlank() }
        if (item.type.equals("Episode", ignoreCase = true) && seriesId != null && seriesPrimaryTag != null) {
            return ImageUrlBuilder.primary(serverUrl, seriesId, seriesPrimaryTag, fillWidth = 360, quality = 78)
        }
        return null
    }

    fun resolveAmbientBackdropUrl(serverUrl: String, candidates: List<BaseItemDto>): String? {
        for (item in candidates) {
            item.backdropImageTags?.firstOrNull { it.isNotBlank() }?.let { tag ->
                return ImageUrlBuilder.backdrop(
                    serverUrl = serverUrl,
                    itemId = item.id,
                    tag = tag,
                    index = 0,
                    fillWidth = 1280,
                    quality = 55
                )
            }
            val parentBackdropTag = item.parentBackdropImageTags?.firstOrNull { it.isNotBlank() }
            val parentBackdropTargetId = item.parentBackdropItemId?.takeIf { it.isNotBlank() }
                ?: item.seriesId?.takeIf { it.isNotBlank() }
            if (parentBackdropTag != null && parentBackdropTargetId != null) {
                return ImageUrlBuilder.backdrop(
                    serverUrl = serverUrl,
                    itemId = parentBackdropTargetId,
                    tag = parentBackdropTag,
                    index = 0,
                    fillWidth = 1280,
                    quality = 55
                )
            }
        }
        return null
    }

    fun isHomeShelfLibrary(view: BaseItemDto): Boolean {
        val type = view.collectionType?.trim()?.lowercase() ?: return true
        return type !in EXCLUDED_SHELF_COLLECTION_TYPES
    }
}
