package com.example.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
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
    private val legacyTaskModelFile = File(modelsDir, LEGACY_TASK_FILENAME)

    private val llmExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "bm-litertlm-engine").apply { isDaemon = true }
    }
    private val llmDispatcher = llmExecutor.asCoroutineDispatcher()
    private val engineMutex = Mutex()

    private var engine: Engine? = null
    private var loadedUseGpu: Boolean? = null

    private val _status = MutableStateFlow(readDiskStatus())
    val status: StateFlow<LocalModelStatus> = _status.asStateFlow()

    fun hasModelFile(): Boolean = modelFile.exists() && modelFile.length() > 1024L

    private fun readDiskStatus(
        isLoaded: Boolean = engine != null,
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
                note = "Importing Gemma 4 (.litertlm) model..."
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
                _status.value = readDiskStatus(note = "Selected file is too small to be a Gemma 4 (.litertlm) model.")
                return@withContext Result.failure(IllegalArgumentException("Invalid model file"))
            }

            if (modelFile.exists()) modelFile.delete()
            if (!tempFile.renameTo(modelFile)) {
                tempFile.copyTo(modelFile, overwrite = true)
                tempFile.delete()
            }
            if (legacyTaskModelFile.exists()) {
                legacyTaskModelFile.delete()
            }

            _status.value = readDiskStatus(
                isLoaded = false,
                isImporting = false,
                importProgress = 1f,
                note = "Imported (${formatSizeMb(modelFile.length())}) • Gemma 4 Ready Offline"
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
        val deletedMain = if (modelFile.exists()) modelFile.delete() else true
        if (legacyTaskModelFile.exists()) legacyTaskModelFile.delete()
        _status.value = readDiskStatus(
            isLoaded = false,
            note = if (deletedMain) "Gemma 4 model file deleted." else ""
        )
        deletedMain
    }

    suspend fun unloadModel() {
        withContext(llmDispatcher) {
            engineMutex.withLock {
                closeActiveEngineLocked()
                _status.value = readDiskStatus(isLoaded = false)
            }
        }
    }

    private fun closeActiveEngineLocked() {
        val current = engine
        engine = null
        loadedUseGpu = null
        if (current != null) {
            try {
                current.close()
            } catch (_: Exception) {
            }
        }
    }

    suspend fun generateJsonReply(
        systemPrompt: String,
        userMessage: String,
        useGpu: Boolean = false
    ): Result<String> = withContext(llmDispatcher) {
        if (!hasModelFile()) {
            return@withContext Result.failure(IllegalStateException("No offline Gemma 4 (.litertlm) model imported"))
        }

        engineMutex.withLock {
            try {
                if (engine != null && loadedUseGpu != useGpu) {
                    closeActiveEngineLocked()
                }

                val activeEngine = engine ?: initializeEngineLocked(useGpu).also {
                    engine = it
                    loadedUseGpu = useGpu
                    val backendTag = if (useGpu) "GPU" else "CPU"
                    _status.value = readDiskStatus(
                        isLoaded = true,
                        note = "Gemma 4 Loaded ($backendTag) • Ready Offline"
                    )
                }

                val convConfig = ConversationConfig(
                    systemInstruction = Contents.of(systemPrompt),
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.35)
                )

                val rawReply = activeEngine.createConversation(convConfig).use { conversation ->
                    conversation.sendMessage(userMessage).toString()
                }

                val cleaned = stripThinkingTags(rawReply)
                if (cleaned.isBlank()) {
                    Result.failure(IllegalStateException("Gemma 4 returned an empty response"))
                } else {
                    Result.success(cleaned)
                }
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    private fun initializeEngineLocked(useGpu: Boolean): Engine {
        val config = EngineConfig(
            modelPath = modelFile.absolutePath,
            backend = if (useGpu) Backend.GPU() else Backend.CPU()
        )
        val newEngine = Engine(config)
        // Only assign to `engine` after initialize() succeeds; never call close() if initialize() throws.
        newEngine.initialize()
        return newEngine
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
        const val MODEL_FILENAME = "bm_gemma4_model.litertlm"
        private const val LEGACY_TASK_FILENAME = "bm_offline_model.task"

        private val THINK_BLOCK_REGEX = Regex(
            "<\\|think\\|>.*?<\\|end_thought\\|>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        private val THOUGHT_PIPE_BLOCK_REGEX = Regex(
            "<\\|thought\\|>.*?<\\|end_thought\\|>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        private val THOUGHT_XML_REGEX = Regex(
            "<thought>.*?</thought>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        private val THINK_XML_REGEX = Regex(
            "<think>.*?</think>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        fun stripThinkingTags(raw: String): String {
            var cleaned = raw
                .replace(THINK_BLOCK_REGEX, "")
                .replace(THOUGHT_PIPE_BLOCK_REGEX, "")
                .replace(THOUGHT_XML_REGEX, "")
                .replace(THINK_XML_REGEX, "")
            val endThoughtIdx = cleaned.indexOf("<|end_thought|>", ignoreCase = true)
            if (endThoughtIdx >= 0) {
                cleaned = cleaned.substring(endThoughtIdx + "<|end_thought|>".length)
            }
            return cleaned.trim()
        }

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
                String.format(Locale.US, "%.2f GB", gb)
            } else {
                val mb = bytes / (1024.0 * 1024.0)
                String.format(Locale.US, "%.0f MB", mb)
            }
        }
    }
}
