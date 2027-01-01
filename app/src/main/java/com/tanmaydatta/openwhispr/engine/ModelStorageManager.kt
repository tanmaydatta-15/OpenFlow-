package com.tanmaydatta.openwhispr.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

data class InstalledModelFile(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val formattedSize: String,
    val isVad: Boolean,
)

sealed class ModelStatus {
    data class Ready(
        val asrFile: File,
        val vadFile: File?,
        val totalBytes: Long,
        val formattedSize: String,
        val installedFiles: List<InstalledModelFile> = emptyList(),
    ) : ModelStatus()

    data class MissingModel(
        val expectedDirectory: String,
        val installedFiles: List<InstalledModelFile> = emptyList(),
    ) : ModelStatus()

    data class Error(val reason: String) : ModelStatus()
}

sealed class ImportResult {
    data class Success(val fileName: String, val formattedSize: String) : ImportResult()
    data class Failure(val reason: String) : ImportResult()
}

object ModelStorageManager {

    private const val TAG = "ModelStorageManager"
    const val MODELS_DIR_NAME = "models"
    const val DEFAULT_ASR_FILENAME = "tinyasr.tzf"
    const val DEFAULT_VAD_FILENAME = "silero_vad.onnx"
    private const val COPY_BUFFER_BYTES = 256 * 1024

    fun modelsDirectory(context: Context): File {
        val dir = File(context.applicationContext.filesDir, MODELS_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun listInstalledFiles(context: Context): List<InstalledModelFile> {
        val dir = modelsDirectory(context)
        return dir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.length() > 0L && isSupportedModelName(it.name) }
            .sortedBy { it.name.lowercase(Locale.US) }
            .map { file ->
                InstalledModelFile(
                    file = file,
                    name = file.name,
                    sizeBytes = file.length(),
                    formattedSize = formatMegabytes(file.length()),
                    isVad = file.name.endsWith(".onnx", ignoreCase = true),
                )
            }
    }

    suspend fun importModelFromUri(context: Context, uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val rawName = resolveDisplayName(appContext, uri)
            ?.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            ?.takeIf { it.isNotBlank() }
            ?: "imported_model.tzf"

        if (!isSupportedModelName(rawName)) {
            return@withContext ImportResult.Failure("Choose a .tzf, .onnx, or .bin TinyASR model file")
        }

        val dir = modelsDirectory(appContext)
        val destination = File(dir, rawName)
        val temp = File(dir, "$rawName.tmp")
        try {
            if (temp.exists()) temp.delete()
            val input = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext ImportResult.Failure("Unable to open selected file")
            input.use { stream ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    var read: Int
                    var total = 0L
                    while (stream.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        total += read
                    }
                    if (total == 0L) {
                        throw IOException("Selected file is empty")
                    }
                    output.fd.sync()
                }
            }
            if (destination.exists()) destination.delete()
            if (!temp.renameTo(destination)) {
                throw IOException("Could not save $rawName")
            }
            ImportResult.Success(
                fileName = destination.name,
                formattedSize = formatMegabytes(destination.length()),
            )
        } catch (e: Exception) {
            temp.delete()
            Log.e(TAG, "Model import failed", e)
            ImportResult.Failure(e.message ?: "Import failed")
        }
    }

    suspend fun deleteModelFile(context: Context, fileName: String): Boolean = withContext(Dispatchers.IO) {
        val dir = modelsDirectory(context)
        val target = File(dir, File(fileName).name)
        target.exists() && target.delete()
    }

    suspend fun ensureModelsPrepared(context: Context): ModelStatus = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val modelsDir = modelsDirectory(appContext)

        try {
            val bundledFiles = appContext.assets.list(MODELS_DIR_NAME).orEmpty()
            for (name in bundledFiles) {
                if (isSupportedModelName(name)) {
                    val dest = File(modelsDir, name)
                    val assetSize = queryAssetSize(appContext, "$MODELS_DIR_NAME/$name")
                    if (!dest.exists() || (assetSize > 0L && dest.length() != assetSize)) {
                        copyAssetAtomically(appContext, "$MODELS_DIR_NAME/$name", dest)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed scanning bundled TinyASR assets", e)
            return@withContext ModelStatus.Error(e.message ?: "Unable to prepare model assets")
        }

        val installed = listInstalledFiles(appContext)
        val asrFile = installed.firstOrNull { it.name == DEFAULT_ASR_FILENAME }?.file
            ?: installed.firstOrNull { it.name.endsWith(".tzf", ignoreCase = true) }?.file
            ?: installed.firstOrNull { it.name.endsWith(".bin", ignoreCase = true) }?.file

        if (asrFile == null) {
            return@withContext ModelStatus.MissingModel(modelsDir.absolutePath, installed)
        }

        val vadFile = installed.firstOrNull { it.name == DEFAULT_VAD_FILENAME }?.file
            ?: installed.firstOrNull { it.isVad }?.file

        val totalBytes = asrFile.length() + (vadFile?.length() ?: 0L)
        ModelStatus.Ready(
            asrFile = asrFile,
            vadFile = vadFile,
            totalBytes = totalBytes,
            formattedSize = formatMegabytes(totalBytes),
            installedFiles = installed,
        )
    }

    private fun isSupportedModelName(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower.endsWith(".tzf") || lower.endsWith(".onnx") || lower.endsWith(".bin")
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            } ?: uri.lastPathSegment
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    private fun copyAssetAtomically(context: Context, assetPath: String, destination: File) {
        val temp = File(destination.parentFile, "${destination.name}.tmp")
        if (temp.exists()) temp.delete()
        context.assets.open(assetPath).use { input ->
            FileOutputStream(temp).use { output ->
                val buf = ByteArray(COPY_BUFFER_BYTES)
                var read: Int
                while (input.read(buf).also { read = it } != -1) {
                    output.write(buf, 0, read)
                }
                output.fd.sync()
            }
        }
        if (destination.exists()) destination.delete()
        if (!temp.renameTo(destination)) {
            throw IOException("Atomic rename failed for ${destination.name}")
        }
        Log.i(TAG, "Extracted $assetPath (${formatMegabytes(destination.length())})")
    }

    private fun queryAssetSize(context: Context, assetPath: String): Long {
        return try {
            context.assets.openFd(assetPath).use { it.length }
        } catch (_: IOException) {
            -1L
        }
    }

    fun formatMegabytes(bytes: Long): String {
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }
}
