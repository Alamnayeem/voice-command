package com.offlinevoicecommander.voice

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.offlinevoicecommander.utils.AppPreferences

/**
 * Provides lightweight offline acoustic beeps and haptic feedback for mic state transitions
 * and command completion without interrupting Speech Recognition.
 */
class VoiceFeedbackHelper(
    context: Context,
    private val preferences: AppPreferences
) {
    private val toneGenerator: ToneGenerator? = runCatching {
        ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
    }.getOrNull()

    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    fun onMicStarted() {
        if (!preferences.isFeedbackSoundEnabled) return
        playTone(ToneGenerator.TONE_PROP_BEEP, 90)
        vibrateMs(25L)
    }

    fun onWakeWordDetected() {
        if (!preferences.isFeedbackSoundEnabled) return
        playTone(ToneGenerator.TONE_PROP_BEEP2, 130)
        vibrateMs(45L)
    }

    fun onCommandSuccess() {
        if (!preferences.isFeedbackSoundEnabled) return
        playTone(ToneGenerator.TONE_PROP_ACK, 100)
        vibrateMs(20L)
    }

    fun onCommandFailed() {
        if (!preferences.isFeedbackSoundEnabled) return
        playTone(ToneGenerator.TONE_PROP_NACK, 110)
        vibrateMs(35L)
    }

    private fun playTone(toneType: Int, durationMs: Int) {
        runCatching {
            toneGenerator?.startTone(toneType, durationMs)
        }
    }

    private fun vibrateMs(durationMs: Long) {
        runCatching {
            val vib = vibrator ?: return
            if (!vib.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs)
            }
        }
    }

    fun release() {
        runCatching { toneGenerator?.release() }
    }
}
