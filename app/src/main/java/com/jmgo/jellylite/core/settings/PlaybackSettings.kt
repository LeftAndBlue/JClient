package com.jmgo.jellylite.core.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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

    companion object {
        private val KEY_AUDIO_PASSTHROUGH = stringPreferencesKey("audio_passthrough_mode")
        private val KEY_DV_ENGINE_MODE = stringPreferencesKey("dolby_vision_engine_mode")
        private val KEY_SEEK_STEP = stringPreferencesKey("seek_step_option")
        private val KEY_VIDEO_BITRATE = stringPreferencesKey("video_bitrate_option")
    }
}
