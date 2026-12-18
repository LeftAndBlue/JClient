package com.jmgo.jellylite.ui.player

import android.view.LayoutInflater
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentPlayerBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 全屏视频 / 直播播放页占位（DESIGN §1.2 & §5）。
 * 框架阶段仅提供 SurfaceView 视图占位，不初始化 libmpv。
 */
class PlayerFragment : BaseBindingFragment<FragmentPlayerBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentPlayerBinding = FragmentPlayerBinding.inflate(inflater, container, false)
}
