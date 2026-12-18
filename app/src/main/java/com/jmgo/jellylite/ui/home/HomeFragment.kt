package com.jmgo.jellylite.ui.home

import android.view.LayoutInflater
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentHomeBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 首页（左侧极简导航 rail + 右侧「继续观看」与媒体库网格，DESIGN §1.2 & §5）。
 */
class HomeFragment : BaseBindingFragment<FragmentHomeBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentHomeBinding = FragmentHomeBinding.inflate(inflater, container, false)
}
