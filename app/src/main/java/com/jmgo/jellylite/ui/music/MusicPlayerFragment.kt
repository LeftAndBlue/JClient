package com.jmgo.jellylite.ui.music

import android.view.LayoutInflater
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentMusicPlayerBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 歌词 / 封面极简音乐播放页（DESIGN §1.2 & §5）。
 */
class MusicPlayerFragment : BaseBindingFragment<FragmentMusicPlayerBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentMusicPlayerBinding = FragmentMusicPlayerBinding.inflate(inflater, container, false)
}
