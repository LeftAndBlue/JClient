package com.jmgo.jellylite.ui.livetv

import android.view.LayoutInflater
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentLivetvBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 左侧频道列表 + 当前/下一档 EPG 节目单 + 全屏切台页（DESIGN §1.2 & §5）。
 */
class LiveTvFragment : BaseBindingFragment<FragmentLivetvBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentLivetvBinding = FragmentLivetvBinding.inflate(inflater, container, false)
}
