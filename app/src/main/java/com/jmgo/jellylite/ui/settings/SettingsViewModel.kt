package com.jmgo.jellylite.ui.settings

import androidx.lifecycle.ViewModel
import com.jmgo.jellylite.core.settings.AudioPassthroughMode
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode

/**
 * 播放设置页状态管理（DESIGN §1.2, §4.3, §4.4, §5）。
 */
class SettingsViewModel : ViewModel() {

    fun setAudioPassthroughMode(mode: AudioPassthroughMode) {
        TODO("M1: 保存杜比音效直通策略到 PlaybackSettings (DESIGN §4.4)")
    }

    fun setDolbyVisionEngineMode(mode: DolbyVisionEngineMode) {
        TODO("M1: 保存杜比视界播放内核策略到 PlaybackSettings (DESIGN §4.3)")
    }
}
