package com.jmgo.jellylite.ui.player

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.FragmentPlayerBinding
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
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

    private val seekHandler = Handler(Looper.getMainLooper())
    private var isSeeking = false
    private var pendingSeekMs = 0L

    private val commitSeekRunnable = Runnable {
        if (!isSeeking) return@Runnable
        isSeeking = false
        viewModel.commitSeek(pendingSeekMs / 1000.0)
        viewModel.clearPreview()
        if (view != null) {
            binding.seekBar.visibility = View.GONE
            binding.tvSeekTime.visibility = View.GONE
            binding.trickplayPreview.hide()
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

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.activeEngine.collect { engine ->
                        if (engine is ExoEngine) {
                            binding.subtitleView.visibility = View.VISIBLE
                            engine.attachSubtitleView(binding.subtitleView)
                        } else {
                            binding.subtitleView.visibility = View.GONE
                        }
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

    override fun onKey(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false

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

        val stepMs = when {
            repeatCount > 15 -> 60_000L
            repeatCount > 5 -> 30_000L
            else -> 10_000L
        }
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

    private fun showControlMenuDialog() {
        val items = arrayOf(
            getString(R.string.player_menu_audio),
            getString(R.string.player_menu_subtitle),
            getString(R.string.player_menu_speed)
        )
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.player_menu_title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showAudioTrackDialog()
                    1 -> showSubtitleTrackDialog()
                    2 -> showSpeedDialog()
                }
            }
            .show()
    }

    private fun showAudioTrackDialog() {
        val tracks = viewModel.engineState.value.audioTracks
        if (tracks.isEmpty()) return
        val labels = tracks.map { track ->
            listOfNotNull(track.title, track.lang).joinToString(" · ")
                .ifBlank { "音轨 #${track.id}" }
        }.toTypedArray()

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.player_menu_audio)
            .setItems(labels) { _, which ->
                viewModel.switchAudio(tracks[which].id)
            }
            .show()
    }

    private fun showSubtitleTrackDialog() {
        val tracks = viewModel.engineState.value.subtitleTracks
        val labels = mutableListOf(getString(R.string.player_subtitle_off))
        val ids = mutableListOf(-1)
        for (track in tracks) {
            val label = listOfNotNull(track.title, track.lang).joinToString(" · ")
                .ifBlank { "字幕 #${track.id}" }
            labels += label
            ids += track.id
        }

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.player_menu_subtitle)
            .setItems(labels.toTypedArray()) { _, which ->
                viewModel.switchSubtitle(ids[which])
            }
            .show()
    }

    private fun showSpeedDialog() {
        val speeds = doubleArrayOf(0.75, 1.0, 1.25, 1.5, 2.0)
        val labels = speeds.map { "${it}x" }.toTypedArray()
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.player_menu_speed)
            .setItems(labels) { _, which ->
                viewModel.setSpeed(speeds[which])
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
