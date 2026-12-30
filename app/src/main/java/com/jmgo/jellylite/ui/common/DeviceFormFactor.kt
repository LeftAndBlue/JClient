package com.jmgo.jellylite.ui.common

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

/**
 * 设备形态与自适应断点工具（兼容 Android TV 遥控器与手机触屏横竖屏）。
 */
object DeviceFormFactor {

    private const val COMPACT_WIDTH_DP = 600
    private const val DEFAULT_CARD_WIDTH_DP = 144
    private const val LANDSCAPE_CARD_WIDTH_DP = 224
    private const val ALBUM_CARD_WIDTH_DP = 176

    fun isTv(context: Context): Boolean {
        val uiMode = context.getSystemService(UiModeManager::class.java)
        val isTvMode = uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasTouch = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        return isTvMode || !hasTouch
    }

    fun isCompactWidth(context: Context): Boolean =
        context.resources.configuration.screenWidthDp < COMPACT_WIDTH_DP

    fun calculatePosterGridSpan(
        screenWidthDp: Int,
        horizontalPaddingDp: Int = 32,
        cardWidthDp: Int = DEFAULT_CARD_WIDTH_DP
    ): Int = ((screenWidthDp - horizontalPaddingDp) / cardWidthDp).coerceIn(2, 7)

    fun posterGridSpan(
        context: Context,
        horizontalPaddingDp: Int = 32
    ): Int = calculatePosterGridSpan(
        screenWidthDp = context.resources.configuration.screenWidthDp,
        horizontalPaddingDp = horizontalPaddingDp
    )

    fun calculateLandscapeGridSpan(
        screenWidthDp: Int,
        horizontalPaddingDp: Int = 48
    ): Int = ((screenWidthDp - horizontalPaddingDp) / LANDSCAPE_CARD_WIDTH_DP).coerceIn(2, 5)

    fun landscapeGridSpan(
        context: Context,
        horizontalPaddingDp: Int = 48
    ): Int = calculateLandscapeGridSpan(
        screenWidthDp = context.resources.configuration.screenWidthDp,
        horizontalPaddingDp = horizontalPaddingDp
    )

    fun calculateAlbumGridSpan(
        screenWidthDp: Int,
        horizontalPaddingDp: Int = 48
    ): Int = ((screenWidthDp - horizontalPaddingDp) / ALBUM_CARD_WIDTH_DP).coerceIn(2, 6)

    fun albumGridSpan(
        context: Context,
        horizontalPaddingDp: Int = 48
    ): Int = calculateAlbumGridSpan(
        screenWidthDp = context.resources.configuration.screenWidthDp,
        horizontalPaddingDp = horizontalPaddingDp
    )
}
