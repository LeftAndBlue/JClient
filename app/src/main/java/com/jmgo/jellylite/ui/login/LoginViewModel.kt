package com.jmgo.jellylite.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthRepository
import com.jmgo.jellylite.core.auth.AuthStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed class LoginUiState {
    data object Idle : LoginUiState()
    data class Loading(val message: String) : LoginUiState()
    data class QuickCode(val code: String) : LoginUiState()
    data object Success : LoginUiState()
    data class Error(val message: String) : LoginUiState()
}

/**
 * 登录页状态管理（DESIGN §1.2 & §3.2-A）。
 * 支持账密登录与电视友好的 Quick Connect 轮询换证。
 */
class LoginViewModel(
    private val authRepository: AuthRepository,
    private val authStore: AuthStore
) : ViewModel() {

    private val _uiState = MutableStateFlow<LoginUiState>(LoginUiState.Idle)
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private val _prefillServerUrl = MutableStateFlow<String?>(null)
    val prefillServerUrl: StateFlow<String?> = _prefillServerUrl.asStateFlow()

    private var qcJob: Job? = null

    init {
        _prefillServerUrl.value = authStore.currentSession()?.serverUrl
    }

    fun loginByName(
        serverUrl: String,
        username: String,
        password: String,
        allowSchemeFallback: Boolean = true
    ) {
        val srv = serverUrl.trim()
        val user = username.trim()
        if (srv.isEmpty()) {
            _uiState.value = LoginUiState.Error("请输入服务器地址")
            return
        }
        if (user.isEmpty()) {
            _uiState.value = LoginUiState.Error("请输入用户名")
            return
        }

        cancelQuickConnect()
        viewModelScope.launch {
            _uiState.value = LoginUiState.Loading("正在连接服务器…")
            try {
                val resolvedUrl = authRepository.resolveServerUrl(srv, allowSchemeFallback)
                authRepository.loginByName(resolvedUrl, user, password)
                _uiState.value = LoginUiState.Success
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = LoginUiState.Error(t.message ?: "登录失败")
            }
        }
    }

    fun startQuickConnect(
        serverUrl: String,
        allowSchemeFallback: Boolean = true
    ) {
        val srv = serverUrl.trim()
        if (srv.isEmpty()) {
            _uiState.value = LoginUiState.Error("请输入服务器地址")
            return
        }

        cancelQuickConnect()
        qcJob = viewModelScope.launch {
            _uiState.value = LoginUiState.Loading("正在发起 Quick Connect…")
            try {
                val resolvedUrl = authRepository.resolveServerUrl(srv, allowSchemeFallback)
                val init = authRepository.quickConnectInitiate(resolvedUrl)
                val secret = init.secret?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Quick Connect 未返回 Secret")
                val code = init.code?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Quick Connect 未返回授权短码")

                _uiState.value = LoginUiState.QuickCode(code)

                var authenticated = false
                repeat(MAX_QC_POLLS) {
                    if (!isActive) return@launch
                    delay(QC_POLL_INTERVAL_MS)
                    val poll = authRepository.quickConnectPoll(resolvedUrl, secret)
                    if (poll.authenticated == true) {
                        authenticated = true
                        return@repeat
                    }
                }

                if (!authenticated) {
                    _uiState.value = LoginUiState.Error("Quick Connect 授权超时，请重试")
                    return@launch
                }

                _uiState.value = LoginUiState.Loading("授权成功，正在完成登录…")
                authRepository.quickConnectAuthenticate(resolvedUrl, secret)
                _uiState.value = LoginUiState.Success
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = LoginUiState.Error(t.message ?: "Quick Connect 失败")
            }
        }
    }

    fun cancelQuickConnect() {
        qcJob?.cancel()
        qcJob = null
    }

    companion object {
        private const val QC_POLL_INTERVAL_MS = 5_000L
        private const val MAX_QC_POLLS = 60 // 5 分钟
    }
}
