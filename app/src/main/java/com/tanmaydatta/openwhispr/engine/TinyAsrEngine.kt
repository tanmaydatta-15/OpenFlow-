package com.tanmaydatta.openwhispr.engine

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed class TranscriptionResult {
    data class Success(val text: String, val elapsedMs: Long) : TranscriptionResult()
    data object Empty : TranscriptionResult()
    data object ModelMissing : TranscriptionResult()
    data object EngineNotLinked : TranscriptionResult()
    data class Error(val message: String) : TranscriptionResult()
}

class TinyAsrEngine private constructor() {

    private val lifecycleMutex = Mutex()

    @Volatile
    private var nativeHandle: Long = 0L

    @Volatile
    private var loadedAsrPath: String? = null

    external fun initModel(modelPath: String, vadPath: String): Long
    external fun transcribePcm(
        handle: Long,
        pcmData: FloatArray,
        language: String,
        contextHint: String,
    ): String
    external fun releaseModel(handle: Long)
    external fun isNativeEngineLinked(): Boolean

    fun isLibraryLoaded(): Boolean = nativeLibraryLoaded

    fun isTinyAsrLinked(): Boolean {
        if (!nativeLibraryLoaded) return false
        return try {
            isNativeEngineLinked()
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "TinyASR native symbol check failed", e)
            false
        }
    }

    suspend fun ensureInitialized(
        context: Context,
        forceReload: Boolean = false,
    ): ModelStatus = lifecycleMutex.withLock {
        val status = ModelStorageManager.ensureModelsPrepared(context)
        if (status !is ModelStatus.Ready) {
            if (nativeHandle != 0L && nativeLibraryLoaded) {
                withContext(Dispatchers.IO) { releaseModel(nativeHandle) }
                nativeHandle = 0L
                loadedAsrPath = null
            }
            return@withLock status
        }

        val targetPath = status.asrFile.absolutePath
        if (!forceReload && nativeHandle != 0L && loadedAsrPath == targetPath) {
            return@withLock status
        }

        if (!nativeLibraryLoaded) {
            return@withLock ModelStatus.Error("Native JNI library libopenwhispr_tinyasr.so not loaded")
        }

        return@withLock withContext(Dispatchers.IO) {
            if (nativeHandle != 0L) {
                releaseModel(nativeHandle)
                nativeHandle = 0L
                loadedAsrPath = null
            }

            val vadPath = status.vadFile?.absolutePath ?: ""
            val handle = initModel(targetPath, vadPath)
            if (handle == 0L) {
                Log.e(TAG, "initModel returned 0 for $targetPath")
                ModelStatus.Error("Failed to initialize TinyASR model pack")
            } else {
                nativeHandle = handle
                loadedAsrPath = targetPath
                status
            }
        }
    }

    suspend fun transcribe(
        context: Context,
        pcmData: FloatArray,
        language: OpenWhisprLanguage,
        contextTerms: List<String> = emptyList(),
    ): TranscriptionResult {
        if (pcmData.isEmpty()) {
            return TranscriptionResult.Empty
        }

        val status = ensureInitialized(context)
        if (status is ModelStatus.MissingModel) {
            return TranscriptionResult.ModelMissing
        }
        if (status is ModelStatus.Error) {
            return TranscriptionResult.Error(status.reason)
        }
        if (!isTinyAsrLinked()) {
            return TranscriptionResult.EngineNotLinked
        }

        val contextHint = contextTerms.joinToString(", ")
        return lifecycleMutex.withLock {
            val handle = nativeHandle
            if (handle == 0L) {
                return@withLock TranscriptionResult.Error("TinyASR engine handle is unavailable")
            }
            withContext(Dispatchers.IO) {
                val startNs = System.nanoTime()
                try {
                    val raw = transcribePcm(handle, pcmData, language.code, contextHint).trim()
                    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                    if (raw.isEmpty()) {
                        TranscriptionResult.Empty
                    } else {
                        TranscriptionResult.Success(text = raw, elapsedMs = elapsedMs)
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "transcribePcm threw exception", t)
                    TranscriptionResult.Error(t.message ?: "TinyASR inference failed")
                }
            }
        }
    }

    suspend fun release() = lifecycleMutex.withLock {
        val handle = nativeHandle
        nativeHandle = 0L
        loadedAsrPath = null
        if (handle != 0L && nativeLibraryLoaded) {
            withContext(Dispatchers.IO) {
                releaseModel(handle)
            }
        }
    }

    companion object {
        private const val TAG = "TinyAsrEngine"
        private const val LIB_NAME = "openwhispr_tinyasr"

        @Volatile
        private var nativeLibraryLoaded: Boolean = false

        init {
            nativeLibraryLoaded = try {
                System.loadLibrary(LIB_NAME)
                true
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Unable to load native library $LIB_NAME", e)
                false
            }
        }

        val shared: TinyAsrEngine by lazy { TinyAsrEngine() }
    }
}
