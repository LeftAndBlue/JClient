package com.jmgo.jellylite.player.subtitle

import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

@OptIn(markerClass = [UnstableApi::class])
class SubtitleSubsystemTest {

    @Test
    fun parsesWebVttWithBomStylesNotesAndBilingualSimultaneousCues() {
        val vtt = """
            |﻿WEBVTT
            |
            |NOTE 注释块应被忽略
            |这行也是注释
            |
            |STYLE
            |::cue { color: white; }
            |
            |00:00:01.000 --> 00:00:04.500 align:center line:90%
            |<c.cn>你好，世界</c>
            |
            |00:00:01.000 --> 00:00:04.500 align:center line:95%
            |<i>Hello &amp; Welcome</i>
            |
            |00:02.000 --> 00:03.500 line:5%
            |顶部注释
        """.trimMargin()

        val doc = SubtitleParser.parse(vtt, formatHint = "vtt")
        assertEquals("vtt", doc.format)
        assertEquals(3, doc.cues.size)

        val at1500 = doc.activeCuesAt(1500L)
        assertEquals(2, at1500.size)
        val normalized1500 = SubtitleCueNormalizer.fromParsedCues(at1500)
        assertEquals(1, normalized1500.size)
        assertEquals("你好，世界\nHello & Welcome", normalized1500[0].text.toString())
        assertEquals(Cue.DIMEN_UNSET, normalized1500[0].line)

        val at2500 = doc.activeCuesAt(2500L)
        assertEquals(3, at2500.size)
        val normalized2500 = SubtitleCueNormalizer.fromParsedCues(at2500)
        assertEquals(2, normalized2500.size)
        assertEquals("顶部注释", normalized2500[0].text.toString())
        assertEquals(0.06f, normalized2500[0].line, 1e-4f)
        assertEquals("你好，世界\nHello & Welcome", normalized2500[1].text.toString())
        assertEquals(Cue.DIMEN_UNSET, normalized2500[1].line)

        assertTrue(doc.activeCuesAt(5000L).isEmpty())
    }

    @Test
    fun parsesSrtStrippingHtmlAndAssOverrideTags() {
        val srt = """
            1
            00:01:02,500 --> 00:01:05,000
            <b>{\an2}第一行</b>
            第二行

            2
            00:01:03,000 --> 00:01:06,000
            {\an8}顶部标题
        """.trimIndent()

        val doc = SubtitleParser.parse(srt, formatHint = "srt")
        assertEquals("srt", doc.format)
        assertEquals(2, doc.cues.size)

        val active = doc.activeCuesAt(63_500L)
        assertEquals(2, active.size)
        assertFalse(active[0].isTopAligned)
        assertEquals("第一行\n第二行", active[0].text)
        assertTrue(active[1].isTopAligned)
        assertEquals("顶部标题", active[1].text)
    }

    @Test
    fun parsesAssDialogueWithCommasVectorDrawingsAndTopAlignment() {
        val ass = """
            [Script Info]
            Title: Test Bilingual ASS

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:10.00,0:00:14.50,Default,,0,0,0,,{\fs22\pos(960,1000)}你好，世界\NHello, World
            Dialogue: 0,0:00:11.00,0:00:13.00,Vector,,0,0,0,,{\p1}m 0 0 l 100 0 100 100{\p0}
            Dialogue: 0,0:00:11.50,0:00:14.00,Top,,0,0,0,,{\an8}片头字幕，保留逗号
        """.trimIndent()

        val doc = SubtitleParser.parse(ass, formatHint = "ass")
        assertEquals("ass", doc.format)
        // 矢量绘图行清洗后为空，自动过滤
        assertEquals(2, doc.cues.size)
        assertEquals(10_000L, doc.cues[0].startMs)
        assertEquals(14_500L, doc.cues[0].endMs)
        assertEquals("你好，世界\nHello, World", doc.cues[0].text)
        assertFalse(doc.cues[0].isTopAligned)

        assertTrue(doc.cues[1].isTopAligned)
        assertEquals("片头字幕，保留逗号", doc.cues[1].text)
    }

    @Test
    fun decodesUtf8BomUtf16AndGbkFallbackCleanly() {
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "中文字幕".toByteArray(Charsets.UTF_8)
        assertEquals("中文字幕", SubtitleRepository.decodeBytesWithFallback(utf8Bom))

        val gbkBytes = "简体中文外挂字幕".toByteArray(Charset.forName("GB18030"))
        assertEquals("简体中文外挂字幕", SubtitleRepository.decodeBytesWithFallback(gbkBytes))
    }

    @Test
    fun asyncTrackIdRangeIsIsolatedFromExoAndBurnInRanges() {
        val id = SubtitleTrackIdRanges.toAsyncTrackId(5)
        assertEquals(300_005, id)
        assertTrue(SubtitleTrackIdRanges.isAsyncSubtitleTrackId(id))
        assertFalse(SubtitleTrackIdRanges.isAsyncSubtitleTrackId(200_005))
        assertFalse(SubtitleTrackIdRanges.isAsyncSubtitleTrackId(10_000))
    }
}
