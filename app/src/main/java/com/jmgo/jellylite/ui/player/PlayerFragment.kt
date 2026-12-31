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
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSegmentDto
import com.jmgo.jellylite.core.settings.SubtitleBackgroundStyle
import com.jmgo.jellylite.core.settings.SubtitleSizeOption
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig
import com.jmgo.jellylite.core.settings.VideoBitrateOption
import com.jmgo.jellylite.databinding.FragmentPlayerBinding
import com.jmgo.jellylite.player.engine.AspectRatioMode
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine
import com.jmgo.jellylite.player.subtitle.SubtitleLoadState
import com.jmgo.jellylite.player.video.PlaybackItemHandoff
import com.jmgo.jellylite.tvremote.PlayerRemoteKeyPolicy
import com.jmgo.jellylite.tvremote.RemoteKeyHandler
import com.jmgo.jellylite.tvremote.RemoteKeyMapper
import com.jmgo.jellylite.tvremote.RemoteKeyThrottle
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.MediaTitleFormatter
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.UiAnimations
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 全屏视频播放页（支持 SurfaceView、Exo SubtitleView、Trickplay 进度预览与遥控器快操作，DESIGN §1.2, §4.3, §5）。
 */
@OptIn(markerClass = [UnstableApi::class])
class PlayerFragment : BaseBindingFragment<FragmentPlayerBinding>(), RemoteKeyHandler {

    private val viewModel: PlayerViewModel by viewModels {
        ViewModelFactories.player(appContainer())
    }

    private enum class ActivePanel {
        NONE,
        QUALITY,
        SPEED,
        SUBTITLE,
        AV,
        EPISODES,
        CHAPTERS,
        MENU
    }

    private lateinit var mediaCardAdapter: PlayerMediaCardAdapter
    private lateinit var mediaSheetController: PlayerMediaSheetController

    private val seekHandler = Handler(Looper.getMainLooper())
    private var isSeeking = false
    private var pendingSeekMs = 0L
    private var touchHudVisible = false
    private var activePanel = ActivePanel.NONE
    private var isScreenLocked = false
    private var consumedBackDown = false
    private var preBoostSpeed: Double? = null
    private var lastRenderedPaused: Boolean? = null
    private val panelKeyThrottle = RemoteKeyThrottle.eased()
    private var nextCountdownJob: Job? = null
    private var pendingNextEpisode: BaseItemDto? = null
    private var lastRenderedMediaSheetItemId: String? = null
    private var lastRenderedMediaSheetCount: Int = 0
    private var panelReturnFocusViewId: Int = View.NO_ID

    private val hideTouchHudRunnable = Runnable {
        hideTouchHud()
    }

    private val hideLockBtnRunnable = Runnable {
        if (view != null && isScreenLocked) {
            UiAnimations.fadeOut(binding.btnPlayerLock)
        }
    }

    private val hideGesturePillRunnable = Runnable {
        if (view != null) {
            UiAnimations.fadeOut(binding.tvGesturePill)
        }
    }

    /** 方向键寻址仅预览不自动跳转；超时无操作则静默取消预览，保持原播放进度。 */
    private val cancelKeySeekPreviewRunnable = Runnable {
        cancelKeySeekPreview()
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

        // 统一拦截系统返回（含手势返回）：必须先回到纯净全屏，再次返回才退出播放页
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!handleBackPressToFullscreen()) {
                        isEnabled = false
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )

        binding.surface.holder.addCallback(surfaceCallback)
        val gestureController = PlayerTouchGestureController(
            context = requireContext(),
            activityProvider = { activity },
            isLocked = { isScreenLocked },
            isPanelOpen = { activePanel != ActivePanel.NONE },
            onSingleTap = {
                if (isScreenLocked) {
                    UiAnimations.fadeIn(binding.btnPlayerLock)
                    seekHandler.removeCallbacks(hideLockBtnRunnable)
                    seekHandler.postDelayed(hideLockBtnRunnable, 3000L)
                } else if (activePanel != ActivePanel.NONE) {
                    closePanel()
                    scheduleHideTouchHud()
                } else {
                    toggleTouchHud()
                }
            },
            onDoubleTapCenter = {
                viewModel.togglePause()
                val pausedAfter = !viewModel.engineState.value.paused
                showTransientGesturePill(if (pausedAfter) "已暂停" else "继续播放")
            },
            onDoubleTapSeek = { dir ->
                val stepSec = viewModel.seekStepSeconds.value
                seekRelativeTouch((dir * stepSec).toDouble())
                val sign = if (dir > 0) "+" else "-"
                showTransientGesturePill("${sign}${stepSec} 秒")
            },
            onLongPressSpeedStart = {
                preBoostSpeed = viewModel.selectedSpeed.value
                viewModel.setSpeed(2.0)
                showStickyGesturePill(getString(R.string.player_boost_2x))
            },
            onLongPressSpeedEnd = {
                val restore = preBoostSpeed ?: 1.0
                preBoostSpeed = null
                viewModel.setSpeed(restore)
                hideGesturePill()
            },
            currentPositionMs = {
                (viewModel.engineState.value.positionSec * 1000.0).toLong().coerceAtLeast(0L)
            },
            totalDurationMs = { effectiveDurationMs() },
            onSwipeSeekUpdate = { targetMs, deltaMs ->
                if (!isSeeking) {
                    isSeeking = true
                    viewModel.setFastSeekMode(true)
                }
                pendingSeekMs = targetMs
                val durMs = effectiveDurationMs()
                val sign = if (deltaMs >= 0L) "+" else "-"
                val deltaSec = kotlin.math.abs(deltaMs) / 1000L
                showStickyGesturePill("${sign}${deltaSec}s · ${formatTime(targetMs)} / ${formatTime(durMs)}")
                binding.seekBar.visibility = View.VISIBLE
                binding.tvSeekTime.visibility = View.VISIBLE
                val maxSec = (durMs / 1000L).toInt().coerceAtLeast(1)
                binding.seekBar.max = maxSec
                binding.seekBar.progress = (targetMs / 1000L).toInt().coerceIn(0, maxSec)
                binding.tvSeekTime.text = "${formatTime(targetMs)} / ${formatTime(durMs)}"
                viewModel.onSeekPreview(targetMs)
            },
            onSwipeSeekCommit = { targetMs ->
                isSeeking = false
                viewModel.commitSeek(targetMs / 1000.0, keyframeOnly = true)
                viewModel.setFastSeekMode(false)
                viewModel.clearPreview()
                hideGesturePill()
                if (!touchHudVisible) {
                    binding.seekBar.visibility = View.GONE
                    binding.tvSeekTime.visibility = View.GONE
                    binding.trickplayPreview.hide()
                    binding.layoutTouchBottom.setBackgroundColor(0)
                } else {
                    scheduleHideTouchHud()
                }
            },
            onShowStatusPill = { text -> showStickyGesturePill(text) },
            onHideStatusPill = { hideGesturePill() }
        )
        binding.surface.setOnTouchListener(gestureController)

        binding.btnPlayerLock.setOnClickListener {
            toggleScreenLock()
        }
        binding.btnNextCancel.setOnClickListener {
            UiAnimations.playPillBounce(it)
            cancelNextEpisodeCountdown()
        }
        binding.btnNextPlayNow.setOnClickListener {
            UiAnimations.playPillBounce(it)
            val target = pendingNextEpisode
            cancelNextEpisodeCountdown()
            if (target != null) {
                viewModel.playEpisode(target)
            }
        }

        mediaCardAdapter = PlayerMediaCardAdapter(
            onRequestTrickplayFrame = { posMs, onLoaded ->
                viewLifecycleOwner.lifecycleScope.launch {
                    onLoaded(viewModel.loadTrickplayFrameBitmap(posMs))
                }
            },
            onItemClick = { position, _ ->
                when (activePanel) {
                    ActivePanel.EPISODES -> {
                        val ep = viewModel.episodes().getOrNull(position) ?: return@PlayerMediaCardAdapter
                        cancelNextEpisodeCountdown()
                        viewModel.playEpisode(ep)
                        hideTouchHud()
                    }
                    ActivePanel.CHAPTERS -> {
                        val ch = viewModel.chapters().getOrNull(position) ?: return@PlayerMediaCardAdapter
                        val targetSec = ((ch.startPositionTicks ?: 0L) / 10_000_000.0).coerceAtLeast(0.0)
                        viewModel.commitSeek(targetSec)
                        hideTouchHud()
                    }
                    else -> Unit
                }
            }
        )
        binding.layoutPlayerMediaSheet.outlineProvider = ViewOutlineProvider.BACKGROUND
        binding.layoutPlayerMediaSheet.clipToOutline = true
        binding.layoutPlayerPanel.outlineProvider = ViewOutlineProvider.BACKGROUND
        binding.layoutPlayerPanel.clipToOutline = true
        binding.rvMediaSheet.adapter = mediaCardAdapter
        mediaSheetController = PlayerMediaSheetController(
            context = requireContext(),
            recyclerView = binding.rvMediaSheet,
            adapter = mediaCardAdapter
        )
        binding.btnMediaSheetClose.setOnClickListener {
            UiAnimations.playSpinTick(it, degrees = 30f)
            closePanel(restoreFocus = true)
            scheduleHideTouchHud()
        }

        binding.btnPlayerBack.visibility =
            if (DeviceFormFactor.isTv(requireContext())) View.GONE else View.VISIBLE
        binding.btnPlayerBack.setOnClickListener {
            UiAnimations.playDirectionalNudge(it, direction = -1)
            Navigator.pop(parentFragmentManager)
        }
        binding.btnPlayerChapters.setOnClickListener {
            UiAnimations.playPillBounce(it)
            if (viewModel.chapters().isNotEmpty()) {
                togglePanel(ActivePanel.CHAPTERS, returnFocusViewId = it.id)
            }
        }
        binding.btnPlayerEpisodes.setOnClickListener {
            UiAnimations.playPillBounce(it)
            if (viewModel.episodes().isNotEmpty()) {
                togglePanel(ActivePanel.EPISODES, returnFocusViewId = it.id)
            }
        }
        binding.btnPlayerMenu.setOnClickListener {
            UiAnimations.playPillBounce(it)
            togglePanel(ActivePanel.MENU, returnFocusViewId = it.id)
        }
        binding.btnPlayerSpeed.setOnClickListener {
            UiAnimations.playPillBounce(it)
            togglePanel(ActivePanel.SPEED, returnFocusViewId = it.id)
        }
        binding.btnPlayerSubtitle.setOnClickListener {
            UiAnimations.playPillBounce(it)
            togglePanel(ActivePanel.SUBTITLE, returnFocusViewId = it.id)
        }
        binding.btnPanelClose.setOnClickListener {
            UiAnimations.playSpinTick(it, degrees = 30f)
            closePanel(restoreFocus = true)
            scheduleHideTouchHud()
        }
        binding.btnAspectFit.setOnClickListener {
            UiAnimations.playPillBounce(it)
            closePanel(restoreFocus = true)
            viewModel.setAspectRatioMode(AspectRatioMode.FIT)
            scheduleHideTouchHud()
        }
        binding.btnAspect169.setOnClickListener {
            UiAnimations.playPillBounce(it)
            closePanel(restoreFocus = true)
            viewModel.setAspectRatioMode(AspectRatioMode.RATIO_16_9)
            scheduleHideTouchHud()
        }
        binding.btnAspectFill.setOnClickListener {
            UiAnimations.playPillBounce(it)
            closePanel(restoreFocus = true)
            viewModel.setAspectRatioMode(AspectRatioMode.FILL)
            scheduleHideTouchHud()
        }
        binding.btnPlayerPlayPause.setOnClickListener {
            UiAnimations.playTogglePulse(it)
            viewModel.togglePause()
            scheduleHideTouchHud()
        }
        binding.btnPlayerNext.setOnClickListener {
            UiAnimations.playDirectionalNudge(it, direction = 1)
            closePanel()
            viewModel.playNextEpisode()
            scheduleHideTouchHud()
        }

        listOf(
            binding.btnPlayerBack,
            binding.btnPlayerLock,
            binding.btnPlayerPlayPause,
            binding.btnPlayerNext,
            binding.btnPanelClose,
            binding.btnMediaSheetClose
        ).forEach { btn ->
            UiAnimations.attachInteractiveMotion(btn, style = UiAnimations.MotionStyle.ICON_BUTTON)
        }
        listOf(
            binding.btnSkipSegment,
            binding.btnNextPlayNow,
            binding.btnNextCancel
        ).forEach { btn ->
            UiAnimations.attachInteractiveMotion(btn, style = UiAnimations.MotionStyle.BUTTON)
        }
        listOf(
            binding.btnPlayerEpisodes,
            binding.btnPlayerChapters,
            binding.btnPlayerSubtitle,
            binding.btnPlayerSpeed,
            binding.btnPlayerMenu,
            binding.btnAspectFit,
            binding.btnAspect169,
            binding.btnAspectFill
        ).forEach { btn ->
            UiAnimations.attachInteractiveMotion(btn, style = UiAnimations.MotionStyle.PILL)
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
                viewModel.setFastSeekMode(true)
                seekHandler.removeCallbacks(hideTouchHudRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeeking = false
                viewModel.commitSeek(pendingSeekMs / 1000.0, keyframeOnly = true)
                viewModel.setFastSeekMode(false)
                viewModel.clearPreview()
                scheduleHideTouchHud()
            }
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.currentItem.collect { item ->
                        val (primaryTitle, secondarySubtitle) = MediaTitleFormatter.formatPlayerHudTitles(item)
                        binding.tvHudTitle.text = primaryTitle
                        if (secondarySubtitle.isNotBlank()) {
                            binding.tvHudSubtitle.text = secondarySubtitle
                            binding.tvHudSubtitle.visibility = View.VISIBLE
                        } else {
                            binding.tvHudSubtitle.visibility = View.GONE
                        }
                        if (touchHudVisible) {
                            updateBottomBarDynamicButtons()
                        }
                        if (activePanel == ActivePanel.EPISODES) {
                            val itemChanged = item?.id != lastRenderedMediaSheetItemId
                            renderMediaSheet(scrollToActive = itemChanged)
                        } else if (activePanel == ActivePanel.CHAPTERS) {
                            renderMediaSheet(scrollToActive = false)
                        }
                    }
                }
                launch {
                    viewModel.activeSkipSegment.collect { segment ->
                        renderSkipSegmentButton(segment)
                    }
                }
                launch {
                    viewModel.hasNextEpisode.collect {
                        if (touchHudVisible) {
                            updateBottomBarDynamicButtons()
                        }
                    }
                }
                launch {
                    viewModel.playbackModeBadge.collect { badge ->
                        if (badge.isNotBlank()) {
                            binding.tvHudModeBadge.text = badge
                            binding.tvHudModeBadge.visibility = View.VISIBLE
                        } else {
                            binding.tvHudModeBadge.visibility = View.GONE
                        }
                    }
                }
                launch {
                    viewModel.selectedBitrate.collect {
                        updatePillHighlights()
                        if (activePanel == ActivePanel.QUALITY || activePanel == ActivePanel.MENU) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.episodesFlow.collect { eps ->
                        if (touchHudVisible) {
                            updateBottomBarDynamicButtons()
                        }
                        if (activePanel == ActivePanel.EPISODES) {
                            val becameNonEmpty = lastRenderedMediaSheetCount == 0 && eps.isNotEmpty()
                            renderMediaSheet(scrollToActive = becameNonEmpty)
                        }
                    }
                }
                launch {
                    viewModel.selectedSpeed.collect { speed ->
                        binding.btnPlayerSpeed.text = formatHudSpeedButtonText(speed)
                        updatePillHighlights()
                        if (activePanel == ActivePanel.SPEED || activePanel == ActivePanel.MENU) {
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
                    viewModel.subtitleScale.collect {
                        if (activePanel == ActivePanel.SUBTITLE) renderActivePanel()
                    }
                }
                launch {
                    viewModel.subtitleDelaySec.collect {
                        if (activePanel == ActivePanel.SUBTITLE) renderActivePanel()
                    }
                }
                launch {
                    viewModel.subtitlePos.collect {
                        if (activePanel == ActivePanel.SUBTITLE) renderActivePanel()
                    }
                }
                launch {
                    viewModel.subtitleStyle.map { it.backgroundStyle }.distinctUntilChanged().collect {
                        if (activePanel == ActivePanel.SUBTITLE) renderActivePanel()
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
                    viewModel.asyncSubtitleTracks.collect {
                        if (activePanel == ActivePanel.SUBTITLE) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.subtitleLoadState.collect {
                        if (activePanel == ActivePanel.SUBTITLE) {
                            renderActivePanel()
                        }
                    }
                }
                launch {
                    viewModel.engineState.collect { engine ->
                        val wantKeepOn = !engine.paused
                        if (binding.surface.keepScreenOn != wantKeepOn) {
                            binding.surface.keepScreenOn = wantKeepOn
                        }
                        if (lastRenderedPaused != engine.paused) {
                            val wasInitialized = lastRenderedPaused != null
                            lastRenderedPaused = engine.paused
                            binding.btnPlayerPlayPause.setImageResource(
                                if (engine.paused) R.drawable.ic_play else R.drawable.ic_pause
                            )
                            if (wasInitialized && touchHudVisible) {
                                UiAnimations.playTogglePulse(binding.btnPlayerPlayPause)
                            }
                        }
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
                            is PlayerUiEvent.PromptNextEpisode -> {
                                showNextEpisodeCountdown(evt.nextEpisode)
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

    private fun showTouchHud(focusPauseButton: Boolean = false) {
        if (isScreenLocked) return
        touchHudVisible = true
        UiAnimations.slideFadeIn(binding.layoutTouchTop, fromTranslationYDp = -10f, durationMs = 190L, subtleScale = false)
        binding.layoutTouchBottom.setBackgroundResource(R.drawable.bg_player_bottom_gradient)
        UiAnimations.slideFadeIn(binding.layoutTouchBottomControls, fromTranslationYDp = 12f, durationMs = 200L, subtleScale = false)
        if (!DeviceFormFactor.isTv(requireContext())) {
            binding.btnPlayerBack.visibility = View.VISIBLE
            UiAnimations.fadeIn(binding.btnPlayerLock)
        } else {
            binding.btnPlayerBack.visibility = View.GONE
        }
        updateBottomBarDynamicButtons()
        binding.seekBar.visibility = View.VISIBLE
        binding.tvSeekTime.visibility = View.VISIBLE
        binding.btnPlayerSpeed.text = formatHudSpeedButtonText(viewModel.selectedSpeed.value)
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
            if (focusPauseButton || DeviceFormFactor.isTv(requireContext())) {
                focusPauseButton()
            }
        }
    }

    private fun focusPauseButton() {
        if (view == null) return
        binding.btnPlayerPlayPause.post {
            if (view != null && touchHudVisible && activePanel == ActivePanel.NONE) {
                binding.btnPlayerPlayPause.requestFocus()
            }
        }
    }

    private fun focusSeekBar() {
        if (view == null) return
        scheduleHideTouchHud()
        binding.seekBar.visibility = View.VISIBLE
        if (!binding.seekBar.requestFocus()) {
            binding.seekBar.requestFocusFromTouch()
        }
    }

    private fun hideTouchHud() {
        touchHudVisible = false
        seekHandler.removeCallbacks(hideTouchHudRunnable)
        closePanel()
        if (view == null) return
        binding.root.clearFocus()
        UiAnimations.slideFadeOut(binding.layoutTouchTop, toTranslationYDp = -8f, durationMs = 150L)
        UiAnimations.slideFadeOut(binding.layoutTouchBottomControls, toTranslationYDp = 10f, durationMs = 150L)
        if (!isScreenLocked) {
            UiAnimations.fadeOut(binding.btnPlayerLock)
        }
        if (!isSeeking) {
            binding.seekBar.visibility = View.GONE
            binding.tvSeekTime.visibility = View.GONE
            binding.trickplayPreview.hide()
            binding.layoutTouchBottom.setBackgroundColor(0)
        }
    }

    private fun toggleScreenLock() {
        isScreenLocked = !isScreenLocked
        binding.btnPlayerLock.setImageResource(
            if (isScreenLocked) R.drawable.ic_player_lock else R.drawable.ic_player_unlock
        )
        binding.btnPlayerLock.contentDescription = getString(
            if (isScreenLocked) R.string.player_unlock_screen else R.string.player_lock_screen
        )
        UiAnimations.playLockWiggle(binding.btnPlayerLock, locked = isScreenLocked)
        if (isScreenLocked) {
            hideTouchHud()
            UiAnimations.fadeIn(binding.btnPlayerLock)
            seekHandler.removeCallbacks(hideLockBtnRunnable)
            seekHandler.postDelayed(hideLockBtnRunnable, 2500L)
            showTransientGesturePill(getString(R.string.player_lock_screen))
        } else {
            seekHandler.removeCallbacks(hideLockBtnRunnable)
            showTouchHud()
            showTransientGesturePill(getString(R.string.player_unlock_screen))
        }
    }

    private fun showStickyGesturePill(text: String) {
        if (view == null) return
        seekHandler.removeCallbacks(hideGesturePillRunnable)
        binding.tvGesturePill.text = text
        UiAnimations.slideFadeIn(binding.tvGesturePill, fromTranslationYDp = -6f, durationMs = 130L)
    }

    private fun showTransientGesturePill(text: String) {
        showStickyGesturePill(text)
        seekHandler.postDelayed(hideGesturePillRunnable, 1100L)
    }

    private fun hideGesturePill() {
        if (view == null) return
        seekHandler.removeCallbacks(hideGesturePillRunnable)
        UiAnimations.fadeOut(binding.tvGesturePill, durationMs = 150L)
    }

    private fun showNextEpisodeCountdown(nextEp: BaseItemDto) {
        if (view == null) return
        cancelNextEpisodeCountdown()
        pendingNextEpisode = nextEp
        // 片尾倒计时阶段立即对下一集直放流启用投机预热（严禁对 HLS 转码预拉流）
        viewModel.preloadNextEpisode(nextEp)
        val idx = viewModel.episodes().indexOfFirst { it.id == nextEp.id }.coerceAtLeast(0)
        val badge = PlayerViewModel.formatEpisodeIndexBadge(nextEp.indexNumber, idx)
        val cleanEp = MediaTitleFormatter.cleanEpisodeTitle(nextEp.name, nextEp.indexNumber)
        val epTitle = if (cleanEp.isNotBlank()) "$badge · $cleanEp" else badge
        binding.tvNextTitle.text = epTitle
        val serverUrl = viewModel.serverUrl()
        val thumbTag = nextEp.imageTags?.get("Primary")
        if (serverUrl.isNotBlank() && !thumbTag.isNullOrBlank()) {
            val url = ImageUrlBuilder.primary(serverUrl, nextEp.id, thumbTag, fillWidth = 240, quality = 75)
            binding.ivNextThumb.load(url) { crossfade(false) }
        } else {
            binding.ivNextThumb.setImageDrawable(null)
        }
        UiAnimations.fadeIn(binding.layoutNextCountdown)
        if (DeviceFormFactor.isTv(requireContext())) {
            binding.btnNextPlayNow.requestFocus()
        }
        nextCountdownJob = viewLifecycleOwner.lifecycleScope.launch {
            for (sec in NEXT_EPISODE_COUNTDOWN_SEC downTo 1) {
                if (view == null) return@launch
                binding.tvNextCountdownHeader.text = getString(R.string.player_next_countdown_fmt, sec)
                delay(1000L)
            }
            val target = pendingNextEpisode
            cancelNextEpisodeCountdown()
            if (target != null) {
                viewModel.playEpisode(target)
            }
        }
    }

    private fun cancelNextEpisodeCountdown() {
        nextCountdownJob?.cancel()
        nextCountdownJob = null
        pendingNextEpisode = null
        if (view != null) {
            UiAnimations.fadeOut(binding.layoutNextCountdown)
        }
    }

    private fun scheduleHideTouchHud() {
        seekHandler.removeCallbacks(hideTouchHudRunnable)
        if (activePanel == ActivePanel.NONE) {
            seekHandler.postDelayed(hideTouchHudRunnable, TOUCH_HUD_AUTO_HIDE_MS)
        }
    }

    private fun togglePanel(panel: ActivePanel, returnFocusViewId: Int? = null) {
        if (activePanel == panel) {
            closePanel(restoreFocus = true)
            scheduleHideTouchHud()
        } else {
            openPanel(panel, returnFocusViewId = returnFocusViewId)
        }
    }

    private fun openPanel(panel: ActivePanel, returnFocusViewId: Int? = null) {
        if (panel == ActivePanel.EPISODES && viewModel.episodes().isEmpty()) return
        if (panel == ActivePanel.CHAPTERS && viewModel.chapters().isEmpty()) return
        val wasClosed = activePanel == ActivePanel.NONE
        if (wasClosed || returnFocusViewId != null) {
            panelReturnFocusViewId = returnFocusViewId ?: View.NO_ID
        }
        activePanel = panel
        if (!touchHudVisible) {
            showTouchHud()
        }
        seekHandler.removeCallbacks(hideTouchHudRunnable)
        if (panel == ActivePanel.EPISODES || panel == ActivePanel.CHAPTERS) {
            binding.layoutPlayerPanel.animate().cancel()
            binding.layoutPlayerPanel.alpha = 1f
            binding.layoutPlayerPanel.visibility = View.GONE
            UiAnimations.slideFadeIn(binding.layoutPlayerMediaSheet, fromTranslationYDp = 16f, durationMs = 210L)
            renderMediaSheet(scrollToActive = true)
        } else {
            binding.layoutPlayerMediaSheet.animate().cancel()
            binding.layoutPlayerMediaSheet.alpha = 1f
            binding.layoutPlayerMediaSheet.visibility = View.GONE
            UiAnimations.slideFadeIn(binding.layoutPlayerPanel, fromTranslationYDp = 14f, durationMs = 200L)
            renderActivePanel()
            focusActivePanelDefaultItem()
        }
        updatePillHighlights()
    }

    private fun resolvePanelReturnFocusTarget(panel: ActivePanel): View? {
        if (panelReturnFocusViewId != View.NO_ID) {
            val saved = view?.findViewById<View>(panelReturnFocusViewId)
            if (saved != null && saved.visibility == View.VISIBLE && saved.isFocusable) {
                return saved
            }
        }
        val fallback = when (panel) {
            ActivePanel.SPEED -> binding.btnPlayerSpeed
            ActivePanel.SUBTITLE -> binding.btnPlayerSubtitle
            ActivePanel.EPISODES -> binding.btnPlayerEpisodes
            ActivePanel.CHAPTERS -> binding.btnPlayerChapters
            ActivePanel.AV, ActivePanel.QUALITY, ActivePanel.MENU -> binding.btnPlayerMenu
            ActivePanel.NONE -> null
        }
        return fallback?.takeIf { it.visibility == View.VISIBLE && it.isFocusable }
    }

    private fun focusActivePanelDefaultItem() {
        if (view == null || activePanel == ActivePanel.NONE) return
        val container = binding.panelOptionsContainer
        container.post {
            if (view == null || activePanel == ActivePanel.NONE) return@post
            var fallback: View? = null
            for (i in 0 until container.childCount) {
                val child = container.getChildAt(i)
                if (child.isFocusable && child.visibility == View.VISIBLE) {
                    if (child.isSelected) {
                        child.requestFocus()
                        return@post
                    }
                    if (fallback == null) fallback = child
                }
            }
            fallback?.requestFocus()
        }
    }

    private fun closePanel(restoreFocus: Boolean = false) {
        val closingPanel = activePanel
        activePanel = ActivePanel.NONE
        if (view == null) {
            panelReturnFocusViewId = View.NO_ID
            return
        }
        val focusTarget = if (restoreFocus && touchHudVisible) {
            resolvePanelReturnFocusTarget(closingPanel)
        } else {
            null
        }
        panelReturnFocusViewId = View.NO_ID
        // 先移交焦点再同步隐藏面板，避免 Android 因焦点视图变 GONE 自动回退到最左侧播放按钮或残留选择框
        focusTarget?.requestFocus()
        binding.layoutPlayerPanel.animate().cancel()
        binding.layoutPlayerPanel.alpha = 1f
        binding.layoutPlayerPanel.visibility = View.GONE
        binding.layoutPlayerMediaSheet.animate().cancel()
        binding.layoutPlayerMediaSheet.alpha = 1f
        binding.layoutPlayerMediaSheet.visibility = View.GONE
        if (focusTarget != null) {
            focusTarget.post {
                if (view != null &&
                    touchHudVisible &&
                    activePanel == ActivePanel.NONE &&
                    focusTarget.visibility == View.VISIBLE
                ) {
                    focusTarget.requestFocus()
                }
            }
        }
        updatePillHighlights()
    }

    private fun updateBottomBarDynamicButtons() {
        if (view == null) return
        val hasNext = viewModel.hasNextEpisode.value
        if (!hasNext && binding.btnPlayerNext.hasFocus() && touchHudVisible && activePanel == ActivePanel.NONE) {
            focusPauseButton()
        }
        binding.btnPlayerNext.visibility = if (hasNext) View.VISIBLE else View.GONE
        val hasEpisodes = viewModel.episodes().isNotEmpty()
        val hasChapters = viewModel.chapters().isNotEmpty()
        binding.btnPlayerEpisodes.visibility = if (hasEpisodes) View.VISIBLE else View.GONE
        binding.btnPlayerChapters.visibility = if (!hasEpisodes && hasChapters) View.VISIBLE else View.GONE
    }

    private fun formatHudSpeedButtonText(speed: Double): String {
        return if (kotlin.math.abs(speed - 1.0) < 1e-6) {
            getString(R.string.player_hud_speed)
        } else {
            PlayerViewModel.formatSpeedLabel(speed)
        }
    }

    private fun updatePillHighlights() {
        if (view == null) return
        val speed = viewModel.selectedSpeed.value
        val bitrate = viewModel.selectedBitrate.value
        binding.btnPlayerEpisodes.isSelected = activePanel == ActivePanel.EPISODES
        binding.btnPlayerChapters.isSelected = activePanel == ActivePanel.CHAPTERS
        binding.btnPlayerSubtitle.isSelected = activePanel == ActivePanel.SUBTITLE
        binding.btnPlayerSpeed.isSelected =
            activePanel == ActivePanel.SPEED || kotlin.math.abs(speed - 1.0) > 1e-6
        binding.btnPlayerMenu.isSelected =
            activePanel == ActivePanel.MENU ||
                activePanel == ActivePanel.QUALITY ||
                activePanel == ActivePanel.AV ||
                !bitrate.isDirectPlay
    }

    private fun renderActivePanel() {
        if (view == null) return
        val focusedTag = if (binding.layoutPlayerPanel.hasFocus()) {
            binding.layoutPlayerPanel.findFocus()?.tag
        } else {
            null
        }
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
                            closePanel(restoreFocus = true)
                            viewModel.setBitrate(option)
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
                            closePanel(restoreFocus = true)
                            viewModel.setSpeed(sp)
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
                        closePanel(restoreFocus = true)
                        viewModel.switchSubtitle(-1)
                        scheduleHideTouchHud()
                    }
                )
                val loadState = viewModel.subtitleLoadState.value
                for (track in viewModel.displaySubtitleTracks()) {
                    val baseLabel = formatTrackLabel(track, fallbackPrefix = "字幕")
                    val label = when {
                        loadState is SubtitleLoadState.Loading && loadState.trackId == track.id ->
                            "$baseLabel · 加载中…"
                        loadState is SubtitleLoadState.Error && loadState.trackId == track.id ->
                            "$baseLabel · 加载失败"
                        else -> baseLabel
                    }
                    container.addView(
                        buildOptionRow(
                            label = label,
                            selected = track.id == selectedId
                        ) {
                            closePanel(restoreFocus = true)
                            viewModel.switchSubtitle(track.id)
                            scheduleHideTouchHud()
                        }
                    )
                }
                container.addView(buildSubtitleTuningSection())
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
                                closePanel(restoreFocus = true)
                                viewModel.switchAudio(track.id)
                                scheduleHideTouchHud()
                            }
                        )
                    }
                }
                val aspectMode = viewModel.aspectRatioMode.value
                binding.btnAspectFit.isSelected = aspectMode == AspectRatioMode.FIT
                binding.btnAspect169.isSelected = aspectMode == AspectRatioMode.RATIO_16_9
                binding.btnAspectFill.isSelected = aspectMode == AspectRatioMode.FILL
            }
            ActivePanel.EPISODES, ActivePanel.CHAPTERS -> Unit
            ActivePanel.MENU -> {
                binding.tvPanelTitle.setText(R.string.player_menu_title)
                binding.layoutPanelAspect.visibility = View.GONE
                val qualityLabel = getString(
                    R.string.player_menu_quality_fmt,
                    viewModel.selectedBitrate.value.shortLabel
                )
                container.addView(
                    buildOptionRow(label = qualityLabel, selected = false) {
                        openPanel(ActivePanel.QUALITY)
                    }
                )
                container.addView(
                    buildOptionRow(label = getString(R.string.player_menu_av), selected = false) {
                        openPanel(ActivePanel.AV)
                    }
                )
                container.addView(
                    buildOptionRow(label = getString(R.string.player_menu_subtitle), selected = false) {
                        openPanel(ActivePanel.SUBTITLE)
                    }
                )
                val speedLabel = getString(
                    R.string.player_menu_speed_fmt,
                    PlayerViewModel.formatSpeedLabel(viewModel.selectedSpeed.value)
                )
                container.addView(
                    buildOptionRow(label = speedLabel, selected = false) {
                        openPanel(ActivePanel.SPEED)
                    }
                )
                if (viewModel.episodes().isNotEmpty()) {
                    container.addView(
                        buildOptionRow(label = getString(R.string.player_episodes_title), selected = false) {
                            openPanel(ActivePanel.EPISODES)
                        }
                    )
                }
                if (viewModel.chapters().isNotEmpty()) {
                    container.addView(
                        buildOptionRow(label = getString(R.string.player_menu_chapters), selected = false) {
                            openPanel(ActivePanel.CHAPTERS)
                        }
                    )
                }
            }
        }
        if (focusedTag != null) {
            container.findViewWithTag<View>(focusedTag)?.requestFocus()
        }
    }

    private fun buildSubtitleTuningSection(): View {
        val ctx = requireContext()
        val wrapper = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(8), 0, 0)
        }

        fun addSectionTitle(text: String) {
            wrapper.addView(
                TextView(ctx).apply {
                    this.text = text
                    textSize = 11f
                    setTextColor(ContextCompat.getColor(ctx, R.color.media_text_secondary))
                    setPadding(dp(2), dp(6), 0, dp(4))
                }
            )
        }

        fun buildMiniChip(
            label: String,
            selected: Boolean,
            tag: String,
            onClick: () -> Unit
        ): TextView {
            return TextView(ctx).apply {
                this.tag = tag
                text = label
                textSize = 12f
                maxLines = 1
                gravity = Gravity.CENTER
                isSelected = selected
                isClickable = true
                isFocusable = true
                setBackgroundResource(R.drawable.bg_player_option_item)
                setPadding(dp(4), dp(6), dp(4), dp(6))
                setTextColor(ContextCompat.getColorStateList(ctx, R.color.selector_player_pill_text))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(4)
                }
                setOnClickListener { onClick() }
            }
        }

        if (viewModel.isBurnInSubtitleActive.value) {
            wrapper.addView(
                TextView(ctx).apply {
                    text = "当前为服务端烧录图形字幕，暂不支持调整字号/样式/位置"
                    textSize = 11.5f
                    setTextColor(ContextCompat.getColor(ctx, R.color.accent_primary))
                    setPadding(dp(2), dp(6), dp(2), dp(4))
                }
            )
            return wrapper
        }

        val curSize = viewModel.subtitleStyle.value.size
        addSectionTitle(getString(R.string.player_sub_size_label))
        val sizeRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        SubtitleSizeOption.entries.forEach { option ->
            sizeRow.addView(
                buildMiniChip(
                    label = option.shortLabel,
                    selected = curSize == option,
                    tag = "sub_scale:${option.name}"
                ) {
                    viewModel.setSubtitleSize(option)
                }
            )
        }
        wrapper.addView(sizeRow)

        val curBg = viewModel.subtitleStyle.value.backgroundStyle
        addSectionTitle(getString(R.string.player_sub_bg_label))
        val bgRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        val bgShortLabels = listOf(
            SubtitleBackgroundStyle.OUTLINE to "描边",
            SubtitleBackgroundStyle.SHADOW to "阴影",
            SubtitleBackgroundStyle.TRANSLUCENT_BOX to "底框"
        )
        bgShortLabels.forEach { (bgOption, shortText) ->
            bgRow.addView(
                buildMiniChip(
                    label = shortText,
                    selected = curBg == bgOption,
                    tag = "sub_bg:${bgOption.name}"
                ) {
                    viewModel.setSubtitleBackgroundStyle(bgOption)
                }
            )
        }
        wrapper.addView(bgRow)

        val curPos = viewModel.subtitlePos.value
        addSectionTitle("${getString(R.string.player_sub_pos_label)}（$curPos%）")
        val posRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        posRow.addView(
            buildMiniChip("上移", false, tag = "sub_pos:-5") {
                viewModel.adjustSubtitlePos(-SubtitleStyleConfig.POSITION_STEP)
            }
        )
        posRow.addView(
            buildMiniChip(
                "复位",
                curPos == SubtitleStyleConfig.DEFAULT_POSITION,
                tag = "sub_pos:reset"
            ) { viewModel.resetSubtitlePos() }
        )
        posRow.addView(
            buildMiniChip("下移", false, tag = "sub_pos:+5") {
                viewModel.adjustSubtitlePos(SubtitleStyleConfig.POSITION_STEP)
            }
        )
        wrapper.addView(posRow)

        if (viewModel.supportsSubtitleDelay()) {
            val curDelay = viewModel.subtitleDelaySec.value
            val delayStr = String.format(Locale.US, "%+.1fs", curDelay).replace("+0.0s", "0.0s")
            addSectionTitle("${getString(R.string.player_sub_delay_label)}（$delayStr）")
            val delayRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
                clipToPadding = false
            }
            delayRow.addView(
                buildMiniChip("-0.5s", false, tag = "sub_delay:-0.5") { viewModel.adjustSubtitleDelay(-0.5) }
            )
            delayRow.addView(
                buildMiniChip("复位", kotlin.math.abs(curDelay) < 1e-3, tag = "sub_delay:reset") {
                    viewModel.resetSubtitleDelay()
                }
            )
            delayRow.addView(
                buildMiniChip("+0.5s", false, tag = "sub_delay:+0.5") { viewModel.adjustSubtitleDelay(0.5) }
            )
            wrapper.addView(delayRow)
        }

        return wrapper
    }

    private fun renderMediaSheet(scrollToActive: Boolean) {
        if (view == null) return
        val serverUrl = viewModel.serverUrl()
        val curItem = viewModel.currentItem.value
        when (activePanel) {
            ActivePanel.EPISODES -> {
                val eps = viewModel.episodes()
                if (eps.isEmpty()) {
                    closePanel()
                    return
                }
                binding.tvMediaSheetTitle.setText(R.string.player_episodes_title)
                binding.tvMediaSheetCount.text = mediaSheetController.episodesCountLabel(eps.size)
                val (cards, activeIdx) = mediaSheetController.buildEpisodeCards(
                    episodes = eps,
                    currentItemId = curItem?.id,
                    serverUrl = serverUrl
                )
                lastRenderedMediaSheetItemId = curItem?.id
                lastRenderedMediaSheetCount = eps.size
                mediaCardAdapter.submitList(cards)
                if (scrollToActive) {
                    mediaSheetController.scrollAndFocus(activeIdx) {
                        view != null && activePanel == ActivePanel.EPISODES
                    }
                }
            }
            ActivePanel.CHAPTERS -> {
                val chapters = viewModel.chapters()
                if (chapters.isEmpty()) {
                    closePanel()
                    return
                }
                binding.tvMediaSheetTitle.setText(R.string.player_menu_chapters)
                binding.tvMediaSheetCount.text = mediaSheetController.chaptersCountLabel(chapters.size)
                val curTicks = (viewModel.engineState.value.positionSec * 10_000_000.0).toLong().coerceAtLeast(0L)
                val (cards, activeIdx) = mediaSheetController.buildChapterCards(
                    chapters = chapters,
                    itemId = curItem?.id.orEmpty(),
                    serverUrl = serverUrl,
                    currentPositionTicks = curTicks,
                    totalDurationMs = effectiveDurationMs()
                )
                mediaCardAdapter.submitList(cards)
                if (scrollToActive) {
                    mediaSheetController.scrollAndFocus(activeIdx) {
                        view != null && activePanel == ActivePanel.CHAPTERS
                    }
                }
            }
            else -> Unit
        }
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
                UiAnimations.attachInteractiveMotion(this, style = UiAnimations.MotionStyle.ROW)
                setOnClickListener {
                    UiAnimations.playPillBounce(this)
                    onClick()
                }
            }
        }
        val titleView = TextView(ctx).apply {
            text = label
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            if (onClick != null) {
                isDuplicateParentStateEnabled = true
                setTextColor(ContextCompat.getColorStateList(ctx, R.color.selector_player_pill_text))
            } else {
                setTextColor(ContextCompat.getColor(ctx, R.color.media_text_secondary))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(titleView)
        if (selected) {
            val checkIcon = ImageView(ctx).apply {
                isDuplicateParentStateEnabled = true
                setImageResource(R.drawable.ic_player_check)
                ImageViewCompat.setImageTintList(
                    this,
                    ContextCompat.getColorStateList(ctx, R.color.selector_player_check_tint)
                )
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

    private fun currentRemoteUiState(): PlayerRemoteKeyPolicy.UiState {
        val focused = view?.findFocus()
        val seekBarFocused = focused === binding.seekBar ||
            (!DeviceFormFactor.isTv(requireContext()) && focused == null)
        return PlayerRemoteKeyPolicy.UiState(
            hasNextCountdown = pendingNextEpisode != null,
            hasActivePanel = activePanel != ActivePanel.NONE,
            isKeySeeking = isSeeking,
            isHudVisible = touchHudVisible,
            isSeekBarFocused = seekBarFocused,
            hasEpisodes = viewModel.episodes().isNotEmpty(),
            hasChapters = viewModel.chapters().isNotEmpty()
        )
    }

    private fun mapKeyCode(keyCode: Int): PlayerRemoteKeyPolicy.Key {
        return PlayerRemoteKeyPolicy.fromRemoteKey(RemoteKeyMapper.mapKeyCode(keyCode))
    }

    /**
     * 若当前存在任意浮层/预览/底部控制栏，则先回到纯净全屏并返回 true；
     * 若已在纯净全屏则返回 false，允许退出播放页。
     */
    private fun handleBackPressToFullscreen(): Boolean {
        return when (PlayerRemoteKeyPolicy.resolve(currentRemoteUiState(), PlayerRemoteKeyPolicy.Key.BACK)) {
            PlayerRemoteKeyPolicy.Action.DISMISS_NEXT_COUNTDOWN -> {
                cancelNextEpisodeCountdown()
                true
            }
            PlayerRemoteKeyPolicy.Action.RETURN_TO_FULLSCREEN -> {
                hideTouchHud()
                true
            }
            PlayerRemoteKeyPolicy.Action.CANCEL_KEY_SEEK -> {
                cancelKeySeekPreview()
                true
            }
            PlayerRemoteKeyPolicy.Action.FOCUS_SEEK_BAR -> {
                focusSeekBar()
                true
            }
            PlayerRemoteKeyPolicy.Action.HIDE_HUD -> {
                hideTouchHud()
                true
            }
            PlayerRemoteKeyPolicy.Action.EXIT_PLAYER -> false
            else -> false
        }
    }

    private fun togglePauseWithPill() {
        viewModel.togglePause()
        val pausedAfter = !viewModel.engineState.value.paused
        showTransientGesturePill(if (pausedAfter) "已暂停" else "继续播放")
    }

    override fun onKey(event: KeyEvent): Boolean {
        // Android 在 KEYCODE_BACK 的 ACTION_UP 触发系统返回；若 ACTION_DOWN 已被消费用于回到全屏，必须配对消费 ACTION_UP
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
            if (consumedBackDown) {
                consumedBackDown = false
                return true
            }
            return false
        }
        val isDpadDir = event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        if (event.action == KeyEvent.ACTION_UP && isDpadDir) {
            panelKeyThrottle.reset()
            return false
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false

        // 防止长按返回键触发 repeat 导致第一次回到全屏后立即二次退出
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.repeatCount > 0 && consumedBackDown) {
            return true
        }

        val key = mapKeyCode(event.keyCode)
        val action = PlayerRemoteKeyPolicy.resolve(currentRemoteUiState(), key)

        if (isDpadDir && event.repeatCount > 0 && action == PlayerRemoteKeyPolicy.Action.PASS_TO_SYSTEM) {
            if (!panelKeyThrottle.shouldAccept(event.keyCode)) {
                return true
            }
        }

        if (touchHudVisible && activePanel == ActivePanel.NONE &&
            action == PlayerRemoteKeyPolicy.Action.PASS_TO_SYSTEM
        ) {
            scheduleHideTouchHud()
            if (key == PlayerRemoteKeyPolicy.Key.OK && view?.findFocus() == null) {
                focusPauseButton()
                return true
            }
        }

        return when (action) {
            PlayerRemoteKeyPolicy.Action.PASS_TO_SYSTEM -> false
            PlayerRemoteKeyPolicy.Action.CONSUME_NOOP -> true
            PlayerRemoteKeyPolicy.Action.EXIT_PLAYER -> {
                consumedBackDown = false
                false
            }
            PlayerRemoteKeyPolicy.Action.DISMISS_NEXT_COUNTDOWN -> {
                consumedBackDown = true
                cancelNextEpisodeCountdown()
                true
            }
            PlayerRemoteKeyPolicy.Action.RETURN_TO_FULLSCREEN -> {
                consumedBackDown = true
                hideTouchHud()
                true
            }
            PlayerRemoteKeyPolicy.Action.CANCEL_KEY_SEEK -> {
                if (key == PlayerRemoteKeyPolicy.Key.BACK) consumedBackDown = true
                cancelKeySeekPreview()
                true
            }
            PlayerRemoteKeyPolicy.Action.FOCUS_SEEK_BAR -> {
                consumedBackDown = true
                focusSeekBar()
                true
            }
            PlayerRemoteKeyPolicy.Action.HIDE_HUD -> {
                consumedBackDown = true
                hideTouchHud()
                true
            }
            PlayerRemoteKeyPolicy.Action.SHOW_HUD_FOCUS_PAUSE -> {
                showTouchHud(focusPauseButton = true)
                true
            }
            PlayerRemoteKeyPolicy.Action.FOCUS_PAUSE_BUTTON -> {
                scheduleHideTouchHud()
                focusPauseButton()
                true
            }
            PlayerRemoteKeyPolicy.Action.CANCEL_SEEK_AND_SHOW_HUD_FOCUS_PAUSE -> {
                cancelKeySeekPreview()
                showTouchHud(focusPauseButton = true)
                true
            }
            PlayerRemoteKeyPolicy.Action.OPEN_EPISODES -> {
                openPanel(ActivePanel.EPISODES)
                true
            }
            PlayerRemoteKeyPolicy.Action.OPEN_CHAPTERS -> {
                openPanel(ActivePanel.CHAPTERS)
                true
            }
            PlayerRemoteKeyPolicy.Action.CANCEL_SEEK_AND_OPEN_EPISODES -> {
                cancelKeySeekPreview()
                openPanel(ActivePanel.EPISODES)
                true
            }
            PlayerRemoteKeyPolicy.Action.CANCEL_SEEK_AND_OPEN_CHAPTERS -> {
                cancelKeySeekPreview()
                openPanel(ActivePanel.CHAPTERS)
                true
            }
            PlayerRemoteKeyPolicy.Action.OPEN_MENU -> {
                openPanel(ActivePanel.MENU)
                true
            }
            PlayerRemoteKeyPolicy.Action.CANCEL_SEEK_AND_OPEN_MENU -> {
                cancelKeySeekPreview()
                openPanel(ActivePanel.MENU)
                true
            }
            PlayerRemoteKeyPolicy.Action.PREVIEW_SEEK_LEFT -> {
                handleSeekKey(direction = -1, repeatCount = event.repeatCount)
                true
            }
            PlayerRemoteKeyPolicy.Action.PREVIEW_SEEK_RIGHT -> {
                handleSeekKey(direction = 1, repeatCount = event.repeatCount)
                true
            }
            PlayerRemoteKeyPolicy.Action.COMMIT_KEY_SEEK -> {
                commitKeySeekPreview()
                true
            }
            PlayerRemoteKeyPolicy.Action.TOGGLE_PAUSE -> {
                togglePauseWithPill()
                true
            }
        }
    }

    private fun handleSeekKey(direction: Int, repeatCount: Int) {
        val state = viewModel.engineState.value
        val durationMs = effectiveDurationMs()
        if (!isSeeking) {
            isSeeking = true
            viewModel.setFastSeekMode(true)
            pendingSeekMs = (state.positionSec * 1000.0).toLong().coerceAtLeast(0L)
        }

        val stepMs = PlayerViewModel.computeKeySeekStepMs(
            baseStepSec = viewModel.seekStepSeconds.value,
            repeatCount = repeatCount
        )
        val next = pendingSeekMs + direction * stepMs
        pendingSeekMs = if (durationMs > 0L) next.coerceIn(0L, durationMs) else next.coerceAtLeast(0L)

        binding.layoutTouchBottom.setBackgroundResource(R.drawable.bg_player_bottom_gradient)
        binding.seekBar.visibility = View.VISIBLE
        val maxSec = (durationMs / 1000L).toInt().coerceAtLeast(1)
        val curSec = (pendingSeekMs / 1000L).toInt().coerceIn(0, maxSec)
        binding.seekBar.max = maxSec
        binding.seekBar.progress = curSec
        binding.tvSeekTime.text = "${formatTime(pendingSeekMs)} / ${formatTime(durationMs)}"
        showStickyGesturePill(
            getString(
                R.string.player_seek_confirm_fmt,
                formatTime(pendingSeekMs),
                formatTime(durationMs)
            )
        )

        viewModel.onSeekPreview(pendingSeekMs)

        // 仅预览不直接跳转；超时无操作静默取消预览，只有按确认键才执行跳转
        seekHandler.removeCallbacks(hideTouchHudRunnable)
        seekHandler.removeCallbacks(cancelKeySeekPreviewRunnable)
        seekHandler.postDelayed(cancelKeySeekPreviewRunnable, SEEK_PREVIEW_IDLE_CANCEL_MS)
    }

    private fun commitKeySeekPreview() {
        if (!isSeeking) return
        seekHandler.removeCallbacks(cancelKeySeekPreviewRunnable)
        isSeeking = false
        viewModel.commitSeek(pendingSeekMs / 1000.0, keyframeOnly = true)
        viewModel.setFastSeekMode(false)
        viewModel.clearPreview()
        hideGesturePill()
        if (view != null && !touchHudVisible) {
            binding.seekBar.visibility = View.GONE
            binding.tvSeekTime.visibility = View.GONE
            binding.trickplayPreview.hide()
            binding.layoutTouchBottom.setBackgroundColor(0)
        } else if (view != null && touchHudVisible) {
            scheduleHideTouchHud()
        }
    }

    private fun cancelKeySeekPreview() {
        if (!isSeeking) return
        seekHandler.removeCallbacks(cancelKeySeekPreviewRunnable)
        isSeeking = false
        viewModel.setFastSeekMode(false)
        viewModel.clearPreview()
        hideGesturePill()
        if (view != null) {
            val durMs = effectiveDurationMs()
            val posMs = (viewModel.engineState.value.positionSec * 1000.0).toLong().coerceAtLeast(0L)
            val maxSec = (durMs / 1000L).toInt().coerceAtLeast(1)
            binding.seekBar.max = maxSec
            binding.seekBar.progress = (posMs / 1000L).toInt().coerceIn(0, maxSec)
            binding.tvSeekTime.text = "${formatTime(posMs)} / ${formatTime(durMs)}"
            if (!touchHudVisible) {
                binding.seekBar.visibility = View.GONE
                binding.tvSeekTime.visibility = View.GONE
                binding.trickplayPreview.hide()
                binding.layoutTouchBottom.setBackgroundColor(0)
            } else {
                scheduleHideTouchHud()
            }
        }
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
        UiAnimations.slideFadeIn(binding.btnSkipSegment, fromTranslationYDp = 10f, durationMs = 190L)
        binding.btnSkipSegment.setOnClickListener {
            UiAnimations.playPillBounce(it)
            viewModel.skipSegment(segment)
        }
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
        cancelNextEpisodeCountdown()
        seekHandler.removeCallbacksAndMessages(null)
        panelKeyThrottle.reset()
        isSeeking = false
        consumedBackDown = false
        lastRenderedPaused = null
        binding.surface.keepScreenOn = false
        binding.surface.holder.removeCallback(surfaceCallback)
        (viewModel.activeEngine.value as? ExoEngine)?.attachSubtitleView(null)
        viewModel.stopPlayback()
        super.onDestroyView()
    }

    companion object {
        private const val ARG_ITEM_ID = "arg_item_id"
        private const val ARG_RESUME_TICKS = "arg_resume_ticks"
        private const val SEEK_PREVIEW_IDLE_CANCEL_MS = 8000L
        private const val TOUCH_HUD_AUTO_HIDE_MS = 4500L
        private const val NEXT_EPISODE_COUNTDOWN_SEC = 5

        fun newInstance(
            itemId: String,
            resumeTicks: Long? = null,
            preloadedItem: BaseItemDto? = null
        ): PlayerFragment {
            if (preloadedItem != null && preloadedItem.id == itemId) {
                PlaybackItemHandoff.put(preloadedItem)
            }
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
