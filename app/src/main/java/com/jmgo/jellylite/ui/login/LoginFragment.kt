package com.jmgo.jellylite.ui.login

import android.content.res.Configuration
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.network.JellyfinUrls
import com.jmgo.jellylite.databinding.FragmentLoginBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.home.HomeFragment
import com.jmgo.jellylite.ui.settings.SettingsFragment
import kotlinx.coroutines.launch

/**
 * 登录页（DESIGN §1.2 & §3.2-A）。
 * 支持服务器校验、账密登录与 Quick Connect 短码登录。
 */
class LoginFragment : BaseBindingFragment<FragmentLoginBinding>() {

    private val viewModel: LoginViewModel by viewModels {
        ViewModelFactories.login(appContainer())
    }

    private var selectedScheme: String = "http://"
    private var syncingSchemeText: Boolean = false

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentLoginBinding = FragmentLoginBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyResponsiveLayout()

        applyScheme(selectedScheme)
        binding.btnServerScheme.setOnClickListener {
            val next = if (selectedScheme == "http://") "https://" else "http://"
            applyScheme(next)
        }

        binding.etServerUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (syncingSchemeText) return
                val raw = s?.toString().orEmpty()
                val trimmed = raw.trimStart()
                val detectedScheme = when {
                    trimmed.startsWith("https://", ignoreCase = true) -> "https://"
                    trimmed.startsWith("http://", ignoreCase = true) -> "http://"
                    else -> null
                } ?: return
                val rest = trimmed.substring(detectedScheme.length)
                syncingSchemeText = true
                applyScheme(detectedScheme)
                binding.etServerUrl.setText(rest)
                binding.etServerUrl.setSelection(rest.length)
                syncingSchemeText = false
            }
        })

        viewModel.prefillServerUrl.value?.let { url ->
            if (binding.etServerUrl.text.isNullOrBlank()) {
                val (scheme, hostPart) = JellyfinUrls.splitServerUrl(url)
                syncingSchemeText = true
                applyScheme(scheme)
                binding.etServerUrl.setText(hostPart)
                binding.etServerUrl.setSelection(hostPart.length)
                syncingSchemeText = false
            }
        }

        binding.btnLogin.setOnClickListener {
            viewModel.loginByName(
                serverUrl = composeInputServerUrl(),
                username = binding.etUsername.text?.toString().orEmpty(),
                password = binding.etPassword.text?.toString().orEmpty()
            )
        }
        binding.btnQuickConnect.setOnClickListener {
            viewModel.startQuickConnect(composeInputServerUrl())
        }
        binding.btnSettings.setOnClickListener {
            Navigator.push(parentFragmentManager, SettingsFragment())
        }
        listOf(binding.etServerUrl, binding.etUsername, binding.etPassword).forEach { input ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                input,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.SEARCH_BOX
            )
        }
        listOf(binding.btnServerScheme, binding.btnLogin, binding.btnQuickConnect).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.BUTTON
            )
        }
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.btnSettings,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
        )

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    renderState(state)
                }
            }
        }

        if (DeviceFormFactor.isTv(requireContext())) {
            binding.etServerUrl.requestFocus()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout()
    }

    private fun applyResponsiveLayout() {
        val compact = DeviceFormFactor.isCompactWidth(requireContext())
        val density = resources.displayMetrics.density
        binding.layoutLoginBrand.visibility = if (compact) View.GONE else View.VISIBLE
        val lp = binding.cardLogin.layoutParams
        lp.width = if (compact) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            (460 * density).toInt()
        }
        binding.cardLogin.layoutParams = lp
    }

    private fun renderState(state: LoginUiState) {
        when (state) {
            is LoginUiState.Idle -> {
                binding.layoutQuickConnect.visibility = View.GONE
                binding.tvStatus.text = ""
                setActionsEnabled(true)
            }
            is LoginUiState.Loading -> {
                binding.layoutQuickConnect.visibility = View.GONE
                binding.tvStatus.text = state.message
                setActionsEnabled(false)
            }
            is LoginUiState.QuickCode -> {
                binding.layoutQuickConnect.visibility = View.VISIBLE
                binding.tvQuickCode.text = state.code
                binding.tvStatus.setText(R.string.login_status_qc_polling)
                setActionsEnabled(true)
            }
            is LoginUiState.Error -> {
                binding.layoutQuickConnect.visibility = View.GONE
                binding.tvStatus.text = state.message
                setActionsEnabled(true)
            }
            is LoginUiState.Success -> {
                Navigator.replaceRoot(parentFragmentManager, HomeFragment())
            }
        }
    }

    private fun applyScheme(scheme: String) {
        selectedScheme = if (scheme.equals("https://", ignoreCase = true)) "https://" else "http://"
        binding.btnServerScheme.text = selectedScheme
    }

    private fun composeInputServerUrl(): String {
        val raw = binding.etServerUrl.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        return runCatching {
            JellyfinUrls.composeServerUrl(selectedScheme, raw)
        }.getOrElse { raw }
    }

    private fun setActionsEnabled(enabled: Boolean) {
        binding.btnLogin.isEnabled = enabled
        binding.btnQuickConnect.isEnabled = enabled
    }

    override fun onDestroyView() {
        viewModel.cancelQuickConnect()
        super.onDestroyView()
    }
}
