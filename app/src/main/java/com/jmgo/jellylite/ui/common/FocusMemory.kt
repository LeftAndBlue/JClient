package com.jmgo.jellylite.ui.common

/**
 * 全局导航焦点记忆容器（DESIGN §5）：
 * 侧边栏与内容区各自记录最后焦点位置，左右切回时不跳回第一项。
 */
class FocusMemory {

    private val positions = mutableMapOf<String, Int>()

    fun save(scope: String, positionOrViewId: Int) {
        positions[scope] = positionOrViewId
    }

    fun restore(scope: String): Int? = positions[scope]

    fun clear(scope: String? = null) {
        if (scope == null) {
            positions.clear()
        } else {
            positions.remove(scope)
        }
    }
}
