package com.jmgo.jellylite.ui.settings

import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jmgo.jellylite.BuildConfig
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.settings.AudioPassthroughMode
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.databinding.FragmentSettingsBinding
import com.jmgo.jellylite.ui.MainActivity
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import kotlinx.coroutines.launch

/**
 * 播放与更新设置页（杜比音效直通 / 杜比视界内核切换 / 设备能力诊断 / 手动检查更新，DESIGN §1.2, §5, §7）。
 */
class SettingsFragment : BaseBindingFragment<FragmentSettingsBinding>() {

    private val viewModel: SettingsViewModel by viewModels {
        ViewModelFactories.settings(appContainer())
    }

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentSettingsBinding = FragmentSettingsBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }

        binding.itemAudioPassthrough.setOnClickListener {
            viewModel.cycleAudioPassthroughMode(1)
        }
        binding.itemAudioPassthrough.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        viewModel.cycleAudioPassthroughMode(-1)
                        return@setOnKeyListener true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        viewModel.cycleAudioPassthroughMode(1)
                        return@setOnKeyListener true
                    }
                }
            }
            false
        }
        binding.itemDvEngine.setOnClickListener {
            viewModel.cycleDolbyVisionEngineMode(1)
        }
        binding.itemDvEngine.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        viewModel.cycleDolbyVisionEngineMode(-1)
                        return@setOnKeyListener true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        viewModel.cycleDolbyVisionEngineMode(1)
                        return@setOnKeyListener true
                    }
                }
            }
            false
        }
        binding.itemSeekStep.setOnClickListener {
            viewModel.cycleSeekStepOption(1)
        }
        binding.itemSeekStep.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        viewModel.cycleSeekStepOption(-1)
                        return@setOnKeyListener true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        viewModel.cycleSeekStepOption(1)
                        return@setOnKeyListener true
                    }
                }
            }
            false
        }
        binding.itemCheckUpdate.text =
            getString(R.string.setting_check_update_fmt, BuildConfig.VERSION_NAME)
        binding.itemCheckUpdate.setOnClickListener {
            (requireActivity() as MainActivity).updateUi.checkManually()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.audioMode.collect { mode ->
                        val label = when (mode) {
                            AudioPassthroughMode.AUTO -> getString(R.string.mode_audio_auto)
                            AudioPassthroughMode.PASSTHROUGH -> getString(R.string.mode_audio_passthrough)
                            AudioPassthroughMode.DECODE -> getString(R.string.mode_audio_decode)
                        }
                        binding.itemAudioPassthrough.text =
                            getString(R.string.setting_audio_passthrough_fmt, label)
                    }
                }
                launch {
                    viewModel.dvMode.collect { mode ->
                        val label = when (mode) {
                            DolbyVisionEngineMode.AUTO -> getString(R.string.mode_dv_auto)
                            DolbyVisionEngineMode.PREFER_EXO -> getString(R.string.mode_dv_prefer_exo)
                            DolbyVisionEngineMode.FORCE_MPV -> getString(R.string.mode_dv_force_mpv)
                        }
                        binding.itemDvEngine.text =
                            getString(R.string.setting_dv_engine_fmt, label)
                    }
                }
                launch {
                    viewModel.seekStep.collect { step ->
                        binding.itemSeekStep.text =
                            getString(R.string.setting_seek_step_fmt, step.seconds)
                    }
                }
                launch {
                    viewModel.capabilitiesSummary.collect { summary ->
                        binding.tvCapabilities.text = summary
                    }
                }
            }
        }

        if (isTv) {
            val savedFocusId = savedInstanceState?.getInt(STATE_FOCUSED_VIEW_ID, View.NO_ID) ?: View.NO_ID
            val target = if (savedFocusId != View.NO_ID) view.findViewById<View>(savedFocusId) else null
            (target ?: binding.itemAudioPassthrough).requestFocus()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val focusedId = view?.findFocus()?.id ?: View.NO_ID
        if (focusedId != View.NO_ID) {
            outState.putInt(STATE_FOCUSED_VIEW_ID, focusedId)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshCapabilities()
    }

    companion object {
        private const val STATE_FOCUSED_VIEW_ID = "focused_view_id"
    }
}
