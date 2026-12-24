package com.jmgo.jellylite.ui

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.load
import com.jmgo.jellylite.JellyLiteApp
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.databinding.ActivityMainBinding
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.home.HomeFragment
import com.jmgo.jellylite.ui.livetv.LiveTvFragment
import com.jmgo.jellylite.ui.login.LoginFragment
import com.jmgo.jellylite.ui.music.MusicPlayerFragment
import com.jmgo.jellylite.ui.player.PlayerFragment
import com.jmgo.jellylite.ui.search.GlobalSearchDialogFragment
import com.jmgo.jellylite.ui.update.UpdateUiController
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 单 Activity 主容器（DESIGN §1.2, §2 Auth, §5, §7）。
 * 兼容 Android TV 遥控器与手机触屏横竖屏（系统安全边距与播放器全屏沉浸横屏切换）。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    lateinit var updateUi: UpdateUiController
        private set

    private val dpadRepeatThrottle = com.jmgo.jellylite.ui.common.KeyThrottle.eased()
    private var pressedConfirmView: View? = null
    private var exitConfirmDialog: android.app.Dialog? = null
    private var renderedMiniCoverUrl: String? = null

    private var latestSafeInsets: Insets = Insets.NONE

    private val fragmentLifecycleCallbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentResumed(fm: FragmentManager, f: Fragment) {
            if (f.id == R.id.nav_host) {
                updateMiniPlayerBar()
                updateScreenMode()
            }
        }
    }

    private val backStackListener = FragmentManager.OnBackStackChangedListener {
        updateMiniPlayerBar()
        updateScreenMode()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            latestSafeInsets = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            updateScreenMode()
            insets
        }

        val container = (application as JellyLiteApp).container
        updateUi = UpdateUiController(
            activity = this,
            checker = container.updateChecker,
            downloader = container.apkDownloader,
            installer = container.apkInstaller,
            prefs = container.updatePreferences
        )

        val openMusicPlayer = View.OnClickListener {
            val current = supportFragmentManager.findFragmentById(R.id.nav_host)
            if (current !is MusicPlayerFragment) {
                Navigator.push(supportFragmentManager, MusicPlayerFragment())
            }
        }
        binding.miniPlayer.root.setOnClickListener(openMusicPlayer)
        binding.miniPlayer.btnMiniOpen.setOnClickListener(openMusicPlayer)
        binding.miniPlayer.btnMiniPlayPause.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playTogglePulse(it)
            container.musicPlayer.togglePause()
        }
        binding.miniPlayer.btnMiniNext.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playDirectionalNudge(it, direction = 1)
            container.appScope.launch { container.musicPlayer.next() }
        }
        binding.miniPlayer.btnMiniClose.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playSpinTick(it, degrees = 30f)
            container.musicPlayer.stop()
        }
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.miniPlayer.btnMiniOpen,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ROW
        )
        listOf(
            binding.miniPlayer.btnMiniPlayPause,
            binding.miniPlayer.btnMiniNext,
            binding.miniPlayer.btnMiniClose
        ).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
            )
        }
        binding.glassFocusGlide.attachTo(binding.root)

        onBackPressedDispatcher.addCallback(
            this,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (supportFragmentManager.backStackEntryCount > 0) {
                        if (!supportFragmentManager.isStateSaved) {
                            supportFragmentManager.popBackStack()
                        }
                    } else {
                        showExitConfirmDialog()
                    }
                }
            }
        )

        supportFragmentManager.registerFragmentLifecycleCallbacks(fragmentLifecycleCallbacks, false)
        supportFragmentManager.addOnBackStackChangedListener(backStackListener)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 仅监听曲目与暂停状态变化，避免视频/直播播放时 time-pos 高频唤醒主线程
                combine(
                    container.musicPlayer.nowPlaying,
                    container.mpvEngine.state.map { it.paused }.distinctUntilChanged()
                ) { track, paused -> track to paused }
                    .collect { updateMiniPlayerBar() }
            }
        }
        binding.miniPlayer.frameMiniCover.outlineProvider = ViewOutlineProvider.BACKGROUND
        binding.miniPlayer.frameMiniCover.clipToOutline = true
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.mpvEngine.state
                    .map { st ->
                        if (st.durationSec > 0.0) {
                            ((st.positionSec / st.durationSec) * 100.0).toInt().coerceIn(0, 100)
                        } else {
                            0
                        }
                    }
                    .distinctUntilChanged()
                    .collect { pct -> updateMiniPlayerProgress(pct) }
            }
        }

        if (savedInstanceState == null) {
            lifecycleScope.launch {
                val session = runCatching { container.authStore.load() }.getOrNull()
                if (isFinishing || isDestroyed) return@launch
                val target = if (session != null) HomeFragment() else LoginFragment()
                Navigator.replaceRoot(supportFragmentManager, target)
            }
            updateUi.checkSilently()
        }
    }

    override fun onResume() {
        super.onResume()
        updateUi.onActivityResumed()
    }

    private fun showExitConfirmDialog() {
        if (isFinishing || isDestroyed) return
        if (exitConfirmDialog?.isShowing == true) return
        exitConfirmDialog = com.jmgo.jellylite.ui.common.GlassDialogs.showMessage(
            context = this,
            title = getString(R.string.exit_app_confirm_title),
            message = getString(R.string.exit_app_confirm_msg),
            positiveTextRes = R.string.exit_app_confirm_positive,
            negativeTextRes = R.string.action_cancel,
            focusNegativeByDefault = true,
            onPositive = {
                exitConfirmDialog = null
                finish()
            },
            onNegative = {
                exitConfirmDialog = null
            }
        ).apply {
            setOnDismissListener { exitConfirmDialog = null }
        }
    }

    override fun onDestroy() {
        exitConfirmDialog?.dismiss()
        exitConfirmDialog = null
        binding.glassFocusGlide.detach()
        supportFragmentManager.unregisterFragmentLifecycleCallbacks(fragmentLifecycleCallbacks)
        supportFragmentManager.removeOnBackStackChangedListener(backStackListener)
        super.onDestroy()
    }

    private fun updateScreenMode() {
        val current = supportFragmentManager.findFragmentById(R.id.nav_host)
        val isFullscreenVideo = current is PlayerFragment || current is LiveTvFragment
        val controller = WindowInsetsControllerCompat(window, binding.root)

        if (isFullscreenVideo) {
            binding.root.setPadding(0, 0, 0, 0)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            if (!DeviceFormFactor.isTv(this) &&
                requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        } else {
            binding.root.setPadding(
                latestSafeInsets.left,
                latestSafeInsets.top,
                latestSafeInsets.right,
                latestSafeInsets.bottom
            )
            controller.show(WindowInsetsCompat.Type.systemBars())
            if (!DeviceFormFactor.isTv(this) &&
                requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    private fun updateMiniPlayerBar() {
        val current = supportFragmentManager.findFragmentById(R.id.nav_host)
        val hiddenOnScreen = current is PlayerFragment ||
            current is MusicPlayerFragment ||
            current is LiveTvFragment ||
            current is LoginFragment
        val container = (application as JellyLiteApp).container
        val track = container.musicPlayer.nowPlaying.value
        val state = container.mpvEngine.state.value
        if (track == null || hiddenOnScreen) {
            binding.miniPlayer.root.visibility = View.GONE
            return
        }
        binding.miniPlayer.root.visibility = View.VISIBLE
        val artist = track.albumArtist ?: track.album
        binding.miniPlayer.tvMiniTitle.text = if (artist.isNullOrBlank()) {
            track.name.orEmpty()
        } else {
            "${track.name.orEmpty()} · $artist"
        }
        binding.miniPlayer.tvMiniState.setText(
            if (state.paused) R.string.mini_player_paused else R.string.mini_player_playing
        )
        binding.miniPlayer.btnMiniPlayPause.setImageResource(
            if (state.paused) R.drawable.ic_play else R.drawable.ic_pause
        )
        binding.miniPlayer.btnMiniPlayPause.contentDescription = getString(
            if (state.paused) R.string.music_player_play else R.string.music_player_pause
        )

        val serverUrl = container.authStore.currentSession()?.serverUrl
        val coverUrl = if (!serverUrl.isNullOrBlank()) {
            val albumId = track.albumId?.takeIf { it.isNotBlank() }
            val albumTag = track.albumPrimaryImageTag?.takeIf { it.isNotBlank() }
            val ownTag = track.imageTags?.get("Primary")?.takeIf { it.isNotBlank() }
            when {
                albumId != null && albumTag != null ->
                    ImageUrlBuilder.primary(serverUrl, albumId, albumTag, fillWidth = 120, quality = 75)
                ownTag != null ->
                    ImageUrlBuilder.primary(serverUrl, track.id, ownTag, fillWidth = 120, quality = 75)
                else -> null
            }
        } else {
            null
        }
        if (coverUrl != renderedMiniCoverUrl) {
            renderedMiniCoverUrl = coverUrl
            if (coverUrl.isNullOrBlank()) {
                binding.miniPlayer.ivMiniCover.setImageDrawable(null)
                binding.miniPlayer.ivMiniCover.visibility = View.GONE
                binding.miniPlayer.ivMiniNote.visibility = View.VISIBLE
            } else {
                binding.miniPlayer.ivMiniCover.visibility = View.VISIBLE
                binding.miniPlayer.ivMiniCover.load(coverUrl) {
                    listener(
                        onSuccess = { _, _ ->
                            binding.miniPlayer.ivMiniCover.visibility = View.VISIBLE
                            binding.miniPlayer.ivMiniNote.visibility = View.GONE
                        },
                        onError = { _, _ ->
                            binding.miniPlayer.ivMiniCover.visibility = View.GONE
                            binding.miniPlayer.ivMiniNote.visibility = View.VISIBLE
                        }
                    )
                }
            }
        }
        val pct = if (state.durationSec > 0.0) {
            ((state.positionSec / state.durationSec) * 100.0).toInt().coerceIn(0, 100)
        } else {
            0
        }
        updateMiniPlayerProgress(pct)
    }

    private fun updateMiniPlayerProgress(percent: Int) {
        if (binding.miniPlayer.root.visibility != View.VISIBLE) return
        val totalWidth = binding.miniPlayer.layoutMiniProgress.width
        if (totalWidth <= 0) {
            binding.miniPlayer.layoutMiniProgress.post {
                if (binding.miniPlayer.root.visibility == View.VISIBLE &&
                    binding.miniPlayer.layoutMiniProgress.width > 0
                ) {
                    val w = binding.miniPlayer.layoutMiniProgress.width
                    val lp = binding.miniPlayer.viewMiniProgressFill.layoutParams
                    lp.width = (w * percent.coerceIn(0, 100) / 100).coerceAtLeast(0)
                    binding.miniPlayer.viewMiniProgressFill.layoutParams = lp
                }
            }
            return
        }
        val lp = binding.miniPlayer.viewMiniProgressFill.layoutParams
        val targetWidth = (totalWidth * percent.coerceIn(0, 100) / 100).coerceAtLeast(0)
        if (lp.width != targetWidth) {
            lp.width = targetWidth
            binding.miniPlayer.viewMiniProgressFill.layoutParams = lp
        }
    }

    fun openGlobalSearch() {
        val current = supportFragmentManager.findFragmentById(R.id.nav_host)
        if (current is LoginFragment || current is PlayerFragment || current is LiveTvFragment) {
            return
        }
        GlobalSearchDialogFragment.show(supportFragmentManager)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isConfirmKey = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
        if (isConfirmKey) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                val focused = currentFocus
                if (focused != null && focused !is android.widget.EditText) {
                    pressedConfirmView = focused
                    com.jmgo.jellylite.ui.common.UiAnimations.onRemoteConfirmKeyDown(focused)
                }
            } else if (event.action == KeyEvent.ACTION_UP) {
                com.jmgo.jellylite.ui.common.UiAnimations.onRemoteConfirmKeyUp(pressedConfirmView)
                pressedConfirmView = null
            }
        }

        val current = supportFragmentManager.findFragmentById(R.id.nav_host)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val isSearchShortcut = code == KeyEvent.KEYCODE_SEARCH ||
                (code == KeyEvent.KEYCODE_K && event.isCtrlPressed)
            if (isSearchShortcut) {
                openGlobalSearch()
                return true
            }
        }
        if (current is KeyHandler && current.onKey(event)) {
            return true
        }

        val isDpadDir = code == KeyEvent.KEYCODE_DPAD_UP ||
            code == KeyEvent.KEYCODE_DPAD_DOWN ||
            code == KeyEvent.KEYCODE_DPAD_LEFT ||
            code == KeyEvent.KEYCODE_DPAD_RIGHT
        if (isDpadDir) {
            if (event.action == KeyEvent.ACTION_UP) {
                dpadRepeatThrottle.reset()
            } else if (event.action == KeyEvent.ACTION_DOWN &&
                event.repeatCount > 0 &&
                currentFocus !is android.widget.EditText
            ) {
                if (!dpadRepeatThrottle.shouldAccept(code)) {
                    return true
                }
            }
        }

        // 全局后台音乐媒体键与菜单键快捷控制（DESIGN §5 音乐播放）
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val container = (application as JellyLiteApp).container
            if (container.musicPlayer.nowPlaying.value != null &&
                current !is PlayerFragment &&
                current !is LiveTvFragment &&
                current !is LoginFragment
            ) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        container.musicPlayer.togglePause()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        container.appScope.launch { container.musicPlayer.next() }
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        container.appScope.launch { container.musicPlayer.prev() }
                        return true
                    }
                    KeyEvent.KEYCODE_MENU -> {
                        // 当前页面未消费 MENU 键且迷你音乐栏可见时，将焦点快捷切至迷你控制栏
                        if (binding.miniPlayer.root.visibility == View.VISIBLE) {
                            binding.miniPlayer.btnMiniPlayPause.requestFocus()
                            return true
                        }
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
