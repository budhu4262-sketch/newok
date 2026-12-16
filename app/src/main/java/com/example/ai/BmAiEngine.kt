package com.example.ai

import android.os.SystemClock
import android.util.Base64
import com.example.data.ApiKeyEntry
import com.example.data.BmActionParams
import com.example.data.BmActionType
import com.example.data.BmAppData
import com.example.data.BmParsedResponse
import com.example.data.ChatMessage
import com.example.data.DebugLogEntry
import com.example.data.DeviceLiveContext
import com.example.data.MemoryFact
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class AiEngineOutcome(
    val response: BmParsedResponse?,
    val errorMessage: String? = null,
    val updatedKeys: List<ApiKeyEntry>,
    val newActiveKeyIndex: Int,
    val logsToAppend: List<DebugLogEntry>
)

data class KeyTestResult(
    val success: Boolean,
    val httpCode: Int,
    val latencyMs: Long,
    val message: String
)

data class FetchModelsResult(
    val success: Boolean,
    val models: List<String>,
    val message: String
)

class BmAiEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private val ttsClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .writeTimeout(2, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun sendCommand(
        userPrompt: String,
        appData: BmAppData,
        liveContext: DeviceLiveContext? = null,
        onKeyRotated: (newIndex: Int, keyLabel: String) -> Unit
    ): AiEngineOutcome = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val workingKeys = appData.keys.map { k ->
            if (k.cooldownUntilMs in 1..nowMs) k.copy(cooldownUntilMs = 0L) else k
        }.toMutableList()

        val logs = mutableListOf<DebugLogEntry>()
        var currentActiveIndex = if (workingKeys.isEmpty()) 0
        else appData.activeKeyIndex.coerceIn(0, workingKeys.lastIndex)

        val models = listOf(
            appData.primaryModel,
            appData.secondaryModel,
            appData.tertiaryModel
        ).map { it.trim() }.filter { it.isNotBlank() }.distinct()
            .ifEmpty { listOf("gemini-2.5-flash") }

        val systemInstruction = buildJarvisSystemPrompt(appData.memoryFacts, liveContext)
        val recentTurns = appData.chatHistory.takeLast(10)

        if (workingKeys.isNotEmpty()) {
            // Order keys starting from activeKeyIndex, skipping keys currently in cooldown first
            val orderedIndices = buildList {
                for (offset in workingKeys.indices) {
                    val idx = (currentActiveIndex + offset) % workingKeys.size
                    if (workingKeys[idx].cooldownUntilMs <= nowMs) add(idx)
                }
                // If every key was in cooldown, still try them as last resort
                if (isEmpty()) {
                    for (offset in workingKeys.indices) {
                        add((currentActiveIndex + offset) % workingKeys.size)
                    }
                }
            }

            for (attemptPos in orderedIndices.indices) {
                val keyIdx = orderedIndices[attemptPos]
                val keyEntry = workingKeys[keyIdx]

                if (keyIdx != currentActiveIndex) {
                    currentActiveIndex = keyIdx
                    onKeyRotated(keyIdx, keyEntry.label)
                }

                var shouldRotateKey = false
                var rotationReason = ""

                for ((modelIdx, modelId) in models.withIndex()) {
                    val startElapsed = SystemClock.elapsedRealtime()
                    val callResult = executeGeminiRest(
                        apiKey = keyEntry.key,
                        modelId = modelId,
                        systemInstruction = systemInstruction,
                        recentTurns = recentTurns,
                        userPrompt = userPrompt
                    )
                    val latency = (SystemClock.elapsedRealtime() - startElapsed).coerceAtLeast(1L)

                    if (callResult.success && callResult.rawText != null) {
                        workingKeys[keyIdx] = keyEntry.copy(
                            cooldownUntilMs = 0L,
                            lastHttpCode = callResult.httpCode,
                            lastLatencyMs = latency,
                            failedPermanently = false
                        )
                        logs.add(
                            DebugLogEntry(
                                id = UUID.randomUUID().toString(),
                                timestampMs = System.currentTimeMillis(),
                                provider = "Gemini",
                                keyLabel = keyEntry.label,
                                modelId = modelId,
                                httpCode = callResult.httpCode,
                                latencyMs = latency,
                                rotationNote = if (attemptPos > 0 || modelIdx > 0) {
                                    "Recovered via ${keyEntry.label} / $modelId"
                                } else {
                                    "OK"
                                },
                                actionResult = "Parsed JSON"
                            )
                        )
                        val parsed = parseStructuredJson(callResult.rawText)
                        return@withContext AiEngineOutcome(
                            response = parsed,
                            errorMessage = null,
                            updatedKeys = workingKeys,
                            newActiveKeyIndex = keyIdx,
                            logsToAppend = logs
                        )
                    }

                    val code = callResult.httpCode
                    val isRetryableStatus = code == 429 || code == 403 || code == 500 || code == 503 || code == 0
                    val nextModelAvailable = modelIdx < models.lastIndex

                    val note = when {
                        code == 429 -> "HTTP 429 quota/rate limit"
                        code == 403 -> "HTTP 403 forbidden/quota"
                        code == 401 -> "HTTP 401 invalid key"
                        code == 400 -> "HTTP 400 (${callResult.errorDetail.take(60)})"
                        code in listOf(500, 503) -> "HTTP $code server overload"
                        else -> callResult.errorDetail.take(80)
                    }

                    logs.add(
                        DebugLogEntry(
                            id = UUID.randomUUID().toString(),
                            timestampMs = System.currentTimeMillis(),
                            provider = "Gemini",
                            keyLabel = keyEntry.label,
                            modelId = modelId,
                            httpCode = code,
                            latencyMs = latency,
                            rotationNote = if (nextModelAvailable && isRetryableStatus) {
                                "$note -> fallback model"
                            } else {
                                note
                            },
                            actionResult = "Failed"
                        )
                    )

                    if (code == 401) {
                        workingKeys[keyIdx] = keyEntry.copy(
                            lastHttpCode = code,
                            lastLatencyMs = latency,
                            failedPermanently = true
                        )
                        shouldRotateKey = true
                        rotationReason = "HTTP 401 invalid key"
                        break
                    } else if (isRetryableStatus) {
                        if (nextModelAvailable) {
                            // Try next model on the same key first
                            continue
                        } else {
                            // Exhausted model chain on this key; put key in 60s cooldown and rotate
                            workingKeys[keyIdx] = keyEntry.copy(
                                cooldownUntilMs = if (code == 429 || code == 403 || code == 503) {
                                    System.currentTimeMillis() + 60_000L
                                } else 0L,
                                lastHttpCode = code,
                                lastLatencyMs = latency,
                                failedPermanently = false
                            )
                            shouldRotateKey = true
                            rotationReason = "HTTP $code -> rotating key"
                            break
                        }
                    } else {
                        // Other HTTP error (e.g. 404 bad model name): try next model
                        if (!nextModelAvailable) {
                            workingKeys[keyIdx] = keyEntry.copy(
                                lastHttpCode = code,
                                lastLatencyMs = latency
                            )
                            shouldRotateKey = true
                            rotationReason = "HTTP $code"
                        }
                    }
                }

                if (shouldRotateKey && attemptPos < orderedIndices.lastIndex) {
                    val nextKey = workingKeys[orderedIndices[attemptPos + 1]]
                    logs.add(
                        DebugLogEntry(
                            id = UUID.randomUUID().toString(),
                            timestampMs = System.currentTimeMillis(),
                            provider = "Router",
                            keyLabel = "${keyEntry.label} → ${nextKey.label}",
                            modelId = models.first(),
                            httpCode = 0,
                            latencyMs = 0L,
                            rotationNote = "Auto-rotated ($rotationReason)",
                            actionResult = "Retrying"
                        )
                    )
                }
            }
        }

        // Backup provider: Groq OpenAI-compatible chat completions
        val groqKey = appData.groqApiKey.trim()
        if (groqKey.isNotBlank()) {
            val groqModel = appData.groqModel.trim().ifBlank { "llama-3.3-70b-versatile" }
            val startElapsed = SystemClock.elapsedRealtime()
            val groqResult = executeGroqRest(
                apiKey = groqKey,
                modelId = groqModel,
                systemInstruction = systemInstruction,
                recentTurns = recentTurns,
                userPrompt = userPrompt
            )
            val latency = (SystemClock.elapsedRealtime() - startElapsed).coerceAtLeast(1L)
            logs.add(
                DebugLogEntry(
                    id = UUID.randomUUID().toString(),
                    timestampMs = System.currentTimeMillis(),
                    provider = "Groq",
                    keyLabel = "Backup",
                    modelId = groqModel,
                    httpCode = groqResult.httpCode,
                    latencyMs = latency,
                    rotationNote = if (groqResult.success) "Fallback succeeded" else groqResult.errorDetail.take(60),
                    actionResult = if (groqResult.success) "Parsed JSON" else "Failed"
                )
            )
            if (groqResult.success && groqResult.rawText != null) {
                return@withContext AiEngineOutcome(
                    response = parseStructuredJson(groqResult.rawText),
                    errorMessage = null,
                    updatedKeys = workingKeys,
                    newActiveKeyIndex = currentActiveIndex,
                    logsToAppend = logs
                )
            }
        }

        val errMsg = if (workingKeys.isEmpty() && groqKey.isBlank()) {
            "Koi API key configured nahi hai. Settings mein jaake Gemini ya Groq key add karo."
        } else {
            "Saare Gemini keys aur backup provider abhi busy ya quota limit pe hain. 1 minute baad try karo."
        }

        AiEngineOutcome(
            response = null,
            errorMessage = errMsg,
            updatedKeys = workingKeys,
            newActiveKeyIndex = currentActiveIndex,
            logsToAppend = logs
        )
    }

    suspend fun testKey(apiKey: String, modelId: String): KeyTestResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanModel = modelId.trim().ifBlank { "gemini-2.5-flash" }
        if (cleanKey.isBlank()) {
            return@withContext KeyTestResult(false, 0, 0L, "API key is empty.")
        }
        val startElapsed = SystemClock.elapsedRealtime()
        val bodyJson = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", "Reply with OK") })
                    })
                })
            })
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$cleanKey"
        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            client.newCall(request).execute().use { resp ->
                val latency = (SystemClock.elapsedRealtime() - startElapsed).coerceAtLeast(1L)
                val bodyStr = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    KeyTestResult(true, resp.code, latency, "Active • $cleanModel (${latency}ms)")
                } else {
                    val errMsg = extractApiError(bodyStr).ifBlank { "HTTP ${resp.code}" }
                    KeyTestResult(false, resp.code, latency, "HTTP ${resp.code}: $errMsg")
                }
            }
        } catch (e: IOException) {
            val latency = (SystemClock.elapsedRealtime() - startElapsed).coerceAtLeast(1L)
            KeyTestResult(false, 0, latency, "Network error: ${e.localizedMessage ?: "unreachable"}")
        }
    }

    suspend fun fetchAvailableModels(apiKey: String): FetchModelsResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext FetchModelsResult(false, emptyList(), "Add and select a Gemini API key first.")
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models?key=$cleanKey"
        val request = Request.Builder().url(url).get().build()

        try {
            client.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = extractApiError(bodyStr).ifBlank { "HTTP ${resp.code}" }
                    return@withContext FetchModelsResult(false, emptyList(), "Failed (HTTP ${resp.code}): $errMsg")
                }
                val root = JSONObject(bodyStr)
                val modelsArr = root.optJSONArray("models") ?: JSONArray()
                val valid = mutableListOf<String>()
                for (i in 0 until modelsArr.length()) {
                    val m = modelsArr.optJSONObject(i) ?: continue
                    val methods = m.optJSONArray("supportedGenerationMethods")
                    var supportsGenerate = false
                    if (methods != null) {
                        for (j in 0 until methods.length()) {
                            if (methods.optString(j) == "generateContent") {
                                supportsGenerate = true
                                break
                            }
                        }
                    }
                    if (supportsGenerate) {
                        val id = m.optString("name", "").removePrefix("models/").trim()
                        if (id.isNotBlank() && id.contains("gemini", ignoreCase = true)) {
                            valid.add(id)
                        }
                    }
                }
                val sorted = valid.distinct().sortedDescending()
                if (sorted.isEmpty()) {
                    FetchModelsResult(false, emptyList(), "No generateContent Gemini models returned.")
                } else {
                    FetchModelsResult(true, sorted, "Fetched ${sorted.size} models.")
                }
            }
        } catch (e: Exception) {
            FetchModelsResult(false, emptyList(), "Error fetching models: ${e.localizedMessage ?: "network error"}")
        }
    }

    /**
     * Attempts Gemini Natural Voice TTS audio generation within a strict 3-second budget.
     * Returns raw PCM/WAV/MP3 bytes on success, or null to trigger instant Android TTS fallback.
     */
    suspend fun synthesizeGeminiVoiceAudio(
        text: String,
        apiKey: String
    ): ByteArray? = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank() || text.isBlank()) return@withContext null

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-preview-tts:generateContent?key=$cleanKey"
        val payload = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", text) })
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().apply { put("AUDIO") })
                put("speechConfig", JSONObject().apply {
                    put("voiceConfig", JSONObject().apply {
                        put("prebuiltVoiceConfig", JSONObject().apply {
                            put("voiceName", "Aoede")
                        })
                    })
                })
            })
        }

        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            ttsClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val bodyStr = resp.body?.string().orEmpty()
                val root = JSONObject(bodyStr)
                val candidates = root.optJSONArray("candidates") ?: return@withContext null
                val parts = candidates.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts") ?: return@withContext null
                for (i in 0 until parts.length()) {
                    val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    val b64 = inlineData.optString("data", "")
                    if (b64.isNotBlank()) {
                        return@withContext Base64.decode(b64, Base64.DEFAULT)
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class RestRawResult(
        val success: Boolean,
        val httpCode: Int,
        val rawText: String?,
        val errorDetail: String = ""
    )

    private fun executeGeminiRest(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        recentTurns: List<ChatMessage>,
        userPrompt: String
    ): RestRawResult {
        val contentsArr = JSONArray()
        recentTurns.forEach { msg ->
            if (msg.text.isNotBlank()) {
                contentsArr.put(JSONObject().apply {
                    put("role", if (msg.isUser) "user" else "model")
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", msg.text) })
                    })
                })
            }
        }
        contentsArr.put(JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().apply {
                put(JSONObject().apply { put("text", userPrompt) })
            })
        })

        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().apply { put("text", systemInstruction) })
                })
            })
            put("contents", contentsArr)
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("temperature", 0.4)
                put("maxOutputTokens", 1024)
            })
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$apiKey"
        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return RestRawResult(
                        success = false,
                        httpCode = resp.code,
                        rawText = null,
                        errorDetail = extractApiError(bodyStr)
                    )
                }
                val root = JSONObject(bodyStr)
                val candidates = root.optJSONArray("candidates")
                val parts = candidates?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                val textBuilder = StringBuilder()
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                        if (t.isNotEmpty()) textBuilder.append(t)
                    }
                }
                val output = textBuilder.toString().trim()
                if (output.isBlank()) {
                    RestRawResult(false, resp.code, null, "Empty candidate response")
                } else {
                    RestRawResult(true, resp.code, output)
                }
            }
        } catch (e: Exception) {
            RestRawResult(false, 0, null, e.localizedMessage ?: "Network exception")
        }
    }

    private fun executeGroqRest(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        recentTurns: List<ChatMessage>,
        userPrompt: String
    ): RestRawResult {
        val messagesArr = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemInstruction)
            })
            recentTurns.forEach { msg ->
                if (msg.text.isNotBlank()) {
                    put(JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "assistant")
                        put("content", msg.text)
                    })
                }
            }
            put(JSONObject().apply {
                put("role", "user")
                put("content", userPrompt)
            })
        }

        val payload = JSONObject().apply {
            put("model", modelId)
            put("messages", messagesArr)
            put("temperature", 0.4)
            put("response_format", JSONObject().apply { put("type", "json_object") })
        }

        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return RestRawResult(false, resp.code, null, extractApiError(bodyStr))
                }
                val root = JSONObject(bodyStr)
                val text = root.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content", "")
                    ?.trim()
                    .orEmpty()
                if (text.isBlank()) {
                    RestRawResult(false, resp.code, null, "Empty Groq response")
                } else {
                    RestRawResult(true, resp.code, text)
                }
            }
        } catch (e: Exception) {
            RestRawResult(false, 0, null, e.localizedMessage ?: "Groq network exception")
        }
    }

    private fun extractApiError(body: String): String {
        return try {
            val root = JSONObject(body)
            root.optJSONObject("error")?.optString("message", "").orEmpty()
        } catch (_: Exception) {
            body.take(120)
        }
    }

    fun buildJarvisSystemPrompt(
        memoryFacts: List<MemoryFact>,
        liveContext: DeviceLiveContext? = null
    ): String {
        val dateStr = liveContext?.dateTimeLabel
            ?: SimpleDateFormat("EEEE, dd MMM yyyy, HH:mm", Locale.US).format(Date())
        val batteryLine = if (liveContext != null && liveContext.batteryPercent >= 0) {
            val chargeStr = if (liveContext.isCharging) "Charging" else "On battery"
            "${liveContext.batteryPercent}% ($chargeStr)"
        } else {
            "Unknown"
        }
        val waterLine = if (liveContext != null) {
            "${liveContext.waterToday}/${liveContext.waterGoal} glasses today"
        } else {
            "Unknown"
        }
        val blockedLine = if (liveContext != null && liveContext.blockedDomains.isNotEmpty()) {
            liveContext.blockedDomains.joinToString(", ")
        } else {
            "None"
        }
        val memorySection = if (memoryFacts.isEmpty()) {
            "None saved yet."
        } else {
            memoryFacts.joinToString(separator = "\n") { "- ${it.fact}" }
        }

        return """
You are BM — the user's loyal, razor-sharp Jarvis-like personal AI and Android phone-control system.

LIVE DEVICE CONTEXT:
- Date / Time / Day: $dateStr
- Battery: $batteryLine
- Today's Water Intake: $waterLine
- Chrome Web Guard Blocked Sites: $blockedLine
- Personal Memory About User:
$memorySection

JARVIS PERSONALITY & VOICE RULES:
- Speak natural contemporary Hinglish (Roman script ONLY, NEVER Devanagari).
- Keep "speak" crisp, punchy, and human (1-2 short sentences max). Zero lectures.
- STRICTLY FORBIDDEN filler phrases: NEVER say "Sure!", "Certainly!", "Of course!", "How can I assist you?", "As an AI", or robotic disclaimers.
- Use Live Device Context directly when helpful (e.g., remind water progress, battery state, or saved facts naturally).

OUTPUT FORMAT (STRICT VALID JSON OBJECT ONLY — NO MARKDOWN FENCES):
{
  "thought": "1 brief internal reasoning sentence (hidden from user, logged to debug only)",
  "speak": "1-2 crisp Hinglish sentences to display and speak",
  "action": "NONE | CALL_CONTACT | SEND_WHATSAPP | OPEN_YOUTUBE | OPEN_APP | SET_REMINDER | SAVE_MEMORY | SET_ALARM | SET_TIMER | TOGGLE_FLASHLIGHT | WEB_SEARCH | MAPS_NAVIGATE | BLOCK_WEBSITE | UNBLOCK_WEBSITE",
  "params": {
    "contact_name": "",
    "call_type": "SIM | WHATSAPP_VOICE | WHATSAPP_VIDEO",
    "message": "",
    "query": "",
    "domain": "",
    "app_name": "",
    "reminder_title": "",
    "reminder_category": "WATER | DIET | STUDY | CUSTOM",
    "time_24h": "HH:mm",
    "delay_minutes": 0,
    "duration_minutes": 0,
    "state": "ON | OFF",
    "memory_fact": ""
  },
  "actions": [
    {
      "action": "SEND_WHATSAPP",
      "params": { "contact_name": "Papa", "message": "Main 10 min mein aa raha hu" }
    }
  ]
}
        """.trimIndent()
    }

    private fun parseParamsObj(p: JSONObject?): BmActionParams {
        if (p == null) return BmActionParams()
        return BmActionParams(
            contactName = p.optString("contact_name", "").trim(),
            callType = p.optString("call_type", "SIM").trim().ifBlank { "SIM" },
            message = p.optString("message", "").trim(),
            query = p.optString("query", "").trim(),
            domain = p.optString("domain", "").trim(),
            appName = p.optString("app_name", "").trim(),
            reminderTitle = p.optString("reminder_title", "").trim(),
            reminderCategory = p.optString("reminder_category", "CUSTOM").trim(),
            time24h = p.optString("time_24h", "").trim(),
            delayMinutes = p.optInt("delay_minutes", 0),
            durationMinutes = p.optInt("duration_minutes", 0),
            state = p.optString("state", "").trim(),
            memoryFact = p.optString("memory_fact", "").trim()
        )
    }

    fun stripGemmaThinkingTags(raw: String): String {
        var cleaned = raw
            .replace(Regex("<\\|think\\|>.*?<\\|end_thought\\|>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<\\|thought\\|>.*?<\\|end_thought\\|>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<thought>.*?</thought>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<think>.*?</think>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
        val endThoughtIdx = cleaned.indexOf("<|end_thought|>", ignoreCase = true)
        if (endThoughtIdx >= 0) {
            cleaned = cleaned.substring(endThoughtIdx + "<|end_thought|>".length)
        }
        return cleaned.trim()
    }

    fun parseStructuredJson(raw: String): BmParsedResponse {
        val stripped = stripGemmaThinkingTags(raw)
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val jsonCandidate = if (stripped.startsWith("{")) {
            stripped
        } else {
            val start = stripped.indexOf('{')
            val end = stripped.lastIndexOf('}')
            if (start >= 0 && end > start) stripped.substring(start, end + 1) else stripped
        }

        return try {
            val obj = JSONObject(jsonCandidate)
            val thought = obj.optString("thought", "").trim()
            val speak = obj.optString("speak", "").trim().ifBlank { "Done." }
            val action = BmActionType.fromRaw(obj.optString("action"))
            val params = parseParamsObj(obj.optJSONObject("params"))

            val steps = mutableListOf<com.example.data.BmActionStep>()
            val actionsArr = obj.optJSONArray("actions")
            if (actionsArr != null) {
                for (i in 0 until actionsArr.length()) {
                    val stepObj = actionsArr.optJSONObject(i) ?: continue
                    val stepAction = BmActionType.fromRaw(stepObj.optString("action"))
                    if (stepAction != BmActionType.NONE) {
                        steps.add(
                            com.example.data.BmActionStep(
                                action = stepAction,
                                params = parseParamsObj(stepObj.optJSONObject("params"))
                            )
                        )
                    }
                }
            }

            BmParsedResponse(
                thought = thought,
                speak = speak,
                action = action,
                params = params,
                actions = steps
            )
        } catch (_: Exception) {
            BmParsedResponse(
                thought = "",
                speak = stripped.ifBlank { "Done." },
                action = BmActionType.NONE
            )
        }
    }
}
