package com.jmgo.jellylite.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.jmgo.jellylite.BuildConfig
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.FragmentSettingsBinding
import com.jmgo.jellylite.ui.MainActivity
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 播放与更新设置页（杜比音效直通 / 杜比视界内核切换 / 手动检查更新，DESIGN §1.2, §5, §7）。
 */
class SettingsFragment : BaseBindingFragment<FragmentSettingsBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentSettingsBinding = FragmentSettingsBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.itemCheckUpdate.text =
            getString(R.string.setting_check_update_fmt, BuildConfig.VERSION_NAME)
        binding.itemCheckUpdate.setOnClickListener {
            (requireActivity() as MainActivity).updateUi.checkManually()
        }
        binding.itemCheckUpdate.requestFocus()
    }
}
