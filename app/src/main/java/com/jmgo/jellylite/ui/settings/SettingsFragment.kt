package com.jmgo.jellylite.ui.settings

import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.load
import com.jmgo.jellylite.BuildConfig
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.settings.AudioPassthroughMode
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.databinding.FragmentSettingsBinding
import com.jmgo.jellylite.ui.MainActivity
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.GlassDialogs
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.login.LoginFragment
import kotlinx.coroutines.launch

/**
 * 播放与更新设置页（杜比音效直通 / 杜比视界内核切换 / 设备能力诊断 / 手动检查更新，DESIGN §1.2, §5, §7）。
 */
class SettingsFragment : BaseBindingFragment<FragmentSettingsBinding>() {

    private val viewModel: SettingsViewModel by viewModels {
        ViewModelFactories.settings(appContainer())
    }

    private var renderedAvatarUrl: String? = null

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentSettingsBinding = FragmentSettingsBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }
        binding.frameSettingsAvatar.outlineProvider = ViewOutlineProvider.BACKGROUND
        binding.frameSettingsAvatar.clipToOutline = true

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
        binding.itemLogout.setOnClickListener {
            val displayName = viewModel.account.value.userName.ifBlank {
                getString(R.string.setting_account_unknown)
            }
            GlassDialogs.showMessage(
                context = requireContext(),
                title = getString(R.string.setting_logout_confirm_title),
                message = getString(R.string.setting_logout_confirm_msg_fmt, displayName),
                positiveTextRes = R.string.nav_logout,
                negativeTextRes = R.string.action_cancel,
                onPositive = {
                    viewModel.logout {
                        Navigator.replaceRoot(parentFragmentManager, LoginFragment())
                    }
                }
            )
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
                launch {
                    viewModel.account.collect { account ->
                        renderAccount(account)
                    }
                }
            }
        }

        if (isTv) {
            val savedFocusId = savedInstanceState?.getInt(STATE_FOCUSED_VIEW_ID, View.NO_ID) ?: View.NO_ID
            val target = if (savedFocusId != View.NO_ID) {
                view.findViewById<View>(savedFocusId)?.takeIf { it.visibility == View.VISIBLE && it.isFocusable }
            } else {
                null
            }
            (target ?: binding.itemAudioPassthrough).requestFocus()
        }
    }

    private fun renderAccount(account: SettingsAccountUi) {
        if (!account.loggedIn) {
            binding.layoutAccountCard.visibility = View.GONE
            binding.itemLogout.visibility = View.GONE
            renderedAvatarUrl = null
            binding.ivSettingsUserAvatar.setImageDrawable(null)
            binding.ivSettingsUserAvatar.visibility = View.GONE
            binding.tvSettingsUserAvatar.visibility = View.VISIBLE
            return
        }
        binding.layoutAccountCard.visibility = View.VISIBLE
        binding.itemLogout.visibility = View.VISIBLE
        val displayName = account.userName.ifBlank { getString(R.string.setting_account_unknown) }
        binding.tvAccountName.text = displayName
        binding.tvAccountServer.text = getString(R.string.setting_account_server_fmt, account.serverUrl)
        binding.tvSettingsUserAvatar.text =
            displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "J"
        renderUserAvatar(account.avatarUrl)
    }

    private fun renderUserAvatar(avatarUrl: String?) {
        if (avatarUrl == renderedAvatarUrl) return
        renderedAvatarUrl = avatarUrl
        if (avatarUrl.isNullOrBlank()) {
            binding.ivSettingsUserAvatar.setImageDrawable(null)
            binding.ivSettingsUserAvatar.visibility = View.GONE
            binding.tvSettingsUserAvatar.visibility = View.VISIBLE
            return
        }
        binding.ivSettingsUserAvatar.visibility = View.VISIBLE
        binding.ivSettingsUserAvatar.load(avatarUrl) {
            listener(
                onSuccess = { _, _ ->
                    val b = bindingOrNull ?: return@listener
                    b.ivSettingsUserAvatar.visibility = View.VISIBLE
                    b.tvSettingsUserAvatar.visibility = View.GONE
                },
                onError = { _, _ ->
                    val b = bindingOrNull ?: return@listener
                    b.ivSettingsUserAvatar.visibility = View.GONE
                    b.tvSettingsUserAvatar.visibility = View.VISIBLE
                }
            )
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
        viewModel.refreshAccount()
    }

    override fun onDestroyView() {
        renderedAvatarUrl = null
        super.onDestroyView()
    }

    companion object {
        private const val STATE_FOCUSED_VIEW_ID = "focused_view_id"
    }
}
