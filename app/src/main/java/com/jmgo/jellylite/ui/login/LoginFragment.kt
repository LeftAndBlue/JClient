package com.jmgo.jellylite.ui.login

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentLoginBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.home.HomeFragment
import com.jmgo.jellylite.ui.settings.SettingsFragment

/**
 * 登录页（DESIGN §1.2 & §3.2-A）。
 * 含占位入口按钮以验证单 Activity 导航、设置页手动检查更新及返回键栈管理。
 */
class LoginFragment : BaseBindingFragment<FragmentLoginBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentLoginBinding = FragmentLoginBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.btnEnterHome.setOnClickListener {
            Navigator.push(parentFragmentManager, HomeFragment())
        }
        binding.btnOpenSettings.setOnClickListener {
            Navigator.push(parentFragmentManager, SettingsFragment())
        }
        binding.btnEnterHome.requestFocus()
    }
}
