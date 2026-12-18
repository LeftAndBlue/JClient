package com.jmgo.jellylite.ui.player

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.network.dto.MediaSegmentDto
import com.jmgo.jellylite.core.settings.VideoBitrateOption
import com.jmgo.jellylite.databinding.FragmentPlayerBinding
import com.jmgo.jellylite.player.engine.AspectRatioMode
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 全屏视频播放页（支持 SurfaceView、Exo SubtitleView、Trickplay 进度预览与遥控器快操作，DESIGN §1.2, §4.3, §5）。
 */
@OptIn(markerClass = [UnstableApi::class])
class PlayerFragment : BaseBindingFragment<FragmentPlayerBinding>(), KeyHandler {

    private val viewModel: PlayerViewModel by viewModels {
        ViewModelFactories.player(appContainer())
    }

    private enum class ActivePanel {
        NONE,
        QUALITY,
        SPEED,
        SUBTITLE,
        AV
    }

    private val seekHandler = Handler(Looper.getMainLooper())
    private var isSeeking = false
    private var pendingSeekMs = 0L
    private var touchHudVisible = false
    private var activePanel = ActivePanel.NONE

    private val hideTouchHudRunnable = Runnable {
        hideTouchHud()
    }

    private val commitSeekRunnable = Runnable {
        if (!isSeeking) return@Runnable
        isSeeking = false
        viewModel.commitSeek(pendingSeekMs / 1000.0)
        viewModel.clearPreview()
        if (view != null && !touchHudVisible) {
            binding.seekBar.visibility = View.GONE
            binding.tvSeekTime.visibility = View.GONE
            binding.trickplayPreview.hide()
            binding.layoutTouchBottom.setBackgroundColor(0)
        }
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            val rect = holder.surfaceFrame
            viewModel.onSurfaceReady(holder.surface, rect.width(), rect.height())
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            viewModel.onSurfaceSizeChanged(width, height)
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            viewModel.onSurfaceDestroyed()
        }
    }

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentPlayerBinding = FragmentPlayerBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.surface.holder.addCallback(surfaceCallback)
        binding.surface.setOnClickListener {
            if (activePanel != ActivePanel.NONE) {
                closePanel()
                scheduleHideTouchHud()
            } else {
                toggleTouchHud()
            }
        }

        binding.btnPlayerBack.setOnClickListener { Navigator.pop(parentFragmentManager) }
        binding.btnPlayerChapters.setOnClickListener {
            closePanel()
            showChaptersDialog()
            scheduleHideTouchHud()
        }
        binding.btnPlayerEpisodes.setOnClickListener {
            closePanel()
            showEpisodesDialog()
            scheduleHideTouchHud()
        }
        binding.btnPlayerMenu.setOnClickListener {
            closePanel()
            showControlMenuDialog()
            scheduleHideTouchHud()
        }
        binding.btnPlayerQuality.setOnClickListener { togglePanel(ActivePanel.QUALITY) }
        binding.btnPlayerSpeed.setOnClickListener { togglePanel(ActivePanel.SPEED) }
        binding.btnPlayerSubtitle.setOnClickListener { togglePanel(ActivePanel.SUBTITLE) }
        binding.btnPlayerAv.setOnClickListener { togglePanel(ActivePanel.AV) }
        binding.btnPanelClose.setOnClickListener {
            closePanel()
            scheduleHideTouchHud()
        }
        binding.btnAspectFit.setOnClickListener {
            viewModel.setAspectRatioMode(AspectRatioMode.FIT)
        }
        binding.btnAspect169.setOnClickListener {
            viewModel.setAspectRatioMode(AspectRatioMode.RATIO_16_9)
        }
        binding.btnAspectFill.setOnClickListener {
            viewModel.setAspectRatioMode(AspectRatioMode.FILL)
        }
        binding.btnPlayerPlayPause.setOnClickListener {
            viewModel.togglePause()
            scheduleHideTouchHud()
        }
        binding.btnPlayerRew.setOnClickListener {
            seekRelativeTouch(-viewModel.seekStepSeconds.value.toDouble())
        }
        binding.btnPlayerFwd.setOnClickListener {
            seekRelativeTouch(viewModel.seekStepSeconds.value.toDouble())
        }
        binding.btnPlayerPrev.setOnClickListener {
            closePanel()
            viewModel.playPreviousEpisode()
            scheduleHideTouchHud()
        }
        binding.btnPlayerNext.setOnClickListener {
            closePanel()
            viewModel.playNextEpisode()
            scheduleHideTouchHud()
        }

        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val durationMs = effectiveDurationMs()
                pendingSeekMs = (progress * 1000L).let {
                    if (durationMs > 0L) it.coerceIn(0L, durationMs) else it.coerceAtLeast(0L)
                }
                binding.tvSeekTime.text = "${formatTime(pendingSeekMs)} / ${formatTime(durationMs)}"
                viewModel.onSeekPreview(pendingSeekMs)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isSeeking = true
                seekHandler.removeCallbacks(hideTouchHudRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeeking = false
                viewModel.commitSeek(pendingSeekMs / 1000.0)
                viewModel.clearPreview()
                scheduleHideTouchHud()
            }
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.currentItem.collect { item ->
                        binding.tvHudTitle.text = item?.name.orEmpty()
                    }
                }
                launch {
                    viewModel.activeSkipSegment.collect { segment ->
                        renderSkipSegmentButton(segment)
                    }
                }
                launch {
                    viewModel.hasPreviousEpisode.collect { hasPrev ->
                        binding.btnPlayerPrev.alpha = if (hasPrev) 1.0f else 0.45f
                    }
                }
                launch {
                    viewModel.hasNextEpisode.collect { hasNext ->
                        binding.btnPlayerNext.alpha = if (hasNext) 1.0f else 0.45f
                    }
                }
                launch {
                    viewModel.seekStepSeconds.collect { sec ->
                        binding.btnPlayerRew.contentDescription =
                            getString(R.string.player_hud_rew_fmt, sec)
                        binding.btnPlayerFwd.contentDescription =
                            getString(R.string.player_hud_fwd_fmt, sec)
                    }
                }
                launch {
                    viewModel.selectedBitrate.collect { bitrate ->
                        binding.btnPlayerQuality.text = bitrate.shortLabel
                        updatePillHighlights()
                        if (activePanel == ActivePanel.QUALITY) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.episodesFlow.collect { eps ->
                        if (touchHudVisible) {
                            binding.btnPlayerEpisodes.visibility =
                                if (eps.isNotEmpty()) View.VISIBLE else View.GONE
                        }
                    }
                }
                launch {
                    viewModel.selectedSpeed.collect { speed ->
                        binding.btnPlayerSpeed.text = getString(
                            R.string.player_hud_speed_fmt,
                            PlayerViewModel.formatSpeedLabel(speed)
                        )
                        updatePillHighlights()
                        if (activePanel == ActivePanel.SPEED) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.aspectRatioMode.collect {
                        applyVideoAspectRatio()
                        if (activePanel == ActivePanel.AV) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.selectedAudioTrackId.collect {
                        if (activePanel == ActivePanel.AV) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.selectedSubtitleTrackId.collect {
                        if (activePanel == ActivePanel.SUBTITLE) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.engineState.map { it.videoAspectRatio }.distinctUntilChanged().collect {
                        applyVideoAspectRatio()
                    }
                }
                launch {
                    viewModel.engineState.map { it.audioTracks }.distinctUntilChanged().collect {
                        if (activePanel == ActivePanel.AV) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.engineState.map { it.subtitleTracks }.distinctUntilChanged().collect {
                        if (activePanel == ActivePanel.SUBTITLE) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.engineState.collect { engine ->
                        binding.btnPlayerPlayPause.setImageResource(
                            if (engine.paused) R.drawable.ic_player_play_dark else R.drawable.ic_player_pause_dark
                        )
                        if (touchHudVisible && !isSeeking) {
                            val durMs = effectiveDurationMs()
                            val posMs = (engine.positionSec * 1000.0).toLong().coerceAtLeast(0L)
                            val maxSec = (durMs / 1000L).toInt().coerceAtLeast(1)
                            val curSec = (posMs / 1000L).toInt().coerceIn(0, maxSec)
                            binding.seekBar.max = maxSec
                            binding.seekBar.progress = curSec
                            binding.tvSeekTime.text = "${formatTime(posMs)} / ${formatTime(durMs)}"
                        }
                    }
                }
                launch {
                    viewModel.activeEngine.collect { engine ->
                        if (engine is ExoEngine) {
                            binding.subtitleView.visibility = View.VISIBLE
                            engine.attachSubtitleView(binding.subtitleView)
                        } else {
                            binding.subtitleView.visibility = View.GONE
                        }
                        applyVideoAspectRatio()
                    }
                }
                launch {
                    viewModel.isLoading.collect { loading ->
                        binding.tvTitle.visibility = if (loading) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    viewModel.previewState.collect { preview ->
                        if (preview != null && isSeeking) {
                            binding.trickplayPreview.show(preview.bitmap, preview.frame)
                        } else {
                            binding.trickplayPreview.hide()
                        }
                    }
                }
                launch {
                    viewModel.uiEvents.collect { evt ->
                        when (evt) {
                            is PlayerUiEvent.ShowToast -> {
                                Toast.makeText(requireContext(), evt.message, Toast.LENGTH_LONG).show()
                            }
                            is PlayerUiEvent.ExitPlayer -> {
                                Navigator.pop(parentFragmentManager)
                            }
                        }
                    }
                }
            }
        }

        val itemId = arguments?.getString(ARG_ITEM_ID).orEmpty()
        val resumeTicks = arguments?.takeIf { it.containsKey(ARG_RESUME_TICKS) }
            ?.getLong(ARG_RESUME_TICKS)
        if (itemId.isNotBlank()) {
            viewModel.prepare(itemId, resumeTicks)
        }
    }

    private fun toggleTouchHud() {
        if (touchHudVisible) hideTouchHud() else showTouchHud()
    }

    private fun effectiveDurationMs(): Long {
        val engineDurMs = (viewModel.engineState.value.durationSec * 1000.0).toLong()
        if (engineDurMs > 500L) return engineDurMs
        val itemTicks = viewModel.currentItem.value?.runTimeTicks ?: 0L
        return (itemTicks / 10_000L).coerceAtLeast(0L)
    }

    private fun showTouchHud() {
        touchHudVisible = true
        binding.layoutTouchTop.visibility = View.VISIBLE
        binding.layoutTouchBottom.setBackgroundResource(R.drawable.bg_player_bottom_gradient)
        binding.layoutTouchBottomControls.visibility = View.VISIBLE
        binding.btnPlayerChapters.visibility =
            if (viewModel.chapters().isNotEmpty()) View.VISIBLE else View.GONE
        binding.btnPlayerEpisodes.visibility =
            if (viewModel.episodes().isNotEmpty()) View.VISIBLE else View.GONE
        binding.seekBar.visibility = View.VISIBLE
        binding.tvSeekTime.visibility = View.VISIBLE
        binding.btnPlayerPrev.alpha = if (viewModel.hasPreviousEpisode.value) 1.0f else 0.45f
        binding.btnPlayerNext.alpha = if (viewModel.hasNextEpisode.value) 1.0f else 0.45f
        binding.btnPlayerQuality.text = viewModel.selectedBitrate.value.shortLabel
        binding.btnPlayerSpeed.text = getString(
            R.string.player_hud_speed_fmt,
            PlayerViewModel.formatSpeedLabel(viewModel.selectedSpeed.value)
        )
        updatePillHighlights()

        val engine = viewModel.engineState.value
        val durMs = effectiveDurationMs()
        val posMs = (engine.positionSec * 1000.0).toLong().coerceAtLeast(0L)
        val maxSec = (durMs / 1000L).toInt().coerceAtLeast(1)
        binding.seekBar.max = maxSec
        binding.seekBar.progress = (posMs / 1000L).toInt().coerceIn(0, maxSec)
        binding.tvSeekTime.text = "${formatTime(posMs)} / ${formatTime(durMs)}"
        if (activePanel == ActivePanel.NONE) {
            scheduleHideTouchHud()
        }
    }

    private fun hideTouchHud() {
        touchHudVisible = false
        seekHandler.removeCallbacks(hideTouchHudRunnable)
        closePanel()
        if (view == null) return
        binding.layoutTouchTop.visibility = View.GONE
        binding.layoutTouchBottomControls.visibility = View.GONE
        if (!isSeeking) {
            binding.seekBar.visibility = View.GONE
            binding.tvSeekTime.visibility = View.GONE
            binding.trickplayPreview.hide()
            binding.layoutTouchBottom.setBackgroundColor(0)
        }
    }

    private fun scheduleHideTouchHud() {
        seekHandler.removeCallbacks(hideTouchHudRunnable)
        if (activePanel == ActivePanel.NONE) {
            seekHandler.postDelayed(hideTouchHudRunnable, TOUCH_HUD_AUTO_HIDE_MS)
        }
    }

    private fun togglePanel(panel: ActivePanel) {
        if (activePanel == panel) {
            closePanel()
            scheduleHideTouchHud()
        } else {
            openPanel(panel)
        }
    }

    private fun openPanel(panel: ActivePanel) {
        if (!touchHudVisible) {
            showTouchHud()
        }
        activePanel = panel
        seekHandler.removeCallbacks(hideTouchHudRunnable)
        binding.layoutPlayerPanel.visibility = View.VISIBLE
        renderActivePanel()
        updatePillHighlights()
    }

    private fun closePanel() {
        activePanel = ActivePanel.NONE
        if (view == null) return
        binding.layoutPlayerPanel.visibility = View.GONE
        updatePillHighlights()
    }

    private fun updatePillHighlights() {
        if (view == null) return
        val speed = viewModel.selectedSpeed.value
        val bitrate = viewModel.selectedBitrate.value
        binding.btnPlayerQuality.isSelected =
            activePanel == ActivePanel.QUALITY || !bitrate.isDirectPlay
        binding.btnPlayerSpeed.isSelected =
            activePanel == ActivePanel.SPEED || kotlin.math.abs(speed - 1.0) > 1e-6
        binding.btnPlayerSubtitle.isSelected = activePanel == ActivePanel.SUBTITLE
        binding.btnPlayerAv.isSelected = activePanel == ActivePanel.AV
    }

    private fun renderActivePanel() {
        if (view == null) return
        val container = binding.panelOptionsContainer
        container.removeAllViews()
        when (activePanel) {
            ActivePanel.NONE -> Unit
            ActivePanel.QUALITY -> {
                binding.tvPanelTitle.setText(R.string.player_panel_quality_title)
                binding.layoutPanelAspect.visibility = View.GONE
                val currentBitrate = viewModel.selectedBitrate.value
                val srcBitrate = viewModel.currentSourceBitrateBps()
                for (option in viewModel.availableBitrates()) {
                    val label = if (option == VideoBitrateOption.ORIGINAL) {
                        VideoBitrateOption.formatOriginalLabel(srcBitrate)
                    } else {
                        option.displayLabel
                    }
                    container.addView(
                        buildOptionRow(label = label, selected = option == currentBitrate) {
                            viewModel.setBitrate(option)
                            closePanel()
                            scheduleHideTouchHud()
                        }
                    )
                }
            }
            ActivePanel.SPEED -> {
                binding.tvPanelTitle.setText(R.string.player_panel_speed_title)
                binding.layoutPanelAspect.visibility = View.GONE
                val currentSpeed = viewModel.selectedSpeed.value
                val speeds = doubleArrayOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)
                for (sp in speeds) {
                    val base = PlayerViewModel.formatSpeedLabel(sp)
                    val label = if (kotlin.math.abs(sp - 1.0) < 1e-6) "$base (正常)" else base
                    val selected = kotlin.math.abs(currentSpeed - sp) < 1e-6
                    container.addView(
                        buildOptionRow(label = label, selected = selected) {
                            viewModel.setSpeed(sp)
                            closePanel()
                            scheduleHideTouchHud()
                        }
                    )
                }
            }
            ActivePanel.SUBTITLE -> {
                binding.tvPanelTitle.setText(R.string.player_panel_subtitle_title)
                binding.layoutPanelAspect.visibility = View.GONE
                val selectedId = viewModel.selectedSubtitleTrackId.value
                container.addView(
                    buildOptionRow(
                        label = getString(R.string.player_subtitle_off),
                        selected = selectedId < 0
                    ) {
                        viewModel.switchSubtitle(-1)
                    }
                )
                for (track in viewModel.displaySubtitleTracks()) {
                    val label = formatTrackLabel(track, fallbackPrefix = "字幕")
                    container.addView(
                        buildOptionRow(
                            label = label,
                            selected = track.id == selectedId
                        ) {
                            viewModel.switchSubtitle(track.id)
                        }
                    )
                }
            }
            ActivePanel.AV -> {
                binding.tvPanelTitle.setText(R.string.player_panel_av_title)
                binding.layoutPanelAspect.visibility = View.VISIBLE
                val tracks = viewModel.displayAudioTracks()
                val selectedId = viewModel.selectedAudioTrackId.value
                if (tracks.isEmpty()) {
                    container.addView(
                        buildOptionRow(
                            label = getString(R.string.player_no_audio_tracks),
                            selected = false,
                            onClick = null
                        )
                    )
                } else {
                    for (track in tracks) {
                        val label = formatTrackLabel(track, fallbackPrefix = "音轨")
                        container.addView(
                            buildOptionRow(
                                label = label,
                                selected = track.id == selectedId
                            ) {
                                viewModel.switchAudio(track.id)
                            }
                        )
                    }
                }
                val aspectMode = viewModel.aspectRatioMode.value
                binding.btnAspectFit.isSelected = aspectMode == AspectRatioMode.FIT
                binding.btnAspect169.isSelected = aspectMode == AspectRatioMode.RATIO_16_9
                binding.btnAspectFill.isSelected = aspectMode == AspectRatioMode.FILL
                updateAspectButtonColor(binding.btnAspectFit, aspectMode == AspectRatioMode.FIT)
                updateAspectButtonColor(binding.btnAspect169, aspectMode == AspectRatioMode.RATIO_16_9)
                updateAspectButtonColor(binding.btnAspectFill, aspectMode == AspectRatioMode.FILL)
            }
        }
    }

    private fun updateAspectButtonColor(view: TextView, selected: Boolean) {
        val colorRes = if (selected) R.color.accent_primary else R.color.media_text_primary
        view.setTextColor(ContextCompat.getColor(requireContext(), colorRes))
    }

    private fun formatTrackLabel(track: EngineTrack, fallbackPrefix: String): String {
        val raw = listOfNotNull(
            track.title?.takeIf { it.isNotBlank() },
            track.lang?.takeIf { it.isNotBlank() }
        ).distinct().joinToString(" · ")
        return raw.ifBlank { "$fallbackPrefix #${track.id}" }
    }

    private fun buildOptionRow(
        label: String,
        selected: Boolean,
        onClick: (() -> Unit)?
    ): View {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_player_option_item)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
            isSelected = selected
            isClickable = onClick != null
            isFocusable = onClick != null
            if (onClick != null) {
                setOnClickListener { onClick() }
            }
        }
        val titleView = TextView(ctx).apply {
            text = label
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(
                ContextCompat.getColor(
                    ctx,
                    when {
                        onClick == null -> R.color.media_text_secondary
                        selected -> R.color.accent_primary
                        else -> R.color.media_text_primary
                    }
                )
            )
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(titleView)
        if (selected) {
            val checkIcon = ImageView(ctx).apply {
                setImageResource(R.drawable.ic_player_check)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    marginStart = dp(8)
                }
            }
            row.addView(checkIcon)
        }
        return row
    }

    private fun applyVideoAspectRatio() {
        if (view == null) return
        val engine = viewModel.activeEngine.value
        if (engine is MpvEngine) {
            binding.videoFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
            return
        }
        val mode = viewModel.aspectRatioMode.value
        val nativeRatio = viewModel.engineState.value.videoAspectRatio.takeIf { it > 0f } ?: (16f / 9f)
        when (mode) {
            AspectRatioMode.FIT -> {
                binding.videoFrame.setAspectRatio(nativeRatio)
                binding.videoFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
            AspectRatioMode.RATIO_16_9 -> {
                binding.videoFrame.setAspectRatio(16f / 9f)
                binding.videoFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
            AspectRatioMode.FILL -> {
                binding.videoFrame.setAspectRatio(nativeRatio)
                binding.videoFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun seekRelativeTouch(deltaSec: Double) {
        val engine = viewModel.engineState.value
        val targetSec = (engine.positionSec + deltaSec).coerceAtLeast(0.0)
        viewModel.commitSeek(targetSec)
        scheduleHideTouchHud()
    }

    override fun onKey(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false

        if (activePanel != ActivePanel.NONE) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                closePanel()
                scheduleHideTouchHud()
                return true
            }
            return false
        }

        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                viewModel.togglePause()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                handleSeekKey(direction = -1, repeatCount = event.repeatCount)
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                handleSeekKey(direction = 1, repeatCount = event.repeatCount)
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                showEpisodesDialog()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                showControlMenuDialog()
                true
            }
            else -> false
        }
    }

    private fun handleSeekKey(direction: Int, repeatCount: Int) {
        val state = viewModel.engineState.value
        val durationMs = (state.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        if (!isSeeking) {
            isSeeking = true
            pendingSeekMs = (state.positionSec * 1000.0).toLong().coerceAtLeast(0L)
        }

        val stepMs = PlayerViewModel.computeKeySeekStepMs(
            baseStepSec = viewModel.seekStepSeconds.value,
            repeatCount = repeatCount
        )
        val next = pendingSeekMs + direction * stepMs
        pendingSeekMs = if (durationMs > 0L) next.coerceIn(0L, durationMs) else next.coerceAtLeast(0L)

        binding.seekBar.visibility = View.VISIBLE
        binding.tvSeekTime.visibility = View.VISIBLE
        val maxSec = (durationMs / 1000L).toInt().coerceAtLeast(1)
        val curSec = (pendingSeekMs / 1000L).toInt().coerceIn(0, maxSec)
        binding.seekBar.max = maxSec
        binding.seekBar.progress = curSec
        binding.tvSeekTime.text = "${formatTime(pendingSeekMs)} / ${formatTime(durationMs)}"

        viewModel.onSeekPreview(pendingSeekMs)

        seekHandler.removeCallbacks(commitSeekRunnable)
        seekHandler.postDelayed(commitSeekRunnable, SEEK_COMMIT_DELAY_MS)
    }

    private fun showEpisodesDialog() {
        val eps = viewModel.episodes()
        if (eps.isEmpty()) return
        val titles = eps.map { ep ->
            val n = ep.indexNumber?.let { "第${it}集 " }.orEmpty()
            "$n${ep.name.orEmpty()}"
        }.toTypedArray()

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.player_episodes_title)
            .setItems(titles) { _, which ->
                viewModel.playEpisode(eps[which])
            }
            .show()
    }

    private fun renderSkipSegmentButton(segment: MediaSegmentDto?) {
        if (segment == null) {
            binding.btnSkipSegment.visibility = View.GONE
            binding.btnSkipSegment.setOnClickListener(null)
            return
        }
        val labelRes = when (segment.type?.lowercase()) {
            "outro" -> R.string.player_skip_outro
            "recap" -> R.string.player_skip_recap
            "preview" -> R.string.player_skip_preview
            "commercial" -> R.string.player_skip_commercial
            else -> R.string.player_skip_intro
        }
        binding.btnSkipSegment.setText(labelRes)
        binding.btnSkipSegment.visibility = View.VISIBLE
        binding.btnSkipSegment.setOnClickListener {
            viewModel.skipSegment(segment)
        }
    }

    private fun showChaptersDialog() {
        val chapters = viewModel.chapters()
        if (chapters.isEmpty()) return
        val curTicks = (viewModel.engineState.value.positionSec * 10_000_000.0).toLong().coerceAtLeast(0L)
        val activeIdx = PlayerViewModel.findActiveChapterIndex(chapters, curTicks)
        val titles = chapters.mapIndexed { idx, ch ->
            val ms = ((ch.startPositionTicks ?: 0L) / 10_000L).coerceAtLeast(0L)
            val prefix = if (idx == activeIdx) "▶ " else ""
            val name = ch.name?.takeIf { it.isNotBlank() } ?: "章节 ${idx + 1}"
            "$prefix${formatTime(ms)}  $name"
        }.toTypedArray()

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.player_menu_chapters)
            .setItems(titles) { _, which ->
                val targetSec = ((chapters[which].startPositionTicks ?: 0L) / 10_000_000.0).coerceAtLeast(0.0)
                viewModel.commitSeek(targetSec)
            }
            .show()
    }

    private fun showControlMenuDialog() {
        val labels = mutableListOf(
            getString(R.string.player_menu_quality),
            getString(R.string.player_menu_av),
            getString(R.string.player_menu_subtitle),
            getString(R.string.player_menu_speed)
        )
        val hasChapters = viewModel.chapters().isNotEmpty()
        if (hasChapters) {
            labels += getString(R.string.player_menu_chapters)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.player_menu_title)
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    0 -> openPanel(ActivePanel.QUALITY)
                    1 -> openPanel(ActivePanel.AV)
                    2 -> openPanel(ActivePanel.SUBTITLE)
                    3 -> openPanel(ActivePanel.SPEED)
                    4 -> showChaptersDialog()
                }
            }
            .show()
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    override fun onStop() {
        if (!requireActivity().isChangingConfigurations) {
            // 按投影仪 Home 键退到后台时自动暂停并同步进度，避免后台无画面持续外放电影声音
            viewModel.pauseOnBackground()
        }
        super.onStop()
    }

    override fun onDestroyView() {
        seekHandler.removeCallbacksAndMessages(null)
        isSeeking = false
        binding.surface.holder.removeCallback(surfaceCallback)
        (viewModel.activeEngine.value as? ExoEngine)?.attachSubtitleView(null)
        viewModel.stopPlayback()
        super.onDestroyView()
    }

    companion object {
        private const val ARG_ITEM_ID = "arg_item_id"
        private const val ARG_RESUME_TICKS = "arg_resume_ticks"
        private const val SEEK_COMMIT_DELAY_MS = 800L
        private const val TOUCH_HUD_AUTO_HIDE_MS = 4000L

        fun newInstance(itemId: String, resumeTicks: Long? = null): PlayerFragment {
            return PlayerFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_ITEM_ID, itemId)
                    if (resumeTicks != null) {
                        putLong(ARG_RESUME_TICKS, resumeTicks)
                    }
                }
            }
        }
    }
}
