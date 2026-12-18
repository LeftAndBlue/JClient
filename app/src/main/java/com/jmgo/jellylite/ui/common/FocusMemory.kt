package com.jmgo.jellylite.ui.common

/**
 * 全局导航焦点记忆容器（DESIGN §5）：
 * 侧边栏与内容区各自记录最后焦点位置，左右切回时不跳回第一项。
 */
class FocusMemory {

    fun save(scope: String, positionOrViewId: Int) {
        TODO("M1: 记录指定作用域最后焦点位置 (DESIGN §5)")
    }

    fun restore(scope: String): Int? {
        TODO("M1: 取出指定作用域记录的焦点位置 (DESIGN §5)")
    }

    fun clear(scope: String? = null) {
        TODO("M1: 清理焦点记忆")
    }
}
