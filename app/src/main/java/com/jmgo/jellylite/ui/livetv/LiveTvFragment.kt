package com.jmgo.jellylite.ui.livetv

import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.databinding.FragmentLivetvBinding
import com.jmgo.jellylite.tvremote.RemoteKeyHandler
import com.jmgo.jellylite.tvremote.RemoteKeyThrottle
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import kotlinx.coroutines.launch

/**
 * 左侧频道列表 + 当前/下一档 EPG 节目单 + 全屏上下键切台页（DESIGN §1.2 & §5）。
 */
class LiveTvFragment : BaseBindingFragment<FragmentLivetvBinding>(), RemoteKeyHandler {

    private val viewModel: LiveTvViewModel by viewModels {
        ViewModelFactories.liveTv(appContainer())
    }

    private lateinit var channelAdapter: ChannelAdapter
    private val osdHandler = Handler(Looper.getMainLooper())
    private val hideOsdRunnable = Runnable {
        if (view != null) {
            binding.layoutOsd.visibility = View.GONE
        }
    }

    private var guideInitialFocusDone = false
    private val zapThrottle = RemoteKeyThrottle.eased(
        maxIntervalMs = 280L,
        minIntervalMs = 100L,
        rampDurationMs = 1000L
    )
    private var backgroundPausedChannel: BaseItemDto? = null

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            val rect = holder.surfaceFrame
            viewModel.attachSurface(holder.surface, rect.width(), rect.height())
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            viewModel.updateSurfaceSize(width, height)
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            viewModel.detachSurface()
        }
    }

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentLivetvBinding = FragmentLivetvBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.layoutOsdTouchControls.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.tvOsdHint.visibility = if (isTv) View.VISIBLE else View.GONE
        applyResponsiveLayout()

        binding.surface.holder.addCallback(surfaceCallback)
        binding.surface.setOnClickListener {
            if (binding.layoutGuide.visibility == View.VISIBLE) {
                if (viewModel.uiState.value.currentChannel != null &&
                    viewModel.uiState.value.channels.isNotEmpty()
                ) {
                    closeGuide()
                }
            } else if (binding.layoutOsd.visibility == View.VISIBLE) {
                binding.layoutOsd.visibility = View.GONE
                osdHandler.removeCallbacks(hideOsdRunnable)
            } else {
                showOsdAutoHide()
            }
        }

        binding.btnLivetvBack.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playDirectionalNudge(it, direction = -1)
            Navigator.pop(parentFragmentManager)
        }
        binding.btnLivetvGuide.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            openGuide()
        }
        binding.btnLivetvPrev.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playDirectionalNudge(it, direction = -1)
            viewModel.zap(-1)
            showOsdAutoHide()
        }
        binding.btnLivetvNext.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playDirectionalNudge(it, direction = 1)
            viewModel.zap(1)
            showOsdAutoHide()
        }
        listOf(
            binding.btnLivetvBack,
            binding.btnLivetvGuide,
            binding.btnLivetvPrev,
            binding.btnLivetvNext
        ).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.PILL
            )
        }

        channelAdapter = ChannelAdapter { item ->
            viewModel.selectChannel(item.channel)
            closeGuide()
            showOsdAutoHide()
        }
        binding.rvChannels.layoutManager = LinearLayoutManager(requireContext())
        binding.rvChannels.adapter = channelAdapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { render(it) } }
                launch {
                    viewModel.errorEvents.collect { msg ->
                        if (msg.isNotBlank()) {
                            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }

        viewModel.loadChannelsAndEpg()
    }

    private fun render(state: LiveTvUiState) {
        val activeId = state.currentChannel?.channel?.id
        channelAdapter.submitList(state.channels, activeId)

        when {
            state.loading -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.livetv_loading_channels)
                binding.tvGuideEmpty.visibility = View.GONE
            }
            state.error != null -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.text = state.error
                binding.tvGuideEmpty.visibility = View.GONE
            }
            state.channels.isEmpty() -> {
                binding.tvStatus.visibility = View.GONE
                binding.tvGuideEmpty.visibility = View.VISIBLE
            }
            state.streamLoading -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.livetv_buffering)
                binding.tvGuideEmpty.visibility = View.GONE
            }
            else -> {
                binding.tvStatus.visibility = View.GONE
                binding.tvGuideEmpty.visibility = View.GONE
            }
        }

        val current = state.currentChannel
        if (current != null) {
            binding.tvOsdChannel.text = "${current.numberLabel}  ${current.name}"
            binding.tvOsdProgram.text =
                current.currentProgramTitle ?: getString(R.string.livetv_no_program)
            if (!current.nextProgramTitle.isNullOrBlank()) {
                binding.tvOsdNext.visibility = View.VISIBLE
                binding.tvOsdNext.text =
                    getString(R.string.livetv_next_program_fmt, current.nextProgramTitle)
            } else {
                binding.tvOsdNext.visibility = View.GONE
            }
        }

        if (!guideInitialFocusDone &&
            DeviceFormFactor.isTv(requireContext()) &&
            binding.layoutGuide.visibility == View.VISIBLE &&
            state.channels.isNotEmpty()
        ) {
            guideInitialFocusDone = true
            focusCurrentChannel()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout()
    }

    private fun applyResponsiveLayout() {
        val lp = binding.layoutGuide.layoutParams
        val dm = resources.displayMetrics
        val density = dm.density
        lp.width = if (DeviceFormFactor.isTv(requireContext())) {
            (420 * density).toInt()
        } else {
            minOf((340 * density).toInt(), (dm.widthPixels * 0.75).toInt())
        }
        binding.layoutGuide.layoutParams = lp
    }

    private fun openGuide() {
        binding.layoutGuide.visibility = View.VISIBLE
        binding.layoutOsd.visibility = View.GONE
        osdHandler.removeCallbacks(hideOsdRunnable)
        focusCurrentChannel()
    }

    private fun closeGuide() {
        binding.layoutGuide.visibility = View.GONE
    }

    private fun showOsdAutoHide() {
        if (viewModel.uiState.value.currentChannel == null) return
        binding.layoutOsd.visibility = View.VISIBLE
        osdHandler.removeCallbacks(hideOsdRunnable)
        osdHandler.postDelayed(hideOsdRunnable, OSD_HIDE_DELAY_MS)
    }

    private fun focusCurrentChannel() {
        val b = bindingOrNull ?: return
        val state = viewModel.uiState.value
        val activeId = state.currentChannel?.channel?.id
        val index = state.channels.indexOfFirst { it.channel.id == activeId }.coerceAtLeast(0)
        b.rvChannels.post {
            val b1 = bindingOrNull ?: return@post
            if (!isAdded || view == null) return@post
            b1.rvChannels.scrollToPosition(index)
            b1.rvChannels.post {
                val b2 = bindingOrNull ?: return@post
                if (!isAdded || view == null) return@post
                b2.rvChannels.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus()
            }
        }
    }

    override fun onKey(event: KeyEvent): Boolean {
        val guideVisible = binding.layoutGuide.visibility == View.VISIBLE
        if (!guideVisible) {
            val isZapKey = event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN
            if (event.action == KeyEvent.ACTION_UP && isZapKey) {
                zapThrottle.reset()
                return true
            }
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (isZapKey && event.repeatCount > 0 && !zapThrottle.shouldAccept(event.keyCode)) {
                    return true
                }
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_CHANNEL_UP -> {
                        viewModel.zap(-1)
                        showOsdAutoHide()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        viewModel.zap(1)
                        showOsdAutoHide()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_MENU -> {
                        openGuide()
                        return true
                    }
                }
            } else if (event.action == KeyEvent.ACTION_UP && event.keyCode == KeyEvent.KEYCODE_BACK) {
                Navigator.pop(parentFragmentManager)
                return true
            }
            return false
        }

        if (event.action == KeyEvent.ACTION_UP && event.keyCode == KeyEvent.KEYCODE_BACK) {
            val state = viewModel.uiState.value
            if (state.currentChannel != null && state.channels.isNotEmpty()) {
                closeGuide()
                return true
            }
            Navigator.pop(parentFragmentManager)
            return true
        }
        return false
    }

    override fun onStart() {
        super.onStart()
        val resumeCh = backgroundPausedChannel
        backgroundPausedChannel = null
        if (resumeCh != null && viewModel.uiState.value.currentChannel == null) {
            viewModel.selectChannel(resumeCh)
        }
    }

    override fun onStop() {
        if (!requireActivity().isChangingConfigurations) {
            // 按 Home 键退到后台时立即释放服务端 LiveStreamId，避免后台长期霸占 Tuner
            backgroundPausedChannel = viewModel.uiState.value.currentChannel?.channel
            viewModel.closeSession()
        }
        super.onStop()
    }

    override fun onDestroyView() {
        backgroundPausedChannel = null
        guideInitialFocusDone = false
        osdHandler.removeCallbacksAndMessages(null)
        binding.surface.holder.removeCallback(surfaceCallback)
        viewModel.detachSurface()
        viewModel.closeSession()
        super.onDestroyView()
    }

    companion object {
        private const val OSD_HIDE_DELAY_MS = 3000L
    }
}
