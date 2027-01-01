package com.tanmaydatta.openwhispr.feedback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Lightweight, 100% offline haptic & synthesized soft-click sound feedback manager.
 * Adjusts pitch and attack softness dynamically with zero bundled audio files.
 */
class KeyFeedbackManager(
    private val scope: CoroutineScope,
) {
    private var cachedSoftness: Int = -1
    private var cachedClickPcm: ShortArray = ShortArray(0)
    private var cachedSpecialPcm: ShortArray = ShortArray(0)

    fun performTap(
        view: View,
        hapticsEnabled: Boolean,
        soundsEnabled: Boolean,
        soundSoftnessPercent: Int,
        isSpecialKey: Boolean = false,
    ) {
        if (hapticsEnabled) {
            val constant = if (isSpecialKey) {
                HapticFeedbackConstants.VIRTUAL_KEY
            } else {
                HapticFeedbackConstants.KEYBOARD_TAP
            }
            view.performHapticFeedback(constant)
        }
        if (soundsEnabled) {
            playSoftClick(soundSoftnessPercent, isSpecialKey)
        }
    }

    fun performCursorTick(view: View, hapticsEnabled: Boolean) {
        if (hapticsEnabled) {
            view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
        }
    }

    fun previewSound(soundSoftnessPercent: Int) {
        playSoftClick(soundSoftnessPercent, isSpecialKey = false)
    }

    private fun playSoftClick(softnessPercent: Int, isSpecialKey: Boolean) {
        val clamped = softnessPercent.coerceIn(0, 100)
        scope.launch(Dispatchers.IO) {
            try {
                if (cachedSoftness != clamped || cachedClickPcm.isEmpty()) {
                    cachedSoftness = clamped
                    // Higher softness -> lower frequency & gentler decay envelope
                    val baseFreq = 1350.0 - (clamped * 8.5)
                    val specialFreq = baseFreq * 0.78
                    val durationMs = 11 + (clamped / 16)
                    val gain = 0.24 - (clamped * 0.0010)
                    cachedClickPcm = synthesizeClick(baseFreq, durationMs, gain)
                    cachedSpecialPcm = synthesizeClick(specialFreq, durationMs + 3, gain * 1.1)
                }

                val samples = if (isSpecialKey) cachedSpecialPcm else cachedClickPcm
                val byteCount = samples.size * 2
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE_HZ)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(byteCount)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep((samples.size * 1000L / SAMPLE_RATE_HZ) + 18L)
                track.stop()
                track.release()
            } catch (e: Exception) {
                Log.w(TAG, "Key click synthesis skipped: ${e.message}")
            }
        }
    }

    private fun synthesizeClick(freqHz: Double, durationMs: Int, gain: Double): ShortArray {
        val count = (SAMPLE_RATE_HZ * durationMs / 1000).coerceAtLeast(160)
        val buffer = ShortArray(count)
        val attackSamples = (count * 0.14).coerceAtLeast(6.0)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val envAttack = if (i < attackSamples) i / attackSamples else 1.0
            val envDecay = exp(-6.5 * (i.toDouble() / count))
            val wave = sin(2.0 * PI * freqHz * t) * 0.78 + sin(2.0 * PI * (freqHz * 0.52) * t) * 0.22
            val sample = (wave * envAttack * envDecay * gain * Short.MAX_VALUE).toInt()
            buffer[i] = sample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return buffer
    }

    companion object {
        private const val TAG = "KeyFeedbackManager"
        private const val SAMPLE_RATE_HZ = 24_000
    }
}
