package com.jmgo.jellylite.ui.settings

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.load
import com.jmgo.jellylite.BuildConfig
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.settings.AudioPassthroughMode
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.core.settings.SubtitleBackgroundStyle
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig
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

        bindCycleSetting(binding.itemAudioPassthrough) { viewModel.cycleAudioPassthroughMode(it) }
        bindCycleSetting(binding.itemDvEngine) { viewModel.cycleDolbyVisionEngineMode(it) }
        bindCycleSetting(binding.itemSeekStep) { viewModel.cycleSeekStepOption(it) }

        bindCycleSetting(binding.itemSubtitleLang) { viewModel.cycleSubtitleLanguagePreference(it) }
        bindCycleSetting(binding.itemSubtitleSize) { viewModel.cycleSubtitleSize(it) }
        bindCycleSetting(binding.itemSubtitlePos) { viewModel.cycleSubtitlePosition(it) }
        bindCycleSetting(binding.itemSubtitleColor) { viewModel.cycleSubtitleTextColor(it) }
        bindCycleSetting(binding.itemSubtitleBg) { viewModel.cycleSubtitleBackgroundStyle(it) }
        bindCycleSetting(binding.itemSubtitleBold) { viewModel.toggleSubtitleBold() }
        binding.itemSubtitleReset.setOnClickListener {
            viewModel.resetSubtitleStyle()
            Toast.makeText(requireContext(), R.string.setting_subtitle_reset_done, Toast.LENGTH_SHORT).show()
        }
        binding.itemCheckUpdate.text =
            getString(R.string.setting_check_update_fmt, BuildConfig.VERSION_NAME)
        binding.itemCheckUpdate.setOnClickListener {
            (requireActivity() as MainActivity).updateUi.checkManually()
        }
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.btnBack,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
        )
        listOf(
            binding.itemAudioPassthrough,
            binding.itemDvEngine,
            binding.itemSeekStep,
            binding.itemSubtitleLang,
            binding.itemSubtitleSize,
            binding.itemSubtitlePos,
            binding.itemSubtitleColor,
            binding.itemSubtitleBg,
            binding.itemSubtitleBold,
            binding.itemCheckUpdate,
            binding.itemLogout
        ).forEach { item ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                item,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ROW
            )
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
                    viewModel.subtitleLangPref.collect { pref ->
                        binding.itemSubtitleLang.text =
                            getString(R.string.setting_subtitle_lang_fmt, pref.displayLabel)
                    }
                }
                launch {
                    viewModel.subtitleStyle.collect { style ->
                        binding.itemSubtitleSize.text =
                            getString(R.string.setting_subtitle_size_fmt, style.size.displayLabel)
                        binding.itemSubtitlePos.text = getString(
                            R.string.setting_subtitle_pos_fmt,
                            SubtitleStyleConfig.formatPositionLabel(style.bottomPosition)
                        )
                        binding.itemSubtitleColor.text =
                            getString(R.string.setting_subtitle_color_fmt, style.textColor.displayLabel)
                        binding.itemSubtitleBg.text =
                            getString(R.string.setting_subtitle_bg_fmt, style.backgroundStyle.displayLabel)
                        val boldLabel = getString(
                            if (style.bold) R.string.setting_toggle_on else R.string.setting_toggle_off
                        )
                        binding.itemSubtitleBold.text =
                            getString(R.string.setting_subtitle_bold_fmt, boldLabel)
                        renderSubtitlePreview(style)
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

    private fun bindCycleSetting(view: View, onCycle: (Int) -> Unit) {
        view.setOnClickListener { onCycle(1) }
        view.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        onCycle(-1)
                        return@setOnKeyListener true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        onCycle(1)
                        return@setOnKeyListener true
                    }
                }
            }
            false
        }
    }

    private fun renderSubtitlePreview(style: SubtitleStyleConfig) {
        val density = resources.displayMetrics.density
        val preview = binding.tvSubtitlePreview
        preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, (14f * style.scale.toFloat()).coerceIn(10f, 26f))
        preview.setTextColor(style.textColor.argb)
        preview.setTypeface(if (style.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT)

        val lp = preview.layoutParams as FrameLayout.LayoutParams
        val offsetRatio = (SubtitleStyleConfig.MAX_POSITION - style.bottomPosition) /
            (SubtitleStyleConfig.MAX_POSITION - SubtitleStyleConfig.MIN_POSITION).toFloat()
        lp.bottomMargin = ((4f + offsetRatio * 42f) * density).toInt()
        preview.layoutParams = lp

        when (style.backgroundStyle) {
            SubtitleBackgroundStyle.OUTLINE -> {
                preview.background = null
                preview.setPadding(0, 0, 0, 0)
                preview.setShadowLayer(4f * density, 0f, 1.5f * density, Color.BLACK)
            }
            SubtitleBackgroundStyle.SHADOW -> {
                preview.background = null
                preview.setPadding(0, 0, 0, 0)
                preview.setShadowLayer(6f * density, 1.5f * density, 2.5f * density, 0xDD000000.toInt())
            }
            SubtitleBackgroundStyle.TRANSLUCENT_BOX -> {
                preview.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                preview.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 6f * density
                    setColor(0x99000000.toInt())
                }
                val padH = (10 * density).toInt()
                val padV = (4 * density).toInt()
                preview.setPadding(padH, padV, padH, padV)
            }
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
