package com.jmgo.jellylite.ui.music

import android.view.LayoutInflater
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentMusicBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 专辑 / 歌手 / 歌曲列表页（DESIGN §1.2 & §6 M3）。
 */
class MusicFragment : BaseBindingFragment<FragmentMusicBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentMusicBinding = FragmentMusicBinding.inflate(inflater, container, false)
}
