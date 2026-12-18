package com.jmgo.jellylite.player.engine

/**
 * PlaybackEngine 一次性生命周期事件流（DESIGN §1.2 & §4.2）。
 */
sealed class EngineEvent {
    data object FileLoaded : EngineEvent()
    data class EndFile(val reason: Int, val error: Int) : EngineEvent()
    data object PlaybackRestart : EngineEvent()
    data class Error(val code: Int, val message: String? = null) : EngineEvent()
}
