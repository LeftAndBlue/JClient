package com.jmgo.jellylite.player.mpv

import dev.jdtech.mpv.MPVLib

/**
 * libmpv EventObserver 回调桥接器（DESIGN §1.2 & §4）。
 * 注意：此桥接器在引擎初始化时挂接，框架阶段不放会在回调中立刻触发 TODO 的逻辑。
 */
class MpvEventBridge(
    private val onEventId: (Int) -> Unit = {},
    private val onEndFile: (reason: Int, error: Int) -> Unit = { _, _ -> },
    private val onPropertyLong: (name: String, value: Long) -> Unit = { _, _ -> },
    private val onPropertyDouble: (name: String, value: Double) -> Unit = { _, _ -> },
    private val onPropertyBoolean: (name: String, value: Boolean) -> Unit = { _, _ -> },
    private val onPropertyString: (name: String, value: String) -> Unit = { _, _ -> }
) : MPVLib.EventObserver {

    override fun event(eventId: Int) {
        onEventId(eventId)
    }

    override fun eventEndFile(reason: Int, error: Int) {
        onEndFile(reason, error)
    }

    override fun eventProperty(property: String, value: Long) {
        onPropertyLong(property, value)
    }

    override fun eventProperty(property: String, value: Double) {
        onPropertyDouble(property, value)
    }

    override fun eventProperty(property: String, value: Boolean) {
        onPropertyBoolean(property, value)
    }

    override fun eventProperty(property: String, value: String) {
        onPropertyString(property, value)
    }
}
