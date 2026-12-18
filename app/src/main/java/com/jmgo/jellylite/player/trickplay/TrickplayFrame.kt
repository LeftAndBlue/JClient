package com.jmgo.jellylite.player.trickplay

/**
 * 进度条预览帧定位结果（DESIGN §3.2-H）。
 */
data class TrickplayFrame(
    val tileIndex: Int,
    val cropX: Int,
    val cropY: Int,
    val width: Int,
    val height: Int
)
