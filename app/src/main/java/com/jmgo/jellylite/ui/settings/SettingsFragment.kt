package com.jmgo.jellylite.ui.settings

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.load
import com.jmgo.jellylite.BuildConfig
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.settings.AudioPassthroughMode
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.core.settings.ServerTranscodeMode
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
    private var selectedSection: Int = SECTION_PLAYBACK

    private val navItems: List<TextView>
        get() = listOf(binding.navPlayback, binding.navSubtitle, binding.navSystem)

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

        selectedSection = savedInstanceState?.getInt(STATE_SELECTED_SECTION, SECTION_PLAYBACK) ?: SECTION_PLAYBACK
        navItems.forEachIndexed { idx, navView ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                navView,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.PILL
            )
            navView.setOnClickListener {
                com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
                selectSection(idx)
            }
            navView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus && selectedSection != idx) {
                    selectSection(idx)
                }
            }
        }
        applyResponsiveLayout()
        selectSection(selectedSection)

        bindCycleSetting(binding.itemServerTranscode) { viewModel.cycleServerTranscodeMode(it) }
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
            binding.itemServerTranscode,
            binding.itemAudioPassthrough,
            binding.itemDvEngine,
            binding.itemSeekStep,
            binding.itemSubtitleLang,
            binding.itemSubtitleSize,
            binding.itemSubtitlePos,
            binding.itemSubtitleColor,
            binding.itemSubtitleBg,
            binding.itemSubtitleBold,
            binding.itemSubtitleReset,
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
                    viewModel.serverTranscodeMode.collect { mode ->
                        val label = when (mode) {
                            ServerTranscodeMode.SMART_SERVER -> getString(R.string.mode_server_transcode_smart)
                            ServerTranscodeMode.ALWAYS_SERVER -> getString(R.string.mode_server_transcode_always)
                            ServerTranscodeMode.DIRECT_FIRST -> getString(R.string.mode_server_transcode_direct)
                        }
                        binding.itemServerTranscode.text =
                            formatSettingText(getString(R.string.setting_server_transcode_fmt, label))
                    }
                }
                launch {
                    viewModel.audioMode.collect { mode ->
                        val label = when (mode) {
                            AudioPassthroughMode.AUTO -> getString(R.string.mode_audio_auto)
                            AudioPassthroughMode.PASSTHROUGH -> getString(R.string.mode_audio_passthrough)
                            AudioPassthroughMode.DECODE -> getString(R.string.mode_audio_decode)
                        }
                        binding.itemAudioPassthrough.text =
                            formatSettingText(getString(R.string.setting_audio_passthrough_fmt, label))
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
                            formatSettingText(getString(R.string.setting_dv_engine_fmt, label))
                    }
                }
                launch {
                    viewModel.seekStep.collect { step ->
                        binding.itemSeekStep.text =
                            formatSettingText(getString(R.string.setting_seek_step_fmt, step.seconds))
                    }
                }
                launch {
                    viewModel.subtitleLangPref.collect { pref ->
                        binding.itemSubtitleLang.text =
                            formatSettingText(getString(R.string.setting_subtitle_lang_fmt, pref.displayLabel))
                    }
                }
                launch {
                    viewModel.subtitleStyle.collect { style ->
                        binding.itemSubtitleSize.text =
                            formatSettingText(getString(R.string.setting_subtitle_size_fmt, style.size.displayLabel))
                        binding.itemSubtitlePos.text = formatSettingText(
                            getString(
                                R.string.setting_subtitle_pos_fmt,
                                SubtitleStyleConfig.formatPositionLabel(style.bottomPosition)
                            )
                        )
                        binding.itemSubtitleColor.text =
                            formatSettingText(getString(R.string.setting_subtitle_color_fmt, style.textColor.displayLabel))
                        binding.itemSubtitleBg.text =
                            formatSettingText(getString(R.string.setting_subtitle_bg_fmt, style.backgroundStyle.displayLabel))
                        val boldLabel = getString(
                            if (style.bold) R.string.setting_toggle_on else R.string.setting_toggle_off
                        )
                        binding.itemSubtitleBold.text =
                            formatSettingText(getString(R.string.setting_subtitle_bold_fmt, boldLabel))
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
            (target ?: navItems.getOrNull(selectedSection) ?: binding.itemServerTranscode).requestFocus()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout()
    }

    private fun applyResponsiveLayout() {
        val compact = DeviceFormFactor.isCompactWidth(requireContext())
        val density = resources.displayMetrics.density
        binding.layoutSettingsBody.orientation =
            if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL

        val navLp = binding.layoutSettingsNav.layoutParams as LinearLayout.LayoutParams
        val scrollLp = binding.scrollSettingsContent.layoutParams as LinearLayout.LayoutParams
        val innerLp = binding.layoutSettingsContentInner.layoutParams

        val navIcons = listOf(R.drawable.ic_hdr, R.drawable.ic_subtitle, R.drawable.ic_settings)
        if (compact) {
            binding.layoutSettingsNav.orientation = LinearLayout.HORIZONTAL
            navLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            navLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            navLp.marginEnd = 0
            navLp.bottomMargin = (18 * density).toInt()

            val padH = (6 * density).toInt()
            val padV = (10 * density).toInt()
            val iconPad = (6 * density).toInt()
            navItems.forEachIndexed { idx, tv ->
                val itemLp = tv.layoutParams as LinearLayout.LayoutParams
                itemLp.width = 0
                itemLp.weight = 1f
                itemLp.topMargin = 0
                itemLp.marginStart = if (idx == 0) 0 else (8 * density).toInt()
                tv.layoutParams = itemLp
                tv.setCompoundDrawablesRelativeWithIntrinsicBounds(0, navIcons[idx], 0, 0)
                tv.compoundDrawablePadding = iconPad
                tv.setPadding(padH, padV, padH, padV)
                tv.gravity = Gravity.CENTER
                tv.maxLines = 1
                tv.ellipsize = TextUtils.TruncateAt.END
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            }

            scrollLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            scrollLp.height = 0
            scrollLp.weight = 1f
            innerLp.width = ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            val navGapPx = resources.getDimensionPixelSize(R.dimen.settings_nav_gap)
            binding.layoutSettingsNav.orientation = LinearLayout.VERTICAL
            navLp.width = (240 * density).toInt()
            navLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            navLp.marginEnd = (44 * density).toInt()
            navLp.bottomMargin = 0

            val padH = (18 * density).toInt()
            val padV = (15 * density).toInt()
            val iconPad = (14 * density).toInt()
            navItems.forEachIndexed { idx, tv ->
                val itemLp = tv.layoutParams as LinearLayout.LayoutParams
                itemLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                itemLp.weight = 0f
                itemLp.marginStart = 0
                itemLp.topMargin = if (idx == 0) 0 else navGapPx
                tv.layoutParams = itemLp
                tv.setCompoundDrawablesRelativeWithIntrinsicBounds(navIcons[idx], 0, 0, 0)
                tv.compoundDrawablePadding = iconPad
                tv.setPadding(padH, padV, padH, padV)
                tv.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                tv.maxLines = 2
                tv.ellipsize = null
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            }

            scrollLp.width = 0
            scrollLp.height = ViewGroup.LayoutParams.MATCH_PARENT
            scrollLp.weight = 1f
            val availablePx = resources.displayMetrics.widthPixels - (340 * density).toInt()
            val maxContentPx = (780 * density).toInt()
            innerLp.width = if (availablePx > maxContentPx) maxContentPx else ViewGroup.LayoutParams.MATCH_PARENT
        }
        binding.layoutSettingsNav.layoutParams = navLp
        binding.scrollSettingsContent.layoutParams = scrollLp
        binding.layoutSettingsContentInner.layoutParams = innerLp
    }

    private var hasSelectedSectionOnce = false

    private fun selectSection(index: Int) {
        selectedSection = index.coerceIn(SECTION_PLAYBACK, SECTION_SYSTEM)
        val activeColor = ContextCompat.getColor(requireContext(), R.color.accent_primary)
        val normalColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        navItems.forEachIndexed { i, tv ->
            val selected = i == selectedSection
            tv.isSelected = selected
            tv.setTextColor(if (selected) activeColor else normalColor)
            tv.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }
        binding.panelPlayback.visibility = if (selectedSection == SECTION_PLAYBACK) View.VISIBLE else View.GONE
        binding.panelSubtitle.visibility = if (selectedSection == SECTION_SUBTITLE) View.VISIBLE else View.GONE
        binding.panelSystem.visibility = if (selectedSection == SECTION_SYSTEM) View.VISIBLE else View.GONE
        binding.scrollSettingsContent.scrollTo(0, 0)
        val targetNav = navItems.getOrNull(selectedSection) ?: return
        val shouldAnimate = hasSelectedSectionOnce
        hasSelectedSectionOnce = true
        targetNav.post {
            if (!isAdded || bindingOrNull == null) return@post
            (activity as? MainActivity)?.glideLiquidGlassTo(targetNav, persist = true, animate = shouldAnimate)
        }
    }

    private fun formatSettingText(fullText: String): CharSequence {
        val splitIdx = fullText.indexOf('：')
        if (splitIdx <= 0 || splitIdx >= fullText.length - 1) return fullText
        val labelColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        val valueColor = ContextCompat.getColor(requireContext(), R.color.text_primary)
        return SpannableStringBuilder(fullText).apply {
            setSpan(ForegroundColorSpan(labelColor), 0, splitIdx + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(valueColor), splitIdx + 1, fullText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.BOLD), splitIdx + 1, fullText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun bindCycleSetting(view: View, onCycle: (Int) -> Unit) {
        view.setOnClickListener {
            onCycle(1)
            (activity as? MainActivity)?.glideLiquidGlassTo(view, persist = true, animate = true)
        }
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
        outState.putInt(STATE_SELECTED_SECTION, selectedSection)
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
        private const val STATE_SELECTED_SECTION = "selected_section"
        private const val SECTION_PLAYBACK = 0
        private const val SECTION_SUBTITLE = 1
        private const val SECTION_SYSTEM = 2
    }
}
