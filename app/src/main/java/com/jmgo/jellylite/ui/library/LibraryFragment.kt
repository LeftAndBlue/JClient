package com.jmgo.jellylite.ui.library

import android.view.LayoutInflater
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentLibraryBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 影视库网格列表 + 顶部极简筛选条（DESIGN §1.2 & §5）。
 */
class LibraryFragment : BaseBindingFragment<FragmentLibraryBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentLibraryBinding = FragmentLibraryBinding.inflate(inflater, container, false)
}
