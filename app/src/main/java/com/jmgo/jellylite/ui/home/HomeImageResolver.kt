package com.jmgo.jellylite.ui.home

import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.dto.BaseItemDto

enum class HeroSource {
    RESUME,
    NEXT_UP,
    FEATURED,
    LATEST
}

/**
 * 首页图片与媒体库货架纯逻辑解析器。
 */
object HomeImageResolver {

    private val EXCLUDED_SHELF_COLLECTION_TYPES = setOf(
        "livetv",
        "playlists",
        "books",
        "folders",
        "boxsets"
    )

    private val EXCLUDED_SHELF_VIEW_NAMES = setOf(
        "合集",
        "collections"
    )

    private val HERO_VIDEO_TYPES = setOf(
        "movie",
        "series",
        "episode"
    )

    fun resolveLogoUrl(serverUrl: String, item: BaseItemDto): String? {
        item.imageTags?.get("Logo")?.takeIf { it.isNotBlank() }?.let { tag ->
            return ImageUrlBuilder.logo(serverUrl, item.id, tag)
        }
        val parentLogoTag = item.parentLogoImageTag?.takeIf { it.isNotBlank() }
        val parentLogoId = item.parentLogoItemId?.takeIf { it.isNotBlank() }
            ?: item.seriesId?.takeIf { it.isNotBlank() }
        if (parentLogoTag != null && parentLogoId != null) {
            return ImageUrlBuilder.logo(serverUrl, parentLogoId, parentLogoTag)
        }
        return null
    }

    fun resolveHeroBackdropUrl(serverUrl: String, item: BaseItemDto): String? {
        item.backdropImageTags?.firstOrNull { it.isNotBlank() }?.let { tag ->
            return ImageUrlBuilder.backdrop(
                serverUrl = serverUrl,
                itemId = item.id,
                tag = tag,
                index = 0,
                fillWidth = 1440,
                quality = 78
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
                fillWidth = 1440,
                quality = 78
            )
        }
        return resolveLandscapeImageUrl(serverUrl, item)
    }

    /**
     * 按「继续观看 → 追剧下一集 → 高分精选 → 最新入库」优先选出带高清横图的首焦影视条目。
     * 进页仅执行一次，保证不随遥控器焦点切换全屏大图。
     */
    fun pickHeroCandidate(
        resume: List<BaseItemDto>,
        nextUp: List<BaseItemDto>,
        topRated: List<BaseItemDto>,
        latest: List<BaseItemDto>
    ): Pair<BaseItemDto, HeroSource>? {
        val groups = listOf(
            resume to HeroSource.RESUME,
            nextUp to HeroSource.NEXT_UP,
            topRated to HeroSource.FEATURED,
            latest to HeroSource.LATEST
        )
        // 第一轮：优先挑拥有 Backdrop / ParentBackdrop / Thumb 横图的影视条目
        for ((list, source) in groups) {
            val match = list.firstOrNull { isHeroVideoItem(it) && hasWideArtwork(it) }
            if (match != null) return match to source
        }
        // 第二轮：兜底挑首个影视条目
        for ((list, source) in groups) {
            val match = list.firstOrNull { isHeroVideoItem(it) }
            if (match != null) return match to source
        }
        return null
    }

    private fun isHeroVideoItem(item: BaseItemDto): Boolean {
        val type = item.type?.trim()?.lowercase() ?: return false
        return type in HERO_VIDEO_TYPES
    }

    private fun hasWideArtwork(item: BaseItemDto): Boolean {
        return !item.backdropImageTags.isNullOrEmpty() ||
            !item.parentBackdropImageTags.isNullOrEmpty() ||
            !item.imageTags?.get("Thumb").isNullOrBlank() ||
            !item.parentThumbImageTag.isNullOrBlank() ||
            !item.seriesThumbImageTag.isNullOrBlank()
    }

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
        if (view.type.equals("BoxSet", ignoreCase = true) ||
            view.type.equals("ManualPlaylistsFolder", ignoreCase = true)
        ) {
            return false
        }
        val normalizedName = view.name?.trim()?.lowercase()
        if (normalizedName != null && normalizedName in EXCLUDED_SHELF_VIEW_NAMES) {
            return false
        }
        val type = view.collectionType?.trim()?.lowercase() ?: return true
        return type !in EXCLUDED_SHELF_COLLECTION_TYPES
    }
}
