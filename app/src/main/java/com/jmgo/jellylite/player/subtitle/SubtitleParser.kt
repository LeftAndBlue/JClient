package com.jmgo.jellylite.player.subtitle

import java.util.Locale

/**
 * 纯 Kotlin 轻量多格式字幕解析器：支持 WebVTT (.vtt)、SubRip (.srt) 与 ASS/SSA (.ass/.ssa)。
 *
 * 特性：
 * - 零 Android 框架依赖，可在 IO 线程异步解析并完整支持 JVM 单元测试；
 * - 清洗 HTML/VTT 标签、ASS 覆盖指令与矢量绘图指令（`\p1`），防止乱码文本渗出；
 * - 识别顶部对齐标记（VTT `line:0..40%`、ASS `{\an7|8|9}`），配合 [SubtitleCueNormalizer] 实现双语不重叠。
 */
object SubtitleParser {

    private val VTT_TIMING_REGEX = Regex(
        """^\s*((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{1,3})\s*-->\s*((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{1,3})(.*)$"""
    )
    private val VTT_LINE_SETTING_REGEX = Regex("""(?i)\bline:(-?\d+(?:\.\d+)?)(%)?""")
    private val HTML_TAG_REGEX = Regex("""</?(?:[a-zA-Z][a-zA-Z0-9._-]*)(?:\s[^>]*)?>""")
    private val VTT_TIMESTAMP_TAG_REGEX = Regex("""<\d{2}:\d{2}(?::\d{2})?\.\d{3}>""")
    private val ASS_DRAWING_BLOCK_REGEX = Regex("""\{[^}]*\\p[1-9]\b[^}]*\}[^{]*(?:\{[^}]*\\p0\b[^}]*\})?""")
    private val ASS_TAG_BLOCK_REGEX = Regex("""\{[^}]*\}""")
    private val TOP_ALIGNMENT_TAG_REGEX = Regex("""(?i)\\an[789]\b|\\a[567]\b""")
    private val MULTI_BLANK_LINE_REGEX = Regex("""\n{3,}""")

    fun parse(rawContent: String, formatHint: String? = null): ParsedSubtitleDocument {
        if (rawContent.isBlank()) return ParsedSubtitleDocument.EMPTY
        val normalized = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val detected = detectFormat(normalized, formatHint)
        val cues = when (detected) {
            "vtt" -> parseVtt(normalized)
            "ass" -> parseAss(normalized)
            else -> parseSrt(normalized)
        }
        val sorted = cues
            .filter { it.endMs > it.startMs && it.text.isNotBlank() }
            .sortedWith(compareBy<ParsedSubtitleCue> { it.startMs }.thenBy { it.endMs })
        return ParsedSubtitleDocument(format = detected, cues = sorted)
    }

    internal fun detectFormat(content: String, formatHint: String?): String {
        val hint = formatHint?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val head = content.take(512).trimStart()
        return when {
            head.startsWith("WEBVTT", ignoreCase = true) -> "vtt"
            head.contains("[Script Info]", ignoreCase = true) ||
                head.contains("[Events]", ignoreCase = true) ||
                head.contains("\nDialogue:", ignoreCase = true) ||
                head.startsWith("Dialogue:", ignoreCase = true) -> "ass"
            hint == "vtt" || hint == "webvtt" -> "vtt"
            hint == "ass" || hint == "ssa" -> "ass"
            hint == "srt" || hint == "subrip" -> "srt"
            else -> "srt"
        }
    }

    private fun parseVtt(content: String): List<ParsedSubtitleCue> {
        val lines = content.split('\n')
        val cues = ArrayList<ParsedSubtitleCue>(256)
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty() ||
                line.startsWith("WEBVTT", ignoreCase = true) ||
                line.startsWith("NOTE", ignoreCase = true) ||
                line.startsWith("STYLE", ignoreCase = true) ||
                line.startsWith("REGION", ignoreCase = true)
            ) {
                // 跳过整个块直到空行
                if (line.startsWith("NOTE", ignoreCase = true) ||
                    line.startsWith("STYLE", ignoreCase = true) ||
                    line.startsWith("REGION", ignoreCase = true)
                ) {
                    i++
                    while (i < lines.size && lines[i].isNotBlank()) i++
                } else {
                    i++
                }
                continue
            }

            val match = VTT_TIMING_REGEX.matchEntire(line)
            if (match == null) {
                i++
                continue
            }
            val startMs = parseTimestampMs(match.groupValues[1])
            val endMs = parseTimestampMs(match.groupValues[2])
            val settings = match.groupValues[3]
            val isTop = isTopVttSetting(settings)

            i++
            val textLines = ArrayList<String>(3)
            while (i < lines.size && lines[i].isNotBlank()) {
                textLines += lines[i]
                i++
            }
            if (startMs >= 0L && endMs > startMs && textLines.isNotEmpty()) {
                val rawText = textLines.joinToString("\n")
                val topByTag = TOP_ALIGNMENT_TAG_REGEX.containsMatchIn(rawText)
                val cleaned = cleanSubtitleText(rawText)
                if (cleaned.isNotEmpty()) {
                    cues += ParsedSubtitleCue(
                        startMs = startMs,
                        endMs = endMs,
                        text = cleaned,
                        isTopAligned = isTop || topByTag
                    )
                }
            }
        }
        return cues
    }

    private fun parseSrt(content: String): List<ParsedSubtitleCue> {
        val lines = content.split('\n')
        val cues = ArrayList<ParsedSubtitleCue>(256)
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val match = VTT_TIMING_REGEX.matchEntire(line)
            if (match == null) {
                i++
                continue
            }
            val startMs = parseTimestampMs(match.groupValues[1])
            val endMs = parseTimestampMs(match.groupValues[2])
            i++
            val textLines = ArrayList<String>(3)
            while (i < lines.size && lines[i].isNotBlank()) {
                textLines += lines[i]
                i++
            }
            if (startMs >= 0L && endMs > startMs && textLines.isNotEmpty()) {
                val rawText = textLines.joinToString("\n")
                val topByTag = TOP_ALIGNMENT_TAG_REGEX.containsMatchIn(rawText)
                val cleaned = cleanSubtitleText(rawText)
                if (cleaned.isNotEmpty()) {
                    cues += ParsedSubtitleCue(
                        startMs = startMs,
                        endMs = endMs,
                        text = cleaned,
                        isTopAligned = topByTag
                    )
                }
            }
        }
        return cues
    }

    private fun parseAss(content: String): List<ParsedSubtitleCue> {
        val lines = content.split('\n')
        val cues = ArrayList<ParsedSubtitleCue>(256)
        var inEvents = false
        var startIdx = 1
        var endIdx = 2
        var textIdx = 9
        var columnCount = 10

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(";")) continue
            if (line.startsWith("[")) {
                inEvents = line.equals("[Events]", ignoreCase = true)
                continue
            }
            if (!inEvents && !line.startsWith("Dialogue:", ignoreCase = true)) continue

            if (line.startsWith("Format:", ignoreCase = true)) {
                val cols = line.substringAfter(':').split(',').map { it.trim().lowercase(Locale.ROOT) }
                columnCount = cols.size
                cols.indexOf("start").takeIf { it >= 0 }?.let { startIdx = it }
                cols.indexOf("end").takeIf { it >= 0 }?.let { endIdx = it }
                cols.indexOf("text").takeIf { it >= 0 }?.let { textIdx = it }
                continue
            }

            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val payload = line.substringAfter(':').trimStart()
            val parts = splitAssDialogue(payload, columnCount.coerceAtLeast(textIdx + 1))
            val startRaw = parts.getOrNull(startIdx)?.trim() ?: continue
            val endRaw = parts.getOrNull(endIdx)?.trim() ?: continue
            val textRaw = parts.getOrNull(textIdx) ?: continue

            val startMs = parseAssTimestampMs(startRaw)
            val endMs = parseAssTimestampMs(endRaw)
            if (startMs < 0L || endMs <= startMs) continue

            val topByTag = TOP_ALIGNMENT_TAG_REGEX.containsMatchIn(textRaw)
            val cleaned = cleanAssText(textRaw)
            if (cleaned.isNotEmpty()) {
                cues += ParsedSubtitleCue(
                    startMs = startMs,
                    endMs = endMs,
                    text = cleaned,
                    isTopAligned = topByTag
                )
            }
        }
        return cues
    }

    private fun splitAssDialogue(payload: String, maxFields: Int): List<String> {
        val result = ArrayList<String>(maxFields)
        var start = 0
        var fields = 0
        var idx = 0
        while (idx < payload.length && fields < maxFields - 1) {
            if (payload[idx] == ',') {
                result += payload.substring(start, idx)
                start = idx + 1
                fields++
            }
            idx++
        }
        result += payload.substring(start)
        return result
    }

    private fun isTopVttSetting(settings: String): Boolean {
        if (settings.isBlank()) return false
        val m = VTT_LINE_SETTING_REGEX.find(settings) ?: return false
        val value = m.groupValues[1].toFloatOrNull() ?: return false
        val isPercent = m.groupValues[2] == "%"
        return if (isPercent) value in 0f..40f else value >= 0f && value <= 4f
    }

    private fun cleanAssText(raw: String): String {
        val withoutDrawing = ASS_DRAWING_BLOCK_REGEX.replace(raw, "")
        val withNewlines = withoutDrawing
            .replace("\\N", "\n")
            .replace("\\n", "\n")
            .replace("\\h", " ")
        return cleanSubtitleText(withNewlines)
    }

    internal fun cleanSubtitleText(raw: String): String {
        var s = ASS_DRAWING_BLOCK_REGEX.replace(raw, "")
        s = ASS_TAG_BLOCK_REGEX.replace(s, "")
        s = VTT_TIMESTAMP_TAG_REGEX.replace(s, "")
        s = HTML_TAG_REGEX.replace(s, "")
        s = decodeHtmlEntities(s)
        s = MULTI_BLANK_LINE_REGEX.replace(s, "\n")
        return s.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        return input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
    }

    internal fun parseTimestampMs(raw: String): Long {
        val cleaned = raw.trim().replace(',', '.')
        val parts = cleaned.split(':')
        val secPart = parts.lastOrNull() ?: return -1L
        val secDot = secPart.split('.')
        val seconds = secDot.getOrNull(0)?.toLongOrNull() ?: return -1L
        val millisRaw = secDot.getOrNull(1).orEmpty()
        val millis = when (millisRaw.length) {
            0 -> 0L
            1 -> (millisRaw.toLongOrNull() ?: return -1L) * 100L
            2 -> (millisRaw.toLongOrNull() ?: return -1L) * 10L
            else -> millisRaw.take(3).toLongOrNull() ?: return -1L
        }
        return when (parts.size) {
            3 -> {
                val hours = parts[0].toLongOrNull() ?: return -1L
                val minutes = parts[1].toLongOrNull() ?: return -1L
                ((hours * 3600L + minutes * 60L + seconds) * 1000L) + millis
            }
            2 -> {
                val minutes = parts[0].toLongOrNull() ?: return -1L
                ((minutes * 60L + seconds) * 1000L) + millis
            }
            else -> -1L
        }
    }

    internal fun parseAssTimestampMs(raw: String): Long {
        val parts = raw.trim().split(':')
        if (parts.size != 3) return -1L
        val hours = parts[0].toLongOrNull() ?: return -1L
        val minutes = parts[1].toLongOrNull() ?: return -1L
        val secParts = parts[2].split('.')
        val seconds = secParts.getOrNull(0)?.toLongOrNull() ?: return -1L
        val csRaw = secParts.getOrNull(1).orEmpty()
        val millis = when (csRaw.length) {
            0 -> 0L
            1 -> (csRaw.toLongOrNull() ?: return -1L) * 100L
            2 -> (csRaw.toLongOrNull() ?: return -1L) * 10L
            else -> csRaw.take(3).toLongOrNull() ?: return -1L
        }
        return ((hours * 3600L + minutes * 60L + seconds) * 1000L) + millis
    }
}
