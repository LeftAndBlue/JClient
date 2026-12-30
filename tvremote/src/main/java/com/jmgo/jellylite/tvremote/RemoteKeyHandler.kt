package com.jmgo.jellylite.tvremote

import android.view.KeyEvent

/**
 * 电视遥控器页面按键处理器接口（由前台 Fragment 或自定义组件实现）。
 * 默认将物理 KeyEvent 转为语义 RemoteKeyEvent 分发；若页面需要原生 KeyEvent，也可覆写 [onKey]。
 */
interface RemoteKeyHandler {
    fun onRemoteKey(event: RemoteKeyEvent): Boolean = false

    fun onKey(event: KeyEvent): Boolean = onRemoteKey(RemoteKeyMapper.fromKeyEvent(event))
}
