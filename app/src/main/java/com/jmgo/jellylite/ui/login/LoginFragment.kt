package com.jmgo.jellylite.ui.login

import android.content.res.Configuration
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jmgo.jellylite.R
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

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentLoginBinding = FragmentLoginBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyResponsiveLayout()

        viewModel.prefillServerUrl.value?.let { url ->
            if (binding.etServerUrl.text.isNullOrBlank()) {
                binding.etServerUrl.setText(url)
            }
        }

        binding.btnLogin.setOnClickListener {
            viewModel.loginByName(
                serverUrl = binding.etServerUrl.text?.toString().orEmpty(),
                username = binding.etUsername.text?.toString().orEmpty(),
                password = binding.etPassword.text?.toString().orEmpty()
            )
        }
        binding.btnQuickConnect.setOnClickListener {
            viewModel.startQuickConnect(binding.etServerUrl.text?.toString().orEmpty())
        }
        binding.btnSettings.setOnClickListener {
            Navigator.push(parentFragmentManager, SettingsFragment())
        }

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
        val lp = binding.cardLogin.layoutParams
        val density = resources.displayMetrics.density
        lp.width = if (DeviceFormFactor.isCompactWidth(requireContext())) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            (480 * density).toInt()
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

    private fun setActionsEnabled(enabled: Boolean) {
        binding.btnLogin.isEnabled = enabled
        binding.btnQuickConnect.isEnabled = enabled
    }

    override fun onDestroyView() {
        viewModel.cancelQuickConnect()
        super.onDestroyView()
    }
}
