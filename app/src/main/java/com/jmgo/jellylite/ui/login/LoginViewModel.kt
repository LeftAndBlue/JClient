package com.jmgo.jellylite.ui.login

import androidx.lifecycle.ViewModel

/**
 * 登录页状态管理（DESIGN §1.2 & §3.2-A）。
 * 框架占位：ViewModel 内不提前触发 TODO。
 */
class LoginViewModel : ViewModel() {

    fun checkServer(serverUrl: String) {
        TODO("M1: 调用 AuthRepository.checkServer 校验 Jellyfin 地址 (DESIGN §3.2-A)")
    }

    fun loginByName(serverUrl: String, username: String, password: String) {
        TODO("M1: 账密登录 (DESIGN §3.2-A)")
    }

    fun startQuickConnect(serverUrl: String) {
        TODO("M1: 发起 Quick Connect 并轮询授权 (DESIGN §3.2-A)")
    }
}
