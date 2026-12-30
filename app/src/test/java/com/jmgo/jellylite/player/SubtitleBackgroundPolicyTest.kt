package com.jmgo.jellylite.player

import android.graphics.Color
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class SubtitleBackgroundPolicyTest {

    @Test
    fun `exo subtitle style has transparent background and black outline`() {
        val style = ExoEngine.NO_BACKGROUND_CAPTION_STYLE
        assertEquals(Color.WHITE, style.foregroundColor)
        assertEquals(Color.TRANSPARENT, style.backgroundColor)
        assertEquals(Color.TRANSPARENT, style.windowColor)
        assertEquals(CaptionStyleCompat.EDGE_TYPE_OUTLINE, style.edgeType)
        assertEquals(Color.BLACK, style.edgeColor)
    }

    @Test
    fun `stripCueBackground clears window color while keeping text`() {
        val cueWithWindowBg = Cue.Builder()
            .setText("测试字幕")
            .setWindowColor(Color.BLACK)
            .build()
        assertTrue(cueWithWindowBg.windowColorSet)

        val cleaned = ExoEngine.stripCueBackground(cueWithWindowBg)
        assertFalse(cleaned.windowColorSet)
        assertEquals("测试字幕", cleaned.text.toString())
    }

    @Test
    fun `stripCueBackground keeps plain cue instance unchanged`() {
        val plainCue = Cue.Builder()
            .setText("普通字幕")
            .build()

        val cleaned = ExoEngine.stripCueBackground(plainCue)
        assertSame(plainCue, cleaned)
    }

    @Test
    fun `mpv defaults explicitly configure transparent subtitle background`() {
        assertTrue(MpvOptions.defaults.contains("sub-back-color" to "#00000000"))
    }

    @Test
    fun `normalizeCues merges simultaneous bilingual bottom cues and clears fixed line`() {
        val cnCue = Cue.Builder()
            .setText("你好，世界")
            .setLine(0.86f, Cue.LINE_TYPE_FRACTION)
            .build()
        val enCue = Cue.Builder()
            .setText("Hello, World")
            .setLine(0.93f, Cue.LINE_TYPE_FRACTION)
            .build()

        val normalized = ExoEngine.normalizeCues(listOf(enCue, cnCue))
        assertEquals(1, normalized.size)
        assertEquals("你好，世界\nHello, World", normalized[0].text.toString())
        assertEquals(Cue.DIMEN_UNSET, normalized[0].line)
        assertEquals(Cue.TYPE_UNSET, normalized[0].lineType)
    }

    @Test
    fun `normalizeCues keeps top and bottom cues separate while merging bilingual bottom lines`() {
        val topCue = Cue.Builder()
            .setText("片头注释")
            .setLine(0.08f, Cue.LINE_TYPE_FRACTION)
            .build()
        val bottom1 = Cue.Builder()
            .setText("第一行中文")
            .setLine(-1f, Cue.LINE_TYPE_NUMBER)
            .build()
        val bottom2 = Cue.Builder()
            .setText("Second line English")
            .setLine(-1f, Cue.LINE_TYPE_NUMBER)
            .build()

        val normalized = ExoEngine.normalizeCues(listOf(topCue, bottom1, bottom2))
        assertEquals(2, normalized.size)
        assertEquals("片头注释", normalized[0].text.toString())
        assertEquals("第一行中文\nSecond line English", normalized[1].text.toString())
        assertEquals(Cue.DIMEN_UNSET, normalized[1].line)
    }

    @Test
    fun `normalizeCues preserves order for unset-line vtt bilingual cues and deduplicates identical lines`() {
        val line1 = Cue.Builder().setText("这是中文字幕").build()
        val line2 = Cue.Builder().setText("This is English subtitle").build()
        val dup = Cue.Builder().setText("  这是中文字幕  ").build()

        val normalized = ExoEngine.normalizeCues(listOf(line1, line2, dup))
        assertEquals(1, normalized.size)
        assertEquals("这是中文字幕\nThis is English subtitle", normalized[0].text.toString())
        assertEquals(Cue.DIMEN_UNSET, normalized[0].line)
    }

    @Test
    fun `normalizeCues clears embedded textSize and fixed bottom line on single cue so player tuning works`() {
        val fixedCue = Cue.Builder()
            .setText("单行 ASS 字幕")
            .setLine(0.92f, Cue.LINE_TYPE_FRACTION)
            .setTextSize(0.08f, Cue.TEXT_SIZE_TYPE_FRACTIONAL)
            .setWindowColor(Color.BLACK)
            .build()

        val normalized = ExoEngine.normalizeCues(listOf(fixedCue))
        assertEquals(1, normalized.size)
        assertEquals("单行 ASS 字幕", normalized[0].text.toString())
        assertEquals(Cue.DIMEN_UNSET, normalized[0].line)
        assertEquals(Cue.TYPE_UNSET, normalized[0].lineType)
        assertEquals(Cue.DIMEN_UNSET, normalized[0].textSize)
        assertFalse(normalized[0].windowColorSet)
    }

    @Test
    fun `normalizeCues merges simultaneous top bilingual cues without overlapping`() {
        val topCn = Cue.Builder()
            .setText("顶部中文歌词")
            .setLine(0.05f, Cue.LINE_TYPE_FRACTION)
            .build()
        val topEn = Cue.Builder()
            .setText("Top English Lyrics")
            .setLine(0.09f, Cue.LINE_TYPE_FRACTION)
            .build()

        val normalized = ExoEngine.normalizeCues(listOf(topEn, topCn))
        assertEquals(1, normalized.size)
        assertEquals("顶部中文歌词\nTop English Lyrics", normalized[0].text.toString())
        assertEquals(0.06f, normalized[0].line, 1e-4f)
        assertEquals(Cue.LINE_TYPE_FRACTION, normalized[0].lineType)
    }
}
