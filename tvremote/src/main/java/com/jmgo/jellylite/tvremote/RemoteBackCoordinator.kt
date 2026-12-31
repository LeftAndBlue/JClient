package com.jmgo.jellylite.tvremote

import android.view.KeyEvent
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.lifecycle.LifecycleOwner

/**
 * TV 遥控器分层返回协调器：
 * 统一封装 `KEYCODE_BACK` 的 `ACTION_DOWN` / `ACTION_UP` 成对消费与系统 `OnBackPressedCallback`，
 * 避免各页面重复手写 `consumedBackDown` 状态机（用于主页、海报墙、音乐页等“先回顶栏菜单，再按退出”）。
 */
class RemoteBackCoordinator(
    private val reenableAfterPassthrough: Boolean = false,
    private val onInterceptBack: () -> Boolean
) {

    private var consumedBackDown: Boolean = false
    private var backCallback: OnBackPressedCallback? = null
    private var active: Boolean = true

    fun setActive(isActive: Boolean) {
        active = isActive
        if (!isActive) {
            consumedBackDown = false
        }
        backCallback?.isEnabled = isActive
    }

    fun attach(dispatcher: OnBackPressedDispatcher, owner: LifecycleOwner) {
        val cb = object : OnBackPressedCallback(active) {
            override fun handleOnBackPressed() {
                if (!active || !onInterceptBack()) {
                    isEnabled = false
                    dispatcher.onBackPressed()
                    if (reenableAfterPassthrough && active) {
                        isEnabled = true
                    }
                }
            }
        }
        backCallback = cb
        dispatcher.addCallback(owner, cb)
    }

    fun onKeyEvent(event: KeyEvent): Boolean = onRemoteKey(RemoteKeyMapper.fromKeyEvent(event))

    fun onRemoteKey(event: RemoteKeyEvent): Boolean {
        if (!active) return false
        if (event.key != RemoteKey.BACK) return false
        if (event.isActionUp) {
            if (consumedBackDown) {
                consumedBackDown = false
                return true
            }
            return false
        }
        if (event.isActionDown) {
            if (event.isRepeatDown && consumedBackDown) {
                return true
            }
            if (onInterceptBack()) {
                consumedBackDown = true
                return true
            }
            consumedBackDown = false
            return false
        }
        return false
    }

    fun reset() {
        consumedBackDown = false
    }
}
