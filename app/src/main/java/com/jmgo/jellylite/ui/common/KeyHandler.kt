package com.jmgo.jellylite.ui.common

import android.view.KeyEvent

/**
 * 遥控器按键拦截接口（DESIGN §1.2 & §5）。
 * 当前前台 Fragment 实现该接口后，可优先于系统焦点移动拦截方向键/OK/菜单键。
 */
interface KeyHandler {
    fun onKey(event: KeyEvent): Boolean
}
