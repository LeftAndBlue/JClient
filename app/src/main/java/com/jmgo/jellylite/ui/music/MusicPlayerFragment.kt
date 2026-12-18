package com.jmgo.jellylite.ui.music

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import coil3.load
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.network.dto.LyricLine
import com.jmgo.jellylite.databinding.FragmentMusicPlayerBinding
import com.jmgo.jellylite.player.music.RepeatMode
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 歌词 / 封面极简音乐播放页（DESIGN §1.2 & §5）。
 * 退出本页不中断播放，交由底部迷你栏持续控制。
 */
class MusicPlayerFragment : BaseBindingFragment<FragmentMusicPlayerBinding>() {

    private val viewModel: MusicPlayerViewModel by viewModels {
        ViewModelFactories.musicPlayer(appContainer())
    }

    private lateinit var lyricAdapter: LyricAdapter
    private var renderedCoverUrl: String? = null
    private var renderedLyrics: List<LyricLine> = emptyList()
    private var lastScrolledIndex: Int = -1
    private var isUserDraggingSeekBar: Boolean = false

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentMusicPlayerBinding = FragmentMusicPlayerBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        lyricAdapter = LyricAdapter()
        binding.rvLyrics.layoutManager = LinearLayoutManager(requireContext())
        binding.rvLyrics.adapter = lyricAdapter

        binding.btnPrev.setOnClickListener { viewModel.prev() }
        binding.btnPlayPause.setOnClickListener { viewModel.togglePause() }
        binding.btnNext.setOnClickListener { viewModel.next() }
        binding.btnRepeat.setOnClickListener { viewModel.cycleRepeatMode() }
        binding.btnShuffle.setOnClickListener { viewModel.toggleShuffle() }

        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    binding.tvPosition.text = formatSec(progress.toDouble())
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserDraggingSeekBar = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserDraggingSeekBar = false
                if (seekBar != null) {
                    viewModel.seekAbsolute(seekBar.progress.toDouble())
                }
            }
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { render(it) }
            }
        }

        binding.btnPlayPause.requestFocus()
    }

    private fun render(state: MusicPlayerUiState) {
        val track = state.track
        if (track == null) {
            binding.tvTrackTitle.setText(R.string.music_player_empty)
            binding.tvTrackSubtitle.text = ""
            binding.tvQueueInfo.visibility = View.GONE
            binding.ivCover.setImageDrawable(null)
            renderedCoverUrl = null
        } else {
            binding.tvTrackTitle.text = track.name.orEmpty()
            val artist = track.albumArtist ?: getString(R.string.music_unknown_artist)
            val album = track.album
            binding.tvTrackSubtitle.text = if (album.isNullOrBlank()) artist else "$artist · $album"

            if (state.queueSize > 0 && state.queueIndex >= 0) {
                binding.tvQueueInfo.visibility = View.VISIBLE
                binding.tvQueueInfo.text = getString(
                    R.string.music_player_track_index_fmt,
                    state.queueIndex + 1,
                    state.queueSize
                )
            } else {
                binding.tvQueueInfo.visibility = View.GONE
            }

            if (state.coverUrl != renderedCoverUrl) {
                renderedCoverUrl = state.coverUrl
                if (state.coverUrl.isNullOrBlank()) {
                    binding.ivCover.setImageDrawable(null)
                } else {
                    binding.ivCover.load(state.coverUrl)
                }
            }
        }

        binding.btnPlayPause.setText(
            if (state.paused) R.string.music_player_play else R.string.music_player_pause
        )
        binding.btnRepeat.setText(
            when (state.repeatMode) {
                RepeatMode.ALL -> R.string.music_player_repeat_all
                RepeatMode.ONE -> R.string.music_player_repeat_one
                RepeatMode.OFF -> R.string.music_player_repeat_off
            }
        )
        binding.btnShuffle.setText(
            if (state.shuffle) R.string.music_player_shuffle_on else R.string.music_player_shuffle_off
        )

        val fallbackDurationSec = ((track?.runTimeTicks ?: 0L) / 10_000_000.0).coerceAtLeast(0.0)
        val totalSec = if (state.durationSec > 0.5) state.durationSec else fallbackDurationSec
        val maxInt = totalSec.toInt().coerceAtLeast(1)
        val posInt = state.positionSec.toInt().coerceIn(0, maxInt)
        if (!isUserDraggingSeekBar) {
            binding.seekBar.max = maxInt
            binding.seekBar.progress = posInt
            binding.tvPosition.text = formatSec(state.positionSec)
        }
        binding.tvDuration.text = formatSec(totalSec)

        if (state.lyrics != renderedLyrics) {
            renderedLyrics = state.lyrics
            lastScrolledIndex = -1
            lyricAdapter.submitLyrics(state.lyrics, state.activeLyricIndex)
        } else {
            lyricAdapter.setActiveIndex(state.activeLyricIndex)
        }

        if (state.lyrics.isEmpty()) {
            binding.rvLyrics.visibility = View.GONE
            binding.tvNoLyrics.visibility = View.VISIBLE
        } else {
            binding.rvLyrics.visibility = View.VISIBLE
            binding.tvNoLyrics.visibility = View.GONE
            if (state.activeLyricIndex >= 0 && state.activeLyricIndex != lastScrolledIndex) {
                lastScrolledIndex = state.activeLyricIndex
                val lm = binding.rvLyrics.layoutManager as? LinearLayoutManager
                val offset = (binding.rvLyrics.height / 3).coerceAtLeast(48)
                lm?.scrollToPositionWithOffset(state.activeLyricIndex, offset)
            }
        }
    }

    private fun formatSec(seconds: Double): String {
        val total = seconds.toLong().coerceAtLeast(0L)
        val m = total / 60L
        val s = total % 60L
        return String.format(Locale.US, "%02d:%02d", m, s)
    }
}
