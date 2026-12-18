package com.jmgo.jellylite.ui.music

import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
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
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.Navigator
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

        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }
        applyResponsiveLayout()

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

        // 遥控器焦点落到进度条时，左右方向键支持 ±5s / 长按 ±15s 快进退
        binding.seekBar.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) {
                return@setOnKeyListener false
            }
            val dir = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
            val step = if (event.repeatCount > 4) 15 else 5
            val maxSec = binding.seekBar.max.coerceAtLeast(1)
            val targetSec = (binding.seekBar.progress + dir * step).coerceIn(0, maxSec)
            binding.seekBar.progress = targetSec
            binding.tvPosition.text = formatSec(targetSec.toDouble())
            viewModel.seekAbsolute(targetSec.toDouble())
            true
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { render(it) }
            }
        }

        if (isTv) {
            binding.btnPlayPause.requestFocus()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout()
    }

    private fun applyResponsiveLayout() {
        val compact = DeviceFormFactor.isCompactWidth(requireContext())
        val density = resources.displayMetrics.density
        binding.layoutMusicPlayerRoot.orientation =
            if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL

        val leftLp = binding.layoutMusicLeft.layoutParams as LinearLayout.LayoutParams
        val lyricsLp = binding.layoutLyricsPane.layoutParams as LinearLayout.LayoutParams
        val coverLp = binding.ivCover.layoutParams

        if (compact) {
            leftLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            leftLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            binding.layoutMusicLeft.setPadding(0, 0, 0, (12 * density).toInt())

            val coverPx = (150 * density).toInt()
            coverLp.width = coverPx
            coverLp.height = coverPx

            lyricsLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            lyricsLp.height = 0
            lyricsLp.weight = 1f
        } else {
            leftLp.width = (380 * density).toInt()
            leftLp.height = ViewGroup.LayoutParams.MATCH_PARENT
            binding.layoutMusicLeft.setPadding(0, 0, (24 * density).toInt(), 0)

            val coverPx = (240 * density).toInt()
            coverLp.width = coverPx
            coverLp.height = coverPx

            lyricsLp.width = 0
            lyricsLp.height = ViewGroup.LayoutParams.MATCH_PARENT
            lyricsLp.weight = 1f
        }
        binding.layoutMusicLeft.layoutParams = leftLp
        binding.ivCover.layoutParams = coverLp
        binding.layoutLyricsPane.layoutParams = lyricsLp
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

        binding.btnPlayPause.setImageResource(
            if (state.paused) R.drawable.ic_play else R.drawable.ic_pause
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

    override fun onDestroyView() {
        renderedCoverUrl = null
        renderedLyrics = emptyList()
        lastScrolledIndex = -1
        isUserDraggingSeekBar = false
        super.onDestroyView()
    }
}
