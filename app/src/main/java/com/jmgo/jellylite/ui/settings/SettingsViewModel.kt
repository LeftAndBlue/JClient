package com.jmgo.jellylite.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.settings.AudioPassthroughMode
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.core.settings.SeekStepOption
import com.jmgo.jellylite.player.capability.DeviceMediaCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放设置与能力诊断状态管理（DESIGN §1.2, §4.3, §4.4, §5）。
 */
class SettingsViewModel(
    private val playbackSettings: PlaybackSettings,
    private val capabilities: DeviceMediaCapabilities
) : ViewModel() {

    val audioMode: StateFlow<AudioPassthroughMode> = playbackSettings.audioPassthroughMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudioPassthroughMode.AUTO)

    val dvMode: StateFlow<DolbyVisionEngineMode> = playbackSettings.dolbyVisionEngineMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DolbyVisionEngineMode.AUTO)

    val seekStep: StateFlow<SeekStepOption> = playbackSettings.seekStepOption
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SeekStepOption.DEFAULT)

    private val _capabilitiesSummary = MutableStateFlow("")
    val capabilitiesSummary: StateFlow<String> = _capabilitiesSummary.asStateFlow()

    init {
        refreshCapabilities()
    }

    fun refreshCapabilities() {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) { capabilities.summary() }
            _capabilitiesSummary.value = summary
        }
    }

    fun setAudioPassthroughMode(mode: AudioPassthroughMode) {
        viewModelScope.launch {
            playbackSettings.setAudioPassthroughMode(mode)
        }
    }

    fun setDolbyVisionEngineMode(mode: DolbyVisionEngineMode) {
        viewModelScope.launch {
            playbackSettings.setDolbyVisionEngineMode(mode)
        }
    }

    fun cycleAudioPassthroughMode(delta: Int = 1) {
        val entries = AudioPassthroughMode.entries
        val curIdx = entries.indexOf(audioMode.value).coerceAtLeast(0)
        val nextIdx = ((curIdx + delta) % entries.size + entries.size) % entries.size
        setAudioPassthroughMode(entries[nextIdx])
    }

    fun cycleDolbyVisionEngineMode(delta: Int = 1) {
        val entries = DolbyVisionEngineMode.entries
        val curIdx = entries.indexOf(dvMode.value).coerceAtLeast(0)
        val nextIdx = ((curIdx + delta) % entries.size + entries.size) % entries.size
        setDolbyVisionEngineMode(entries[nextIdx])
    }

    fun setSeekStepOption(option: SeekStepOption) {
        viewModelScope.launch {
            playbackSettings.setSeekStepOption(option)
        }
    }

    fun cycleSeekStepOption(delta: Int = 1) {
        setSeekStepOption(seekStep.value.next(delta))
    }
}
