package com.jmgo.jellylite.core.image

/**
 * Jellyfin 封面、演员头像与详情背景图片 URL 构造器（DESIGN §3.2-G & §2）。
 * 统一强制 format=WebP 与质量上限，并携带 tag 以命中 Coil 磁盘缓存。
 */
object ImageUrlBuilder {

    fun primary(
        serverUrl: String,
        itemId: String,
        tag: String? = null,
        fillWidth: Int = 300,
        quality: Int = 75
    ): String {
        val base = serverUrl.trimEnd('/')
        return buildString {
            append(base)
            append("/Items/").append(itemId)
            append("/Images/Primary?fillWidth=").append(fillWidth)
            append("&quality=").append(quality)
            append("&format=WebP")
            if (!tag.isNullOrBlank()) {
                append("&tag=").append(tag)
            }
        }
    }

    fun thumb(
        serverUrl: String,
        itemId: String,
        tag: String? = null,
        fillWidth: Int = 560,
        quality: Int = 78
    ): String {
        val base = serverUrl.trimEnd('/')
        return buildString {
            append(base)
            append("/Items/").append(itemId)
            append("/Images/Thumb?fillWidth=").append(fillWidth)
            append("&quality=").append(quality)
            append("&format=WebP")
            if (!tag.isNullOrBlank()) {
                append("&tag=").append(tag)
            }
        }
    }

    fun person(
        serverUrl: String,
        personId: String,
        tag: String? = null,
        fillWidth: Int = 160,
        quality: Int = 75
    ): String = primary(
        serverUrl = serverUrl,
        itemId = personId,
        tag = tag,
        fillWidth = fillWidth,
        quality = quality
    )

    fun userAvatar(
        serverUrl: String,
        userId: String,
        tag: String? = null,
        fillWidth: Int = 120,
        quality: Int = 80
    ): String {
        val base = serverUrl.trimEnd('/')
        return buildString {
            append(base)
            append("/Users/").append(userId)
            append("/Images/Primary?fillWidth=").append(fillWidth)
            append("&quality=").append(quality)
            append("&format=WebP")
            if (!tag.isNullOrBlank()) {
                append("&tag=").append(tag)
            }
        }
    }

    fun backdrop(
        serverUrl: String,
        itemId: String,
        tag: String? = null,
        index: Int = 0,
        fillWidth: Int = 1280,
        quality: Int = 60
    ): String {
        val base = serverUrl.trimEnd('/')
        return buildString {
            append(base)
            append("/Items/").append(itemId)
            append("/Images/Backdrop/").append(index)
            append("?fillWidth=").append(fillWidth)
            append("&quality=").append(quality)
            append("&format=WebP")
            if (!tag.isNullOrBlank()) {
                append("&tag=").append(tag)
            }
        }
    }

    fun logo(
        serverUrl: String,
        itemId: String,
        tag: String? = null,
        maxWidth: Int = 640,
        maxHeight: Int = 180,
        quality: Int = 85
    ): String {
        val base = serverUrl.trimEnd('/')
        return buildString {
            append(base)
            append("/Items/").append(itemId)
            append("/Images/Logo?maxWidth=").append(maxWidth)
            append("&maxHeight=").append(maxHeight)
            append("&quality=").append(quality)
            append("&format=WebP")
            if (!tag.isNullOrBlank()) {
                append("&tag=").append(tag)
            }
        }
    }

    fun chapter(
        serverUrl: String,
        itemId: String,
        chapterIndex: Int,
        tag: String? = null,
        fillWidth: Int = 360,
        quality: Int = 75
    ): String {
        val base = serverUrl.trimEnd('/')
        return buildString {
            append(base)
            append("/Items/").append(itemId)
            append("/Images/Chapter/").append(chapterIndex)
            append("?fillWidth=").append(fillWidth)
            append("&quality=").append(quality)
            append("&format=WebP")
            if (!tag.isNullOrBlank()) {
                append("&tag=").append(tag)
            }
        }
    }
}
