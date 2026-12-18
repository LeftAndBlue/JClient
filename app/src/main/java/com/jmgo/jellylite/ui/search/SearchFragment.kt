package com.jmgo.jellylite.ui.search

import android.view.LayoutInflater
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentSearchBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 遥控器友好搜索页（DESIGN §1.2 & §6 M2）。
 */
class SearchFragment : BaseBindingFragment<FragmentSearchBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentSearchBinding = FragmentSearchBinding.inflate(inflater, container, false)
}
