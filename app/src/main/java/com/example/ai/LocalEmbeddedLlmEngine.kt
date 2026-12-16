package com.example.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class LocalModelStatus(
    val hasModelFile: Boolean = false,
    val modelSizeBytes: Long = 0L,
    val isLoaded: Boolean = false,
    val isImporting: Boolean = false,
    val importProgress: Float = 0f,
    val statusNote: String = ""
)

class LocalEmbeddedLlmEngine private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val modelsDir = File(appContext.filesDir, "models")
    private val modelFile = File(modelsDir, MODEL_FILENAME)

    private val engineMutex = Mutex()
    private var llmInference: LlmInference? = null

    private val _status = MutableStateFlow(readDiskStatus())
    val status: StateFlow<LocalModelStatus> = _status.asStateFlow()

    fun hasModelFile(): Boolean = modelFile.exists() && modelFile.length() > 1024L

    private fun readDiskStatus(
        isLoaded: Boolean = llmInference != null,
        isImporting: Boolean = false,
        importProgress: Float = 0f,
        note: String = ""
    ): LocalModelStatus {
        val exists = hasModelFile()
        val size = if (exists) modelFile.length() else 0L
        return LocalModelStatus(
            hasModelFile = exists,
            modelSizeBytes = size,
            isLoaded = exists && isLoaded,
            isImporting = isImporting,
            importProgress = importProgress,
            statusNote = note
        )
    }

    suspend fun importModelFromUri(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        try {
            unloadModel()
            if (!modelsDir.exists()) modelsDir.mkdirs()

            val totalBytes = queryFileSize(uri)
            val tempFile = File(modelsDir, "$MODEL_FILENAME.tmp")
            if (tempFile.exists()) tempFile.delete()

            _status.value = readDiskStatus(
                isLoaded = false,
                isImporting = true,
                importProgress = 0f,
                note = "Importing Gemma model..."
            )

            var copiedBytes = 0L
            val input = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Cannot open selected model file"))

            input.use { stream ->
                FileOutputStream(tempFile).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        copiedBytes += read
                        val progress = if (totalBytes > 0L) {
                            (copiedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 0.99f)
                        } else {
                            0.5f
                        }
                        _status.value = _status.value.copy(
                            isImporting = true,
                            importProgress = progress
                        )
                    }
                    out.flush()
                }
            }

            if (copiedBytes < 1024L) {
                tempFile.delete()
                _status.value = readDiskStatus(note = "Selected file is too small to be a Gemma model.")
                return@withContext Result.failure(IllegalArgumentException("Invalid model file"))
            }

            if (modelFile.exists()) modelFile.delete()
            if (!tempFile.renameTo(modelFile)) {
                tempFile.copyTo(modelFile, overwrite = true)
                tempFile.delete()
            }

            _status.value = readDiskStatus(
                isLoaded = false,
                isImporting = false,
                importProgress = 1f,
                note = "Imported (${formatSizeMb(modelFile.length())}) • Ready Offline"
            )
            Result.success(modelFile.length())
        } catch (e: Exception) {
            _status.value = readDiskStatus(
                isLoaded = false,
                isImporting = false,
                importProgress = 0f,
                note = "Import failed: ${e.localizedMessage ?: "unknown error"}"
            )
            Result.failure(e)
        }
    }

    suspend fun deleteModel(): Boolean = withContext(Dispatchers.IO) {
        unloadModel()
        val deleted = if (modelFile.exists()) modelFile.delete() else true
        _status.value = readDiskStatus(isLoaded = false, note = if (deleted) "Model file deleted." else "")
        deleted
    }

    suspend fun unloadModel() {
        engineMutex.withLock {
            try {
                llmInference?.close()
            } catch (_: Exception) {
            } finally {
                llmInference = null
                _status.value = readDiskStatus(isLoaded = false)
            }
        }
    }

    suspend fun generateJsonReply(
        systemPrompt: String,
        userMessage: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!hasModelFile()) {
            return@withContext Result.failure(IllegalStateException("No offline Gemma model imported"))
        }

        engineMutex.withLock {
            try {
                val engine = llmInference ?: createEngine().also {
                    llmInference = it
                    _status.value = readDiskStatus(isLoaded = true, note = "Model Loaded • Ready Offline")
                }

                // Format prompt using Gemma instruction turn markers for deterministic JSON output
                val prompt = buildString {
                    append("<start_of_turn>user\n")
                    append(systemPrompt)
                    append("\n\nUser Command: ")
                    append(userMessage)
                    append("\nRespond ONLY with the valid JSON object.<end_of_turn>\n")
                    append("<start_of_turn>model\n")
                }

                val sessionOptions = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                    .setTopK(40)
                    .setTemperature(0.35f)
                    .build()

                val response = LlmInferenceSession.createFromOptions(engine, sessionOptions).use { session ->
                    session.addQueryChunk(prompt)
                    session.generateResponse().orEmpty().trim()
                }
                if (response.isBlank()) {
                    Result.failure(IllegalStateException("Gemma returned an empty response"))
                } else {
                    Result.success(response)
                }
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    private fun createEngine(): LlmInference {
        val options = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(modelFile.absolutePath)
            .setMaxTokens(1024)
            .setMaxTopK(40)
            .build()
        return LlmInference.createFromOptions(appContext, options)
    }

    private fun queryFileSize(uri: Uri): Long {
        return try {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && c.moveToFirst()) c.getLong(idx) else -1L
            } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    companion object {
        private const val MODEL_FILENAME = "bm_offline_model.task"

        @Volatile
        private var instance: LocalEmbeddedLlmEngine? = null

        fun getInstance(context: Context): LocalEmbeddedLlmEngine {
            return instance ?: synchronized(this) {
                instance ?: LocalEmbeddedLlmEngine(context.applicationContext).also { instance = it }
            }
        }

        fun formatSizeMb(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            return if (gb >= 1.0) {
                String.format(java.util.Locale.US, "%.2f GB", gb)
            } else {
                val mb = bytes / (1024.0 * 1024.0)
                String.format(java.util.Locale.US, "%.0f MB", mb)
            }
        }
    }
}
