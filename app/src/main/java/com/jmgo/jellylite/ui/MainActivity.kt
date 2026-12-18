package com.jmgo.jellylite.ui

import android.os.Bundle
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.jmgo.jellylite.JellyLiteApp
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.ActivityMainBinding
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.home.HomeFragment
import com.jmgo.jellylite.ui.login.LoginFragment
import com.jmgo.jellylite.ui.update.UpdateUiController
import kotlinx.coroutines.launch

/**
 * 单 Activity 主容器（DESIGN §1.2, §2 Auth, §5, §7）。
 * 冷启动检测本地加密会话，有效直进首页，否则进登录页；并调度静默检查更新。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    lateinit var updateUi: UpdateUiController
        private set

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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val current = supportFragmentManager.findFragmentById(R.id.nav_host)
        if (current is KeyHandler && current.onKey(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
