package com.tanmaydatta.openwhispr.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.math.sqrt

class AudioRecorderManager(
    private val context: Context,
    private val scope: CoroutineScope,
) {

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private val recordingFlag = AtomicBoolean(false)
    private var recordJob: Job? = null

    val isRecording: Boolean
        get() = recordingFlag.get()

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun startRecording(
        autoStopOnSilence: Boolean,
        silenceAutoStopMs: Long = DEFAULT_SILENCE_AUTO_STOP_MS,
        onChunkReady: (pcmData: FloatArray, isFinalChunk: Boolean) -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        if (!hasRecordPermission()) {
            onError("Microphone permission not granted")
            return false
        }
        if (!recordingFlag.compareAndSet(false, true)) {
            return false
        }

        val clampedSilenceMs = silenceAutoStopMs.coerceIn(500L, 3_000L)
        _amplitude.value = 0f
        _elapsedMs.value = 0L

        recordJob = scope.launch(Dispatchers.IO) {
            var recorder: AudioRecord? = null
            try {
                val minBufBytes = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE_HZ,
                    CHANNEL_CONFIG,
                    AUDIO_ENCODING,
                )
                if (minBufBytes == AudioRecord.ERROR || minBufBytes == AudioRecord.ERROR_BAD_VALUE) {
                    throw IllegalStateException("AudioRecord does not support 16 kHz mono PCM")
                }

                val bufferSizeBytes = maxOf(minBufBytes * 2, READ_FRAME_SAMPLES * 2 * 4)
                recorder = createAudioRecord(bufferSizeBytes)
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("Failed to initialize AudioRecord")
                }

                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("AudioRecord failed to start recording")
                }

                val readBuffer = ShortArray(READ_FRAME_SAMPLES)
                var pcmAccum = FloatArray(MAX_WINDOW_SAMPLES)
                var accumOffset = 0

                val sessionStartMs = System.currentTimeMillis()
                var speechDetected = false
                var lastSpeechMs = sessionStartMs
                var smoothedRms = 0f

                while (isActive && recordingFlag.get()) {
                    val readCount = recorder.read(readBuffer, 0, readBuffer.size)
                    if (readCount < 0) {
                        Log.w(TAG, "AudioRecord.read error code=$readCount")
                        break
                    }
                    if (readCount == 0) continue

                    var sumSquares = 0.0
                    var srcIdx = 0
                    while (srcIdx < readCount) {
                        val remaining = MAX_WINDOW_SAMPLES - accumOffset
                        val copyCount = min(readCount - srcIdx, remaining)
                        for (i in 0 until copyCount) {
                            val normalized = (readBuffer[srcIdx + i] / 32768.0f).coerceIn(-1.0f, 1.0f)
                            pcmAccum[accumOffset + i] = normalized
                            sumSquares += normalized * normalized
                        }
                        accumOffset += copyCount
                        srcIdx += copyCount

                        if (accumOffset >= MAX_WINDOW_SAMPLES) {
                            val chunk = pcmAccum.copyOf(accumOffset)
                            pcmAccum = FloatArray(MAX_WINDOW_SAMPLES)
                            accumOffset = 0
                            withContext(Dispatchers.Main.immediate) {
                                onChunkReady(chunk, false)
                            }
                        }
                    }

                    val frameRms = sqrt(sumSquares / readCount.toDouble()).toFloat()
                    val visualLevel = (frameRms * 5.6f).coerceIn(0f, 1f)
                    smoothedRms = smoothedRms * 0.62f + visualLevel * 0.38f
                    _amplitude.value = smoothedRms

                    val nowMs = System.currentTimeMillis()
                    _elapsedMs.value = nowMs - sessionStartMs

                    if (frameRms >= VOICE_ACTIVITY_RMS_THRESHOLD) {
                        speechDetected = true
                        lastSpeechMs = nowMs
                    }

                    if (autoStopOnSilence) {
                        val silenceElapsed = nowMs - lastSpeechMs
                        val totalElapsed = nowMs - sessionStartMs
                        val stopAfterSpeech = speechDetected && silenceElapsed >= clampedSilenceMs
                        val stopNoSpeech = !speechDetected && totalElapsed >= INITIAL_NO_SPEECH_TIMEOUT_MS
                        if (stopAfterSpeech || stopNoSpeech) {
                            recordingFlag.set(false)
                            break
                        }
                    }
                }

                val finalChunk = if (accumOffset >= MIN_TRANSCRIBABLE_SAMPLES) {
                    pcmAccum.copyOf(accumOffset)
                } else {
                    FloatArray(0)
                }
                withContext(Dispatchers.Main.immediate) {
                    onChunkReady(finalChunk, true)
                }
            } catch (_: CancellationException) {
                // Clean cancellation when IME closes or switches
            } catch (e: Exception) {
                Log.e(TAG, "Audio capture error", e)
                withContext(Dispatchers.Main.immediate) {
                    onError(e.message ?: "Microphone capture error")
                }
            } finally {
                recordingFlag.set(false)
                _amplitude.value = 0f
                try {
                    recorder?.let { rec ->
                        if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            rec.stop()
                        }
                        rec.release()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error releasing AudioRecord", e)
                }
            }
        }
        return true
    }

    fun stopRecording() {
        recordingFlag.set(false)
    }

    fun cancelImmediately() {
        recordingFlag.set(false)
        recordJob?.cancel()
        recordJob = null
        _amplitude.value = 0f
        _elapsedMs.value = 0L
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferSizeBytes: Int): AudioRecord {
        val primary = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE_HZ,
            CHANNEL_CONFIG,
            AUDIO_ENCODING,
            bufferSizeBytes,
        )
        if (primary.state == AudioRecord.STATE_INITIALIZED) {
            return primary
        }
        primary.release()
        return AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE_HZ,
            CHANNEL_CONFIG,
            AUDIO_ENCODING,
            bufferSizeBytes,
        )
    }

    companion object {
        private const val TAG = "AudioRecorderManager"
        const val SAMPLE_RATE_HZ = 16_000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val READ_FRAME_SAMPLES = 640
        const val MAX_WINDOW_SECONDS = 29
        const val MAX_WINDOW_SAMPLES = SAMPLE_RATE_HZ * MAX_WINDOW_SECONDS
        private const val MIN_TRANSCRIBABLE_SAMPLES = SAMPLE_RATE_HZ * 18 / 100
        const val DEFAULT_SILENCE_AUTO_STOP_MS = 1_500L
        private const val INITIAL_NO_SPEECH_TIMEOUT_MS = 6_000L
        private const val VOICE_ACTIVITY_RMS_THRESHOLD = 0.017f
    }
}
