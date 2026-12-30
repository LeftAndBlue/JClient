package com.jmgo.jellylite.player.subtitle

import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.RelativeSizeSpan
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi

/**
 * 统一字幕 Cue 归一化引擎：
 * 1. 合并同一时刻共处底部（或顶部）的多条双语字幕为单个多行 Cue，消除 Media3 CanvasSubtitleOutput 重叠绘制；
 * 2. 清除底部 Cue 写死的 `line`，使播放页「字幕垂直位置（上移/下移）」的 bottomPaddingFraction 始终生效；
 * 3. 剥离背景色与内嵌字号 Span，确保字号、描边/阴影/底框样式调节所见即所得。
 */
@OptIn(markerClass = [UnstableApi::class])
object SubtitleCueNormalizer {

    fun fromParsedCues(cues: List<ParsedSubtitleCue>): List<Cue> {
        if (cues.isEmpty()) return emptyList()
        val topLines = ArrayList<String>(2)
        val bottomLines = ArrayList<String>(3)
        val seenTop = LinkedHashSet<String>()
        val seenBottom = LinkedHashSet<String>()

        for (cue in cues) {
            val trimmed = cue.text.trim()
            if (trimmed.isEmpty()) continue
            if (cue.isTopAligned) {
                if (seenTop.add(trimmed)) topLines += trimmed
            } else {
                if (seenBottom.add(trimmed)) bottomLines += trimmed
            }
        }

        val result = ArrayList<Cue>(2)
        if (topLines.isNotEmpty()) {
            result += Cue.Builder()
                .setText(topLines.joinToString("\n"))
                .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLine(0.06f, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_START)
                .setPosition(Cue.DIMEN_UNSET)
                .setPositionAnchor(Cue.TYPE_UNSET)
                .setSize(Cue.DIMEN_UNSET)
                .clearWindowColor()
                .build()
        }
        if (bottomLines.isNotEmpty()) {
            result += Cue.Builder()
                .setText(bottomLines.joinToString("\n"))
                .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
                .setLineAnchor(Cue.TYPE_UNSET)
                .setPosition(Cue.DIMEN_UNSET)
                .setPositionAnchor(Cue.TYPE_UNSET)
                .setSize(Cue.DIMEN_UNSET)
                .clearWindowColor()
                .build()
        }
        return result
    }

    fun normalizeCues(cues: List<Cue>): List<Cue> {
        if (cues.isEmpty()) return cues

        val passthrough = mutableListOf<Cue>()
        val bottomGroup = mutableListOf<Cue>()
        val topGroup = mutableListOf<Cue>()

        for (raw in cues) {
            if (raw.bitmap != null) {
                passthrough += raw
                continue
            }
            val cleaned = stripCueBackgroundAndSizes(raw)
            val text = cleaned.text
            if (text.isNullOrBlank()) continue

            val centered = cleaned.verticalType == Cue.TYPE_UNSET &&
                (cleaned.position == Cue.DIMEN_UNSET || cleaned.position in 0.30f..0.70f)
            if (!centered) {
                passthrough += cleaned
                continue
            }

            val isTop = (cleaned.lineType == Cue.LINE_TYPE_FRACTION &&
                cleaned.line != Cue.DIMEN_UNSET &&
                cleaned.line <= 0.45f) ||
                (cleaned.lineType == Cue.LINE_TYPE_NUMBER &&
                    cleaned.line != Cue.DIMEN_UNSET &&
                    cleaned.line >= 0f)
            if (isTop) {
                topGroup += cleaned
            } else {
                bottomGroup += cleaned
            }
        }

        val result = ArrayList<Cue>(passthrough.size + 2)
        result.addAll(passthrough)

        if (topGroup.isNotEmpty()) {
            val mergedTop = mergeCueTextsTopToBottom(topGroup)
            if (mergedTop.isNotEmpty()) {
                val anchorLine = if (topGroup.size == 1 && topGroup[0].line != Cue.DIMEN_UNSET) {
                    topGroup[0].line
                } else {
                    0.06f
                }
                val anchorLineType = if (topGroup.size == 1 && topGroup[0].line != Cue.DIMEN_UNSET) {
                    topGroup[0].lineType
                } else {
                    Cue.LINE_TYPE_FRACTION
                }
                result += Cue.Builder()
                    .setText(mergedTop)
                    .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLine(anchorLine, anchorLineType)
                    .setLineAnchor(Cue.ANCHOR_TYPE_START)
                    .setPosition(Cue.DIMEN_UNSET)
                    .setPositionAnchor(Cue.TYPE_UNSET)
                    .setSize(Cue.DIMEN_UNSET)
                    .clearWindowColor()
                    .build()
            }
        }

        if (bottomGroup.isNotEmpty()) {
            val mergedBottom = mergeCueTextsTopToBottom(bottomGroup)
            if (mergedBottom.isNotEmpty()) {
                result += Cue.Builder()
                    .setText(mergedBottom)
                    .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
                    .setLineAnchor(Cue.TYPE_UNSET)
                    .setPosition(Cue.DIMEN_UNSET)
                    .setPositionAnchor(Cue.TYPE_UNSET)
                    .setSize(Cue.DIMEN_UNSET)
                    .clearWindowColor()
                    .build()
            }
        }

        return result
    }

    fun stripCueBackgrounds(cues: List<Cue>): List<Cue> {
        if (cues.isEmpty()) return cues
        return cues.map(::stripCueBackground)
    }

    fun stripCueBackground(cue: Cue): Cue {
        val text = cue.text
        val cleanedText: CharSequence? = if (text is Spanned) {
            val bgSpans = text.getSpans(0, text.length, BackgroundColorSpan::class.java)
            if (bgSpans.isNotEmpty()) {
                SpannableStringBuilder(text).apply {
                    bgSpans.forEach { removeSpan(it) }
                }
            } else {
                text
            }
        } else {
            text
        }
        if (!cue.windowColorSet && cleanedText === text) {
            return cue
        }
        val builder = cue.buildUpon().clearWindowColor()
        if (cleanedText != null && cleanedText !== text) {
            builder.setText(cleanedText)
        }
        return builder.build()
    }

    private fun mergeCueTextsTopToBottom(group: List<Cue>): CharSequence {
        val ordered = group.sortedBy { cue ->
            when {
                cue.line == Cue.DIMEN_UNSET -> 100f
                cue.lineType == Cue.LINE_TYPE_FRACTION -> cue.line
                cue.lineType == Cue.LINE_TYPE_NUMBER -> 10f + cue.line
                else -> 100f
            }
        }
        val lines = ArrayList<CharSequence>(ordered.size)
        val seenLines = LinkedHashSet<String>()
        var hasSpanned = false
        for (cue in ordered) {
            val cs = cue.text ?: continue
            val trimmedStr = cs.toString().trim()
            if (trimmedStr.isEmpty() || !seenLines.add(trimmedStr)) continue
            if (cs is Spanned) {
                hasSpanned = true
                lines += cs.trim()
            } else {
                lines += trimmedStr
            }
        }
        if (lines.isEmpty()) return ""
        if (lines.size == 1) return lines[0]
        if (!hasSpanned) {
            return lines.joinToString("\n")
        }
        val sb = SpannableStringBuilder()
        lines.forEachIndexed { idx, line ->
            if (idx > 0) sb.append('\n')
            sb.append(line)
        }
        return sb
    }

    private fun stripCueBackgroundAndSizes(cue: Cue): Cue {
        val base = stripCueBackground(cue)
        val text = base.text
        val cleanedText: CharSequence? = if (text is Spanned) {
            val sizeSpans = text.getSpans(0, text.length, AbsoluteSizeSpan::class.java).toList() +
                text.getSpans(0, text.length, RelativeSizeSpan::class.java).toList()
            if (sizeSpans.isNotEmpty()) {
                SpannableStringBuilder(text).apply {
                    sizeSpans.forEach { removeSpan(it) }
                }
            } else {
                text
            }
        } else {
            text
        }
        if (cleanedText === text && base.textSize == Cue.DIMEN_UNSET) {
            return base
        }
        val builder = base.buildUpon().setTextSize(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
        if (cleanedText != null && cleanedText !== text) {
            builder.setText(cleanedText)
        }
        return builder.build()
    }
}
