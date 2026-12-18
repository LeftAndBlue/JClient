package com.jmgo.jellylite.core.settings

import android.content.Context
import kotlinx.coroutines.flow.Flow

/**
 * 播放设置持久化仓库（DESIGN §1.2 & §4.3/§4.4）。
 * 基于 DataStore 存储音频直通与杜比视界内核覆写模式；Flow 属性通过 getter 定义，避免构造即触发 TODO。
 */
class PlaybackSettings(private val context: Context) {

    val audioPassthroughMode: Flow<AudioPassthroughMode>
        get() = TODO("M1: 从 DataStore 读取 AudioPassthroughMode，默认 AUTO (DESIGN §4.4)")

    val dolbyVisionEngineMode: Flow<DolbyVisionEngineMode>
        get() = TODO("M1: 从 DataStore 读取 DolbyVisionEngineMode，默认 AUTO (DESIGN §4.3)")

    suspend fun setAudioPassthroughMode(mode: AudioPassthroughMode) {
        TODO("M1: 持久化 AudioPassthroughMode 到 DataStore (DESIGN §4.4)")
    }

    suspend fun setDolbyVisionEngineMode(mode: DolbyVisionEngineMode) {
        TODO("M1: 持久化 DolbyVisionEngineMode 到 DataStore (DESIGN §4.3)")
    }
}
