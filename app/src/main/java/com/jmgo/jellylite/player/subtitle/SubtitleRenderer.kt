package com.jmgo.jellylite.player.subtitle

import android.graphics.Color
import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.jmgo.jellylite.core.settings.SubtitleBackgroundStyle
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig

/**
 * 统一字幕渲染器（封装 Media3 SubtitleView 样式配置、立即重绘与 Cue 投递）。
 * 支持 ExoPlayer 内嵌轨道与异步 HTTP 侧车字幕共用的统一外观渲染。
 */
@OptIn(markerClass = [UnstableApi::class])
class SubtitleRenderer {

    private var subtitleView: SubtitleView? = null
    private var currentStyle: SubtitleStyleConfig = SubtitleStyleConfig.DEFAULT
    private var lastNormalizedCues: List<Cue> = emptyList()

    fun attach(view: SubtitleView?) {
        subtitleView = view
        if (view != null) {
            applyStyleInternal(view)
        }
    }

    fun detach() {
        subtitleView?.setCues(emptyList())
        subtitleView = null
    }

    fun setStyle(style: SubtitleStyleConfig) {
        currentStyle = style
        subtitleView?.let { applyStyleInternal(it) }
    }

    fun currentStyle(): SubtitleStyleConfig = currentStyle

    fun renderRawCues(rawCues: List<Cue>) {
        val normalized = SubtitleCueNormalizer.normalizeCues(rawCues)
        renderNormalizedCues(normalized)
    }

    fun renderNormalizedCues(cues: List<Cue>) {
        lastNormalizedCues = cues
        subtitleView?.setCues(cues)
    }

    fun clear() {
        lastNormalizedCues = emptyList()
        subtitleView?.setCues(emptyList())
    }

    private fun applyStyleInternal(view: SubtitleView) {
        val style = currentStyle
        view.setFractionalTextSize(BASE_SUBTITLE_TEXT_FRACTION * style.scale.toFloat())
        view.setBottomPaddingFraction(SubtitleStyleConfig.exoBottomPaddingFraction(style.bottomPosition))
        view.setApplyEmbeddedFontSizes(false)
        view.setApplyEmbeddedStyles(false)

        val (bgColor, edgeType, edgeColor) = when (style.backgroundStyle) {
            SubtitleBackgroundStyle.OUTLINE -> Triple(
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                0xF2000000.toInt()
            )
            SubtitleBackgroundStyle.SHADOW -> Triple(
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                0xD9000000.toInt()
            )
            SubtitleBackgroundStyle.TRANSLUCENT_BOX -> Triple(
                0x9E080A0E.toInt(),
                CaptionStyleCompat.EDGE_TYPE_NONE,
                Color.TRANSPARENT
            )
        }
        val typeface = Typeface.create(
            "sans-serif-medium",
            if (style.bold) Typeface.BOLD else Typeface.NORMAL
        )
        view.setStyle(
            CaptionStyleCompat(
                style.textColor.argb,
                bgColor,
                Color.TRANSPARENT,
                edgeType,
                edgeColor,
                typeface
            )
        )
        view.setCues(lastNormalizedCues)
        view.requestLayout()
        view.invalidate()
    }

    companion object {
        private const val BASE_SUBTITLE_TEXT_FRACTION = 0.050f

        val NO_BACKGROUND_CAPTION_STYLE = CaptionStyleCompat(
            Color.WHITE,
            Color.TRANSPARENT,
            Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            Color.BLACK,
            null
        )
    }
}
