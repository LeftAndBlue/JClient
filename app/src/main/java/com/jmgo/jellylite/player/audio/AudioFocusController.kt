package com.jmgo.jellylite.player.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * 媒体播放音频焦点控制器（minSdk=26）：
 * 在来电、语音助手或其他媒体应用抢占焦点时自动暂停，短暂中断结束后按需恢复播放。
 */
class AudioFocusController(
    context: Context,
    private val contentType: Int = AudioAttributes.CONTENT_TYPE_MOVIE,
    private val onPauseRequested: () -> Unit,
    private val onResumeRequested: () -> Unit
) {

    private val audioManager: AudioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Volatile
    private var hasFocus: Boolean = false

    @Volatile
    private var resumeOnFocusGain: Boolean = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                resumeOnFocusGain = false
                onPauseRequested()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                resumeOnFocusGain = hasFocus
                onPauseRequested()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    onResumeRequested()
                }
            }
        }
    }

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(contentType)
                .build()
        )
        .setAcceptsDelayedFocusGain(false)
        .setOnAudioFocusChangeListener(focusListener)
        .build()

    fun requestFocus(): Boolean {
        val result = runCatching {
            audioManager.requestAudioFocus(focusRequest)
        }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        hasFocus = (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        if (hasFocus) {
            resumeOnFocusGain = false
        }
        return hasFocus
    }

    fun abandonFocus() {
        hasFocus = false
        resumeOnFocusGain = false
        try {
            audioManager.abandonAudioFocusRequest(focusRequest)
        } catch (_: Throwable) {
            // 忽略系统音频服务异常
        }
    }
}
