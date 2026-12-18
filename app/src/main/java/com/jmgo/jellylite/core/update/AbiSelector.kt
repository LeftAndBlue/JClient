package com.jmgo.jellylite.core.update

/**
 * 按设备支持 ABI 优先顺序匹配可用的构建产物架构（DESIGN §7）。
 */
object AbiSelector {

    fun select(supported: Array<String>, available: Set<String>): String? {
        for (abi in supported) {
            if (available.contains(abi)) {
                return abi
            }
        }
        return null
    }
}
