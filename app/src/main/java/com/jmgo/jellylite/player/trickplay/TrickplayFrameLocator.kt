package com.jmgo.jellylite.player.trickplay

import com.jmgo.jellylite.core.network.dto.TrickplayInfoDto

/**
 * Trickplay 拼图坐标计算器（DESIGN §3.2-H）。
 */
object TrickplayFrameLocator {

    fun locate(info: TrickplayInfoDto, positionMs: Long): TrickplayFrame? {
        TODO("M1: 按 n=positionMs/Interval, tileIndex=n/(TileWidth*TileHeight) 计算拼图序号与裁剪坐标 (DESIGN §3.2-H)")
    }
}
