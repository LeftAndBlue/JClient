package com.jmgo.jellylite.core.settings

/**
 * 播放器快进 / 快退单次跳转步长选项（单位：秒）。
 */
enum class SeekStepOption(val seconds: Int) {
    SEC_5(5),
    SEC_10(10),
    SEC_15(15),
    SEC_30(30),
    SEC_60(60);

    fun next(delta: Int = 1): SeekStepOption {
        val list = entries
        val idx = ((ordinal + delta) % list.size + list.size) % list.size
        return list[idx]
    }

    companion object {
        val DEFAULT: SeekStepOption = SEC_15

        fun fromNameOrDefault(raw: String?): SeekStepOption {
            if (raw.isNullOrBlank()) return DEFAULT
            return runCatching { valueOf(raw) }.getOrDefault(DEFAULT)
        }
    }
}
