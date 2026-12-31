package com.jmgo.jellylite.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * JellyLite TV Baseline Profile 热点路径采集脚本：
 * 覆盖冷启动、首页横向货架遥控器滚动、海报墙切换、详情页跳转与返回保活视图路径。
 *
 * 在已连接 TV/投影仪/模拟器上执行：
 * `./gradlew :app:generateBaselineProfile`
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generateCriticalUserJourneys() {
        rule.collect(
            packageName = PACKAGE_NAME,
            includeInStartupProfile = true
        ) {
            pressHome()
            startActivityAndWait()
            device.waitForIdle()

            // 模拟遥控器在首页顶栏与横向货架间快速切焦与滚动，预热 DpadRecyclerView / Coil / LiquidGlass 路径
            repeat(4) {
                device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
                device.waitForIdle()
            }
            repeat(5) {
                device.pressKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
                device.waitForIdle()
            }
            repeat(3) {
                device.pressKeyCode(KeyEvent.KEYCODE_DPAD_LEFT)
                device.waitForIdle()
            }
            // 进入详情/子页面再返回验证 add/hide 视图保活路径
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_CENTER)
            device.waitForIdle()
            device.pressBack()
            device.waitForIdle()
        }
    }

    companion object {
        private const val PACKAGE_NAME = "com.jmgo.jellylite"
    }
}
