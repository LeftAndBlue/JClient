package com.jmgo.jellylite.ui

import android.os.Bundle
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import com.jmgo.jellylite.JellyLiteApp
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.ActivityMainBinding
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.login.LoginFragment
import com.jmgo.jellylite.ui.update.UpdateUiController

/**
 * 单 Activity 主容器（DESIGN §1.2 & §5 & §7）。
 * 负责承载 Fragment 栈、底部音乐迷你栏、遥控器按键分发与内置更新调度。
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
            Navigator.replaceRoot(supportFragmentManager, LoginFragment())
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
