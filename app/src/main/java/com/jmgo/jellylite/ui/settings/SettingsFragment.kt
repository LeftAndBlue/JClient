package com.jmgo.jellylite.ui.settings

import android.view.LayoutInflater
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentSettingsBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 播放设置页（杜比音效直通 / 杜比视界内核切换，DESIGN §1.2 & §5）。
 */
class SettingsFragment : BaseBindingFragment<FragmentSettingsBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentSettingsBinding = FragmentSettingsBinding.inflate(inflater, container, false)
}
