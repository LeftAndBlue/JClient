package com.jmgo.jellylite.ui

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jmgo.jellylite.JellyLiteApp
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.ActivityMainBinding
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.home.HomeFragment
import com.jmgo.jellylite.ui.livetv.LiveTvFragment
import com.jmgo.jellylite.ui.login.LoginFragment
import com.jmgo.jellylite.ui.music.MusicPlayerFragment
import com.jmgo.jellylite.ui.player.PlayerFragment
import com.jmgo.jellylite.ui.update.UpdateUiController
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 单 Activity 主容器（DESIGN §1.2, §2 Auth, §5, §7）。
 * 冷启动检测本地加密会话，有效直进首页，否则进登录页；并调度静默检查更新与底部迷你音乐栏。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    lateinit var updateUi: UpdateUiController
        private set

    private val fragmentLifecycleCallbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentResumed(fm: FragmentManager, f: Fragment) {
            if (f.id == R.id.nav_host) {
                updateMiniPlayerBar()
            }
        }
    }

    private val backStackListener = FragmentManager.OnBackStackChangedListener {
        updateMiniPlayerBar()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val container = (application as JellyLiteApp).container
        updateUi = UpdateUiController(
            activity = this,
            checker = container.updateChecker,
            downloader = container.apkDownloader,
            installer = container.apkInstaller,
            prefs = container.updatePreferences
        )

        binding.miniPlayer.root.setOnClickListener {
            val current = supportFragmentManager.findFragmentById(R.id.nav_host)
            if (current !is MusicPlayerFragment) {
                Navigator.push(supportFragmentManager, MusicPlayerFragment())
            }
        }

        supportFragmentManager.registerFragmentLifecycleCallbacks(fragmentLifecycleCallbacks, false)
        supportFragmentManager.addOnBackStackChangedListener(backStackListener)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    container.musicPlayer.nowPlaying,
                    container.mpvEngine.state
                ) { track, state -> track to state }
                    .collect { updateMiniPlayerBar() }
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

    override fun onDestroy() {
        supportFragmentManager.unregisterFragmentLifecycleCallbacks(fragmentLifecycleCallbacks)
        supportFragmentManager.removeOnBackStackChangedListener(backStackListener)
        super.onDestroy()
    }

    private fun updateMiniPlayerBar() {
        val current = supportFragmentManager.findFragmentById(R.id.nav_host)
        val hiddenOnScreen = current is PlayerFragment ||
            current is MusicPlayerFragment ||
            current is LiveTvFragment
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
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val current = supportFragmentManager.findFragmentById(R.id.nav_host)
        if (current is KeyHandler && current.onKey(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
