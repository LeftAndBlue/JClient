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
}
