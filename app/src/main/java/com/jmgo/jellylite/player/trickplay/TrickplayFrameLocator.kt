package com.jmgo.jellylite.player.trickplay

import com.jmgo.jellylite.core.network.dto.TrickplayInfoDto

/**
 * Trickplay 拼图坐标计算器（DESIGN §3.2-H）。
 */
object TrickplayFrameLocator {

    fun locate(info: TrickplayInfoDto, positionMs: Long): TrickplayFrame? {
        val width = info.width ?: return null
        val height = info.height ?: return null
        val tileWidth = info.tileWidth ?: return null
        val tileHeight = info.tileHeight ?: return null
        val interval = info.interval ?: return null
        if (width <= 0 || height <= 0 || tileWidth <= 0 || tileHeight <= 0 || interval <= 0) {
            return null
        }

        val safePosMs = positionMs.coerceAtLeast(0L)
        var frameIndex = (safePosMs / interval).toInt()
        val count = info.thumbnailCount ?: 0
        if (count > 0 && frameIndex >= count) {
            frameIndex = count - 1
        }

        val perTile = tileWidth * tileHeight
        val tileIndex = frameIndex / perTile
        val inTile = frameIndex % perTile
        val col = inTile % tileWidth
        val row = inTile / tileWidth

        return TrickplayFrame(
            tileIndex = tileIndex,
            cropX = col * width,
            cropY = row * height,
            width = width,
            height = height
        )
    }
}
