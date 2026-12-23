package com.jmgo.jellylite.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleSettingsTest {

    @Test
    fun languagePreferenceParsesAndCyclesCleanly() {
        assertEquals(SubtitleLanguagePreference.CHINESE, SubtitleLanguagePreference.fromNameOrDefault(null))
        assertEquals(SubtitleLanguagePreference.CHINESE, SubtitleLanguagePreference.fromNameOrDefault("INVALID"))
        assertEquals(SubtitleLanguagePreference.OFF, SubtitleLanguagePreference.fromNameOrDefault("OFF"))

        assertEquals(SubtitleLanguagePreference.FOLLOW_MEDIA, SubtitleLanguagePreference.CHINESE.next(1))
        assertEquals(SubtitleLanguagePreference.ENGLISH, SubtitleLanguagePreference.FOLLOW_MEDIA.next(1))
        assertEquals(SubtitleLanguagePreference.OFF, SubtitleLanguagePreference.ENGLISH.next(1))
        assertEquals(SubtitleLanguagePreference.CHINESE, SubtitleLanguagePreference.OFF.next(1))
        assertEquals(SubtitleLanguagePreference.OFF, SubtitleLanguagePreference.CHINESE.next(-1))
    }

    @Test
    fun sizeColorAndBackgroundPresetsParseAndCycle() {
        assertEquals(SubtitleSizeOption.STANDARD, SubtitleSizeOption.fromNameOrDefault(null))
        assertEquals(SubtitleSizeOption.LARGE, SubtitleSizeOption.fromScale(1.24))
        assertEquals(SubtitleSizeOption.HUGE, SubtitleSizeOption.fromScale(2.0))
        assertEquals(SubtitleSizeOption.SMALL, SubtitleSizeOption.fromScale(0.5))
        assertEquals(SubtitleSizeOption.LARGE, SubtitleSizeOption.STANDARD.next(1))
        assertEquals(SubtitleSizeOption.HUGE, SubtitleSizeOption.SMALL.next(-1))

        assertEquals(SubtitleTextColor.WHITE, SubtitleTextColor.fromNameOrDefault("BAD"))
        assertEquals(SubtitleTextColor.YELLOW, SubtitleTextColor.SOFT_WHITE.next(1))
        assertEquals(SubtitleBackgroundStyle.OUTLINE, SubtitleBackgroundStyle.fromNameOrDefault(null))
        assertEquals(SubtitleBackgroundStyle.TRANSLUCENT_BOX, SubtitleBackgroundStyle.SHADOW.next(1))
    }

    @Test
    fun styleConfigPositionClampsCyclesAndMapsToExoFraction() {
        assertEquals(70, SubtitleStyleConfig.clampPosition(50))
        assertEquals(100, SubtitleStyleConfig.clampPosition(120))
        assertEquals(95, SubtitleStyleConfig.cyclePosition(100, 1))
        assertEquals(70, SubtitleStyleConfig.cyclePosition(100, -1))
        assertEquals(100, SubtitleStyleConfig.cyclePosition(70, 1))

        assertEquals(0.08f, SubtitleStyleConfig.exoBottomPaddingFraction(100), 1e-4f)
        assertEquals(0.18f, SubtitleStyleConfig.exoBottomPaddingFraction(90), 1e-4f)
        assertEquals(0.38f, SubtitleStyleConfig.exoBottomPaddingFraction(70), 1e-4f)

        assertTrue(SubtitleStyleConfig.DEFAULT.isDefaultAppearance)
        assertFalse(SubtitleStyleConfig(textColor = SubtitleTextColor.YELLOW).isDefaultAppearance)
        assertFalse(SubtitleStyleConfig(backgroundStyle = SubtitleBackgroundStyle.TRANSLUCENT_BOX).isDefaultAppearance)
        assertFalse(SubtitleStyleConfig(bold = true).isDefaultAppearance)
    }

    @Test
    fun trackMemorySerializesAndEvictsOldestEntriesByLru() {
        var map = emptyMap<String, SubtitleTrackPreference>()
        map = PlaybackSettings.upsertTrackMemory(
            existing = map,
            key = "series:1",
            preference = SubtitleTrackPreference(lang = "chi", title = "简体中文", updatedAtMs = 100L),
            maxEntries = 2
        )
        map = PlaybackSettings.upsertTrackMemory(
            existing = map,
            key = "series:2",
            preference = SubtitleTrackPreference(disabled = true, updatedAtMs = 200L),
            maxEntries = 2
        )
        map = PlaybackSettings.upsertTrackMemory(
            existing = map,
            key = "series:3",
            preference = SubtitleTrackPreference(lang = "eng", title = "English", external = true, updatedAtMs = 300L),
            maxEntries = 2
        )

        assertEquals(2, map.size)
        assertFalse(map.containsKey("series:1"))
        assertTrue(map.containsKey("series:2"))
        assertTrue(map.containsKey("series:3"))

        val encoded = PlaybackSettings.encodeTrackMemory(map)
        val decoded = PlaybackSettings.parseTrackMemory(encoded)
        assertEquals(map, decoded)
        assertEquals(emptyMap<String, SubtitleTrackPreference>(), PlaybackSettings.parseTrackMemory("{invalid-json"))
    }
}
