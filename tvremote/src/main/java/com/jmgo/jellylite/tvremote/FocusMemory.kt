package com.jmgo.jellylite.tvremote

/**
 * 作用域焦点记忆容器：在页面/标签/货架间切换或返回时精准恢复上次聚焦位置。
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
