package com.jmgo.jellylite.core.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsDataStore by preferencesDataStore(name = "jellylite_settings")

/**
 * 播放设置持久化仓库（DESIGN §1.2 & §4.3/§4.4）。
 */
class PlaybackSettings(private val context: Context) {

    val audioPassthroughMode: Flow<AudioPassthroughMode>
        get() = context.settingsDataStore.data.map { prefs ->
            val raw = prefs[KEY_AUDIO_PASSTHROUGH]
            runCatching {
                if (raw.isNullOrBlank()) AudioPassthroughMode.AUTO
                else AudioPassthroughMode.valueOf(raw)
            }.getOrDefault(AudioPassthroughMode.AUTO)
        }

    val dolbyVisionEngineMode: Flow<DolbyVisionEngineMode>
        get() = context.settingsDataStore.data.map { prefs ->
            val raw = prefs[KEY_DV_ENGINE_MODE]
            runCatching {
                if (raw.isNullOrBlank()) DolbyVisionEngineMode.AUTO
                else DolbyVisionEngineMode.valueOf(raw)
            }.getOrDefault(DolbyVisionEngineMode.AUTO)
        }

    val seekStepOption: Flow<SeekStepOption>
        get() = context.settingsDataStore.data.map { prefs ->
            SeekStepOption.fromNameOrDefault(prefs[KEY_SEEK_STEP])
        }

    val videoBitrateOption: Flow<VideoBitrateOption>
        get() = context.settingsDataStore.data.map { prefs ->
            VideoBitrateOption.fromNameOrDefault(prefs[KEY_VIDEO_BITRATE])
        }

    val serverTranscodeMode: Flow<ServerTranscodeMode>
        get() = context.settingsDataStore.data.map { prefs ->
            ServerTranscodeMode.fromNameOrDefault(prefs[KEY_SERVER_TRANSCODE_MODE])
        }

    val subtitleLanguagePreference: Flow<SubtitleLanguagePreference>
        get() = context.settingsDataStore.data.map { prefs ->
            SubtitleLanguagePreference.fromNameOrDefault(prefs[KEY_SUBTITLE_LANG_PREF])
        }

    val subtitleStyle: Flow<SubtitleStyleConfig>
        get() = context.settingsDataStore.data.map { prefs ->
            SubtitleStyleConfig(
                size = SubtitleSizeOption.fromNameOrDefault(prefs[KEY_SUBTITLE_SIZE]),
                bottomPosition = SubtitleStyleConfig.clampPosition(
                    prefs[KEY_SUBTITLE_BOTTOM_POS] ?: SubtitleStyleConfig.DEFAULT_POSITION
                ),
                textColor = SubtitleTextColor.fromNameOrDefault(prefs[KEY_SUBTITLE_TEXT_COLOR]),
                backgroundStyle = SubtitleBackgroundStyle.fromNameOrDefault(prefs[KEY_SUBTITLE_BG_STYLE]),
                bold = prefs[KEY_SUBTITLE_BOLD] ?: false
            )
        }

    suspend fun setAudioPassthroughMode(mode: AudioPassthroughMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_AUDIO_PASSTHROUGH] = mode.name
        }
    }

    suspend fun setDolbyVisionEngineMode(mode: DolbyVisionEngineMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_DV_ENGINE_MODE] = mode.name
        }
    }

    suspend fun setSeekStepOption(option: SeekStepOption) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SEEK_STEP] = option.name
        }
    }

    suspend fun setVideoBitrateOption(option: VideoBitrateOption) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_VIDEO_BITRATE] = option.name
        }
    }

    suspend fun setServerTranscodeMode(mode: ServerTranscodeMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SERVER_TRANSCODE_MODE] = mode.name
        }
    }

    suspend fun setSubtitleLanguagePreference(preference: SubtitleLanguagePreference) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SUBTITLE_LANG_PREF] = preference.name
        }
    }

    suspend fun setSubtitleSize(size: SubtitleSizeOption) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SUBTITLE_SIZE] = size.name
        }
    }

    suspend fun setSubtitleBottomPosition(pos: Int) {
        val clamped = SubtitleStyleConfig.clampPosition(pos)
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SUBTITLE_BOTTOM_POS] = clamped
        }
    }

    suspend fun setSubtitleTextColor(color: SubtitleTextColor) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SUBTITLE_TEXT_COLOR] = color.name
        }
    }

    suspend fun setSubtitleBackgroundStyle(style: SubtitleBackgroundStyle) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SUBTITLE_BG_STYLE] = style.name
        }
    }

    suspend fun setSubtitleBold(bold: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SUBTITLE_BOLD] = bold
        }
    }

    suspend fun resetSubtitleStyle() {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SUBTITLE_SIZE] = SubtitleSizeOption.DEFAULT.name
            prefs[KEY_SUBTITLE_BOTTOM_POS] = SubtitleStyleConfig.DEFAULT_POSITION
            prefs[KEY_SUBTITLE_TEXT_COLOR] = SubtitleTextColor.DEFAULT.name
            prefs[KEY_SUBTITLE_BG_STYLE] = SubtitleBackgroundStyle.DEFAULT.name
            prefs[KEY_SUBTITLE_BOLD] = false
        }
    }

    suspend fun getSubtitleTrackPreference(memoryKey: String): SubtitleTrackPreference? {
        if (memoryKey.isBlank()) return null
        val raw = context.settingsDataStore.data.first()[KEY_SUBTITLE_TRACK_MEMORY]
        return parseTrackMemory(raw)[memoryKey]
    }

    suspend fun saveSubtitleTrackPreference(memoryKey: String, preference: SubtitleTrackPreference) {
        if (memoryKey.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            val current = parseTrackMemory(prefs[KEY_SUBTITLE_TRACK_MEMORY])
            val updated = upsertTrackMemory(current, memoryKey, preference)
            prefs[KEY_SUBTITLE_TRACK_MEMORY] = encodeTrackMemory(updated)
        }
    }

    companion object {
        private const val MAX_TRACK_MEMORY_ENTRIES = 120

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private val KEY_AUDIO_PASSTHROUGH = stringPreferencesKey("audio_passthrough_mode")
        private val KEY_DV_ENGINE_MODE = stringPreferencesKey("dolby_vision_engine_mode")
        private val KEY_SEEK_STEP = stringPreferencesKey("seek_step_option")
        private val KEY_VIDEO_BITRATE = stringPreferencesKey("video_bitrate_option")
        private val KEY_SERVER_TRANSCODE_MODE = stringPreferencesKey("server_transcode_mode")
        private val KEY_SUBTITLE_LANG_PREF = stringPreferencesKey("subtitle_lang_preference")
        private val KEY_SUBTITLE_SIZE = stringPreferencesKey("subtitle_size_option")
        private val KEY_SUBTITLE_BOTTOM_POS = intPreferencesKey("subtitle_bottom_position")
        private val KEY_SUBTITLE_TEXT_COLOR = stringPreferencesKey("subtitle_text_color")
        private val KEY_SUBTITLE_BG_STYLE = stringPreferencesKey("subtitle_bg_style")
        private val KEY_SUBTITLE_BOLD = booleanPreferencesKey("subtitle_bold")
        private val KEY_SUBTITLE_TRACK_MEMORY = stringPreferencesKey("subtitle_track_memory_v1")

        internal fun parseTrackMemory(raw: String?): Map<String, SubtitleTrackPreference> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                json.decodeFromString<Map<String, SubtitleTrackPreference>>(raw)
            }.getOrDefault(emptyMap())
        }

        internal fun encodeTrackMemory(map: Map<String, SubtitleTrackPreference>): String {
            return json.encodeToString(map)
        }

        internal fun upsertTrackMemory(
            existing: Map<String, SubtitleTrackPreference>,
            key: String,
            preference: SubtitleTrackPreference,
            maxEntries: Int = MAX_TRACK_MEMORY_ENTRIES
        ): Map<String, SubtitleTrackPreference> {
            val next = LinkedHashMap(existing)
            next[key] = preference
            if (next.size <= maxEntries) return next
            return next.entries
                .sortedByDescending { it.value.updatedAtMs }
                .take(maxEntries)
                .associate { it.key to it.value }
        }
    }
}
