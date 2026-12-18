package com.jmgo.jellylite.ui.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 移动端 / 触屏视频手势控制器：
 * - 单击：切换控制栏（面板打开时先关闭面板；锁屏时仅呼出解锁按钮）
 * - 双击：左 30% 快退、右 30% 快进、中间 40% 暂停/继续
 * - 长按：临时 2.0x 倍速播放，松手恢复原倍速
 * - 左半屏上下滑动：调节亮度；右半屏上下滑动：调节音量
 * - 横向滑动：精确拖拽进度并联动 Trickplay 缩略图预览
 */
class PlayerTouchGestureController(
    private val context: Context,
    private val activityProvider: () -> Activity?,
    private val isLocked: () -> Boolean,
    private val isPanelOpen: () -> Boolean,
    private val onSingleTap: () -> Unit,
    private val onDoubleTapCenter: () -> Unit,
    private val onDoubleTapSeek: (direction: Int) -> Unit,
    private val onLongPressSpeedStart: () -> Unit,
    private val onLongPressSpeedEnd: () -> Unit,
    private val currentPositionMs: () -> Long,
    private val totalDurationMs: () -> Long,
    private val onSwipeSeekUpdate: (targetMs: Long, deltaMs: Long) -> Unit,
    private val onSwipeSeekCommit: (targetMs: Long) -> Unit,
    private val onShowStatusPill: (text: String) -> Unit,
    private val onHideStatusPill: () -> Unit
) : View.OnTouchListener {

    private enum class DragMode { NONE, SEEK, BRIGHTNESS, VOLUME }

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private var dragMode = DragMode.NONE
    private var downX = 0f
    private var downY = 0f
    private var startBrightness = 0.5f
    private var startVolume = 0
    private var maxVolume = 15
    private var startSeekMs = 0L
    private var lastSwipeSeekMs = 0L
    private var isLongPressBoosting = false

    private val detector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTap()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isLocked() || isPanelOpen()) return true
                val width = lastViewWidth.coerceAtLeast(1)
                val ratio = e.x / width.toFloat()
                when {
                    ratio < 0.30f -> onDoubleTapSeek(-1)
                    ratio > 0.70f -> onDoubleTapSeek(1)
                    else -> onDoubleTapCenter()
                }
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (isLocked() || isPanelOpen() || dragMode != DragMode.NONE) return
                isLongPressBoosting = true
                onLongPressSpeedStart()
            }
        }
    )

    private var lastViewWidth = 1
    private var lastViewHeight = 1

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        lastViewWidth = v.width.coerceAtLeast(1)
        lastViewHeight = v.height.coerceAtLeast(1)
        detector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragMode = DragMode.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                if (isLocked() || isPanelOpen() || isLongPressBoosting) return true
                val dx = event.x - downX
                val dy = event.y - downY
                if (dragMode == DragMode.NONE) {
                    if (abs(dx) < touchSlop && abs(dy) < touchSlop) return true
                    // 忽略屏幕最顶部/底部 8% 边缘（留给系统手势与通知栏）
                    val edgeMargin = lastViewHeight * 0.08f
                    if (downY < edgeMargin || downY > lastViewHeight - edgeMargin) return true

                    dragMode = if (abs(dx) > abs(dy) * 1.15f) {
                        startSeekMs = currentPositionMs()
                        lastSwipeSeekMs = startSeekMs
                        DragMode.SEEK
                    } else if (downX < lastViewWidth * 0.5f) {
                        val currentLp = activityProvider()?.window?.attributes?.screenBrightness ?: -1f
                        startBrightness = if (currentLp in 0f..1f) currentLp else 0.5f
                        DragMode.BRIGHTNESS
                    } else {
                        maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        DragMode.VOLUME
                    }
                }
                when (dragMode) {
                    DragMode.SEEK -> {
                        val durMs = totalDurationMs()
                        // 横向划过整个屏幕宽度对应 ±90 秒（长片按比例最多 ±120 秒）
                        val spanMs = if (durMs > 3_600_000L) 120_000L else 90_000L
                        val deltaMs = ((dx / lastViewWidth.toFloat()) * spanMs).toLong()
                        val targetMs = (startSeekMs + deltaMs).let {
                            if (durMs > 0L) it.coerceIn(0L, durMs) else it.coerceAtLeast(0L)
                        }
                        lastSwipeSeekMs = targetMs
                        onSwipeSeekUpdate(targetMs, targetMs - startSeekMs)
                    }
                    DragMode.BRIGHTNESS -> {
                        val deltaRatio = (-dy) / (lastViewHeight * 0.65f)
                        val next = (startBrightness + deltaRatio).coerceIn(0.02f, 1.0f)
                        activityProvider()?.window?.let { win ->
                            val lp = win.attributes
                            lp.screenBrightness = next
                            win.attributes = lp
                        }
                        onShowStatusPill("亮度 ${(next * 100f).roundToInt()}%")
                    }
                    DragMode.VOLUME -> {
                        val deltaSteps = ((-dy) / (lastViewHeight * 0.65f)) * maxVolume
                        val nextVol = (startVolume + deltaSteps).roundToInt().coerceIn(0, maxVolume)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                        val pct = ((nextVol * 100f) / maxVolume.toFloat()).roundToInt()
                        onShowStatusPill("音量 $pct%")
                    }
                    DragMode.NONE -> Unit
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isLongPressBoosting) {
                    isLongPressBoosting = false
                    onLongPressSpeedEnd()
                }
                if (dragMode == DragMode.SEEK) {
                    onSwipeSeekCommit(lastSwipeSeekMs)
                } else if (dragMode == DragMode.BRIGHTNESS || dragMode == DragMode.VOLUME) {
                    onHideStatusPill()
                }
                dragMode = DragMode.NONE
            }
        }
        return true
    }
}
