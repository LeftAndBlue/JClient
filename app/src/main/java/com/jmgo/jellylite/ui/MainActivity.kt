package com.jmgo.jellylite.ui

import android.os.Bundle
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.ActivityMainBinding
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.login.LoginFragment

/**
 * 单 Activity 主容器（DESIGN §1.2 & §5）。
 * 负责承载 Fragment 栈、底部音乐迷你栏与遥控器全局按键分发。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (savedInstanceState == null) {
            Navigator.replaceRoot(supportFragmentManager, LoginFragment())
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
