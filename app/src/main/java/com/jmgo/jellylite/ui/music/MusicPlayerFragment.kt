package com.jmgo.jellylite.ui.music

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import coil3.BitmapImage
import coil3.load
import coil3.request.allowHardware
import coil3.request.allowRgb565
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
    private val seekHandler = Handler(Looper.getMainLooper())
    private var renderedCoverUrl: String? = null
    private var renderedLyrics: List<LyricLine> = emptyList()
    private var lastScrolledIndex: Int = -1
    private var isUserDraggingSeekBar: Boolean = false
    private var isKeySeeking: Boolean = false
    private var pendingKeySeekSec: Int = 0
    private var lastRenderedPaused: Boolean? = null

    private val clearKeySeekGuardRunnable = Runnable {
        isKeySeeking = false
    }

    private val commitKeySeekRunnable = Runnable {
        commitKeySeek()
    }

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentMusicPlayerBinding = FragmentMusicPlayerBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }
        binding.ivCover.outlineProvider = ViewOutlineProvider.BACKGROUND
        binding.ivCover.clipToOutline = true
        applyAmbientBackground(null)
        applyResponsiveLayout()

        lyricAdapter = LyricAdapter { line ->
            val startTicks = line.start ?: return@LyricAdapter
            viewModel.seekAbsolute((startTicks / 10_000_000.0).coerceAtLeast(0.0))
        }
        binding.rvLyrics.layoutManager = LinearLayoutManager(requireContext())
        binding.rvLyrics.adapter = lyricAdapter

        binding.btnPrev.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playDirectionalNudge(it, direction = -1)
            viewModel.prev()
        }
        binding.btnPlayPause.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playTogglePulse(it)
            viewModel.togglePause()
        }
        binding.btnNext.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playDirectionalNudge(it, direction = 1)
            viewModel.next()
        }
        binding.btnRepeat.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playSpinTick(it, degrees = 24f)
            viewModel.cycleRepeatMode()
        }
        binding.btnShuffle.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            viewModel.toggleShuffle()
        }
        binding.btnStopMusic.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            viewModel.stop()
            Navigator.pop(parentFragmentManager)
        }

        listOf(binding.btnBack, binding.btnPrev, binding.btnPlayPause, binding.btnNext).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
            )
        }
        listOf(binding.btnRepeat, binding.btnShuffle, binding.btnStopMusic).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.PILL
            )
        }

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

        // 遥控器焦点落到进度条时，左右方向键支持连续预览 ±5s / 长按 ±15s 并防抖提交跳转
        binding.seekBar.setOnKeyListener { _, keyCode, event ->
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val dir = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                        val easedT = com.jmgo.jellylite.tvremote.RemoteRepeatEasing.cubicEaseInOut(
                            (event.repeatCount.toFloat() / 10f).coerceIn(0f, 1f)
                        )
                        val step = (5 + kotlin.math.round(13f * easedT).toInt()).coerceIn(5, 18)
                        val maxSec = binding.seekBar.max.coerceAtLeast(1)
                        val baseSec = if (isKeySeeking) pendingKeySeekSec else binding.seekBar.progress
                        pendingKeySeekSec = (baseSec + dir * step).coerceIn(0, maxSec)
                        isKeySeeking = true
                        binding.seekBar.progress = pendingKeySeekSec
                        binding.tvPosition.text = formatSec(pendingKeySeekSec.toDouble())
                        seekHandler.removeCallbacks(clearKeySeekGuardRunnable)
                        seekHandler.removeCallbacks(commitKeySeekRunnable)
                        seekHandler.postDelayed(commitKeySeekRunnable, KEY_SEEK_DEBOUNCE_MS)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        if (isKeySeeking) {
                            commitKeySeek()
                        } else {
                            viewModel.togglePause()
                        }
                    }
                    true
                }
                else -> false
            }
        }
        binding.seekBar.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && isKeySeeking) {
                commitKeySeek()
            }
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
            binding.layoutMusicLeft.gravity = Gravity.CENTER_HORIZONTAL
            binding.layoutMusicLeft.setPadding(0, 0, 0, (12 * density).toInt())

            val coverPx = (150 * density).toInt()
            coverLp.width = coverPx
            coverLp.height = coverPx

            lyricsLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            lyricsLp.height = 0
            lyricsLp.weight = 1f
        } else {
            leftLp.width = (400 * density).toInt()
            leftLp.height = ViewGroup.LayoutParams.MATCH_PARENT
            binding.layoutMusicLeft.gravity = Gravity.CENTER
            binding.layoutMusicLeft.setPadding(0, 0, (28 * density).toInt(), 0)

            // 按屏幕可用高度扣除根容器上下内边距后自适应封面尺寸，给下方播控与循环/随机/停止按钮留足纵向空间，避免 540dp TV 屏挤压重叠与无法聚焦
            val rootPadVDp = (binding.layoutMusicPlayerRoot.paddingTop + binding.layoutMusicPlayerRoot.paddingBottom) / density
            val availHeightDp = (resources.displayMetrics.heightPixels / density) - rootPadVDp
            val coverDp = (availHeightDp - 290f).coerceIn(148f, 224f)
            val coverPx = (coverDp * density).toInt()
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
            applyAmbientBackground(null)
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
                    applyAmbientBackground(null)
                } else {
                    binding.ivCover.load(state.coverUrl) {
                        // 音乐播放页需对封面位图执行 CPU 像素采样取色，仅此处局部关闭硬件位图
                        allowHardware(false)
                        allowRgb565(false)
                        listener(
                            onSuccess = { _, result ->
                                if (bindingOrNull == null) return@listener
                                val bmp = (result.image as? BitmapImage)?.bitmap
                                applyAmbientBackground(bmp?.let { extractAmbientColor(it) })
                            },
                            onError = { _, _ ->
                                if (bindingOrNull == null) return@listener
                                applyAmbientBackground(null)
                            }
                        )
                    }
                }
            }
        }

        if (lastRenderedPaused != state.paused) {
            val wasInitialized = lastRenderedPaused != null
            lastRenderedPaused = state.paused
            binding.btnPlayPause.setImageResource(
                if (state.paused) R.drawable.ic_play else R.drawable.ic_pause
            )
            if (wasInitialized) {
                com.jmgo.jellylite.ui.common.UiAnimations.playTogglePulse(binding.btnPlayPause)
            }
        }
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
        if (!isUserDraggingSeekBar && !isKeySeeking) {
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
            binding.layoutNoLyrics.visibility = View.VISIBLE
            binding.tvNoLyricsHint.text = track?.let {
                val artist = it.albumArtist?.takeIf { a -> a.isNotBlank() }
                val album = it.album?.takeIf { a -> a.isNotBlank() }
                listOfNotNull(artist, album).joinToString(" · ")
                    .ifBlank { getString(R.string.music_player_no_lyrics_hint) }
            } ?: getString(R.string.music_player_no_lyrics_hint)
        } else {
            binding.rvLyrics.visibility = View.VISIBLE
            binding.layoutNoLyrics.visibility = View.GONE
            if (state.activeLyricIndex >= 0 && state.activeLyricIndex != lastScrolledIndex) {
                lastScrolledIndex = state.activeLyricIndex
                val lm = binding.rvLyrics.layoutManager as? LinearLayoutManager
                val offset = (binding.rvLyrics.height / 3).coerceAtLeast(48)
                lm?.scrollToPositionWithOffset(state.activeLyricIndex, offset)
            }
        }
    }

    private fun applyAmbientBackground(accentColor: Int?) {
        val b = bindingOrNull ?: return
        val ctx = context ?: return
        val baseBg = ContextCompat.getColor(ctx, R.color.bg_window)
        val canvasTop = ContextCompat.getColor(ctx, R.color.bg_canvas_start)
        val fallbackAccent = ContextCompat.getColor(ctx, R.color.accent_primary)
        val tint = accentColor ?: fallbackAccent
        val topRatio = if (accentColor != null) 0.34f else 0.14f
        val midRatio = topRatio * 0.45f
        val topColor = ColorUtils.blendARGB(canvasTop, tint, topRatio)
        val midColor = ColorUtils.blendARGB(baseBg, tint, midRatio)
        val endColor = ContextCompat.getColor(ctx, R.color.bg_canvas_end)
        b.layoutMusicPlayerRoot.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(topColor, midColor, endColor)
        )
    }

    private fun extractAmbientColor(bitmap: Bitmap): Int? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val sampleBmp = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        } else {
            bitmap
        }
        return try {
            val cols = 8
            val rows = 8
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0L
            val hsv = FloatArray(3)
            for (y in 0 until rows) {
                val py = ((y + 0.5f) * sampleBmp.height / rows).toInt().coerceIn(0, sampleBmp.height - 1)
                for (x in 0 until cols) {
                    val px = ((x + 0.5f) * sampleBmp.width / cols).toInt().coerceIn(0, sampleBmp.width - 1)
                    val pixel = sampleBmp.getPixel(px, py)
                    if (Color.alpha(pixel) < 128) continue
                    Color.colorToHSV(pixel, hsv)
                    if (hsv[2] < 0.12f || (hsv[1] < 0.08f && hsv[2] > 0.92f)) continue
                    val weight = (1 + (hsv[1] * 3f).toInt()).toLong()
                    rSum += Color.red(pixel) * weight
                    gSum += Color.green(pixel) * weight
                    bSum += Color.blue(pixel) * weight
                    count += weight
                }
            }
            if (count == 0L) null else Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
        } finally {
            if (sampleBmp !== bitmap) {
                sampleBmp.recycle()
            }
        }
    }

    private fun commitKeySeek() {
        seekHandler.removeCallbacks(commitKeySeekRunnable)
        seekHandler.removeCallbacks(clearKeySeekGuardRunnable)
        if (!isKeySeeking) return
        val targetSec = pendingKeySeekSec
        viewModel.seekAbsolute(targetSec.toDouble())
        seekHandler.postDelayed(clearKeySeekGuardRunnable, KEY_SEEK_SETTLE_MS)
    }

    private fun formatSec(seconds: Double): String {
        val total = seconds.toLong().coerceAtLeast(0L)
        val m = total / 60L
        val s = total % 60L
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    override fun onDestroyView() {
        seekHandler.removeCallbacksAndMessages(null)
        renderedCoverUrl = null
        renderedLyrics = emptyList()
        lastScrolledIndex = -1
        isUserDraggingSeekBar = false
        isKeySeeking = false
        lastRenderedPaused = null
        super.onDestroyView()
    }

    companion object {
        private const val KEY_SEEK_DEBOUNCE_MS = 350L
        private const val KEY_SEEK_SETTLE_MS = 300L
    }
}
