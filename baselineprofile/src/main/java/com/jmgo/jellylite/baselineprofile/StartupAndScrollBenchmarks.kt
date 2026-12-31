package com.jmgo.jellylite.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 冷启动与首页滚动掉帧率（FrameTimingMetric P99）验收基准测试：
 * 验证启用 Baseline Profile 后冷启动与 D-Pad 连续滚动帧耗时稳定达标。
 */
@RunWith(AndroidJUnit4::class)
class StartupAndScrollBenchmarks {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun startupColdWithBaselineProfile() = benchmarkRule.measureRepeated(
        packageName = PACKAGE_NAME,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.COLD,
        iterations = 5
    ) {
        pressHome()
        startActivityAndWait()
    }

    @Test
    fun homeDpadScrollFrameTiming() = benchmarkRule.measureRepeated(
        packageName = PACKAGE_NAME,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.WARM,
        iterations = 5
    ) {
        startActivityAndWait()
        device.waitForIdle()
        repeat(6) {
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
            device.waitForIdle()
        }
        repeat(4) {
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
            device.waitForIdle()
        }
        repeat(4) {
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_UP)
            device.waitForIdle()
        }
    }

    companion object {
        private const val PACKAGE_NAME = "com.jmgo.jellylite"
    }
}
