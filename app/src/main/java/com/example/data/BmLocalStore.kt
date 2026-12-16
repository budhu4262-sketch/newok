package com.example.data

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class BackupImportResult(
    val success: Boolean,
    val message: String
)

class BmLocalStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _data = MutableStateFlow(loadAll())
    val data: StateFlow<BmAppData> = _data.asStateFlow()

    private val lock = Any()

    fun refreshFromPrefs() {
        synchronized(lock) {
            _data.value = loadAll()
        }
    }

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun defaultTemplates(): List<ReminderItem> = listOf(
        ReminderItem(
            id = "tpl_water",
            title = "Water Intake",
            category = ReminderCategory.WATER,
            recurrence = ReminderRecurrence.INTERVAL,
            time24h = "09:00",
            intervalHours = 2,
            startHour = 9,
            endHour = 22,
            enabled = false,
            notes = "Every 2 hrs • 9 AM - 10 PM"
        ),
        ReminderItem(
            id = "tpl_diet_breakfast",
            title = "Breakfast",
            category = ReminderCategory.DIET,
            recurrence = ReminderRecurrence.DAILY,
            time24h = "08:30",
            enabled = false,
            notes = "Daily meal reminder"
        ),
        ReminderItem(
            id = "tpl_diet_lunch",
            title = "Lunch",
            category = ReminderCategory.DIET,
            recurrence = ReminderRecurrence.DAILY,
            time24h = "13:30",
            enabled = false,
            notes = "Daily meal reminder"
        ),
        ReminderItem(
            id = "tpl_diet_snack",
            title = "Evening Snack",
            category = ReminderCategory.DIET,
            recurrence = ReminderRecurrence.DAILY,
            time24h = "17:30",
            enabled = false,
            notes = "Daily meal reminder"
        ),
        ReminderItem(
            id = "tpl_diet_dinner",
            title = "Dinner",
            category = ReminderCategory.DIET,
            recurrence = ReminderRecurrence.DAILY,
            time24h = "20:30",
            enabled = false,
            notes = "Daily meal reminder"
        ),
        ReminderItem(
            id = "tpl_study_focus",
            title = "Study / Focus Session",
            category = ReminderCategory.STUDY,
            recurrence = ReminderRecurrence.DAILY,
            time24h = "16:00",
            enabled = false,
            notes = "Daily focus block • Silent"
        )
    )

    private fun loadAll(): BmAppData {
        val raw = prefs.getString(KEY_STATE_JSON, null)
        val today = todayKey()
        if (raw.isNullOrBlank()) {
            val initial = BmAppData(
                waterDateKey = today,
                reminders = defaultTemplates()
            )
            saveJson(initial)
            return initial
        }

        return try {
            val obj = JSONObject(raw)
            val savedDate = obj.optString("waterDateKey", today)
            val waterGlasses = if (savedDate == today) obj.optInt("waterGlassesToday", 0) else 0

            val keys = parseKeys(obj.optJSONArray("keys"))
            val reminders = parseReminders(obj.optJSONArray("reminders"))
                .ifEmpty { defaultTemplates() }
            val memory = parseMemory(obj.optJSONArray("memoryFacts"))
            val chats = parseChatHistory(obj.optJSONArray("chatHistory"))
            val logs = parseDebugLogs(obj.optJSONArray("debugLogs"))
            val availableModels = parseStringList(obj.optJSONArray("availableModels"))
                .ifEmpty {
                    listOf(
                        "gemini-2.5-flash",
                        "gemini-2.5-flash-lite",
                        "gemini-2.5-pro",
                        "gemini-2.0-flash"
                    )
                }

            val loaded = BmAppData(
                keys = keys,
                activeKeyIndex = obj.optInt("activeKeyIndex", 0)
                    .coerceIn(0, (keys.size - 1).coerceAtLeast(0)),
                primaryModel = obj.optString("primaryModel", "gemini-2.5-flash")
                    .ifBlank { "gemini-2.5-flash" },
                secondaryModel = obj.optString("secondaryModel", "gemini-2.5-flash-lite")
                    .ifBlank { "gemini-2.5-flash-lite" },
                tertiaryModel = obj.optString("tertiaryModel", "gemini-2.0-flash")
                    .ifBlank { "gemini-2.0-flash" },
                availableModels = availableModels,
                groqApiKey = obj.optString("groqApiKey", ""),
                groqModel = obj.optString("groqModel", "llama-3.3-70b-versatile")
                    .ifBlank { "llama-3.3-70b-versatile" },
                aiRoutingMode = AiRoutingMode.fromRaw(obj.optString("aiRoutingMode")),
                localLlmUseGpu = obj.optBoolean("localLlmUseGpu", false),
                wakeWordEnabled = obj.optBoolean("wakeWordEnabled", false),
                geminiNaturalVoiceEnabled = obj.optBoolean("geminiNaturalVoiceEnabled", false),
                earphonesOnlyEnabled = obj.optBoolean("earphonesOnlyEnabled", true),
                quickMuted = obj.optBoolean("quickMuted", false),
                confirmBeforeCallOrWhatsapp = obj.optBoolean("confirmBeforeCallOrWhatsapp", true),
                autoListenAfterReply = obj.optBoolean("autoListenAfterReply", false),
                waterGlassesToday = waterGlasses,
                waterGoalGlasses = obj.optInt("waterGoalGlasses", 8).coerceIn(1, 24),
                waterDateKey = today,
                reminders = reminders,
                memoryFacts = memory,
                chatHistory = chats,
                debugLogs = logs
            )
            if (savedDate != today) {
                saveJson(loaded)
            }
            loaded
        } catch (_: Exception) {
            BmAppData(waterDateKey = today, reminders = defaultTemplates())
        }
    }

    fun update(transform: (BmAppData) -> BmAppData): BmAppData {
        synchronized(lock) {
            val today = todayKey()
            val current = _data.value.let {
                if (it.waterDateKey != today) {
                    it.copy(waterDateKey = today, waterGlassesToday = 0)
                } else {
                    it
                }
            }
            val updated = transform(current).let {
                val safeIndex = if (it.keys.isEmpty()) 0 else it.activeKeyIndex.coerceIn(0, it.keys.lastIndex)
                it.copy(
                    activeKeyIndex = safeIndex,
                    chatHistory = it.chatHistory.takeLast(50),
                    debugLogs = it.debugLogs.takeLast(20)
                )
            }
            saveJson(updated)
            _data.value = updated
            return updated
        }
    }

    fun exportBackupJson(includeApiKeys: Boolean): String {
        val current = _data.value
        val obj = JSONObject().apply {
            put("bmBackupVersion", 2)
            put("exportedAtMs", System.currentTimeMillis())
            put("primaryModel", current.primaryModel)
            put("secondaryModel", current.secondaryModel)
            put("tertiaryModel", current.tertiaryModel)
            put("availableModels", JSONArray(current.availableModels))
            put("groqModel", current.groqModel)
            put("aiRoutingMode", current.aiRoutingMode.name)
            put("localLlmUseGpu", current.localLlmUseGpu)
            put("wakeWordEnabled", current.wakeWordEnabled)
            put("geminiNaturalVoiceEnabled", current.geminiNaturalVoiceEnabled)
            put("earphonesOnlyEnabled", current.earphonesOnlyEnabled)
            put("confirmBeforeCallOrWhatsapp", current.confirmBeforeCallOrWhatsapp)
            put("autoListenAfterReply", current.autoListenAfterReply)
            put("waterGoalGlasses", current.waterGoalGlasses)
            put("reminders", serializeReminders(current.reminders))
            put("memoryFacts", serializeMemory(current.memoryFacts))
            if (includeApiKeys) {
                put("keys", serializeKeys(current.keys))
                put("groqApiKey", current.groqApiKey)
            }
        }
        return obj.toString(2)
    }

    fun importBackupJson(rawJson: String): BackupImportResult {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) {
            return BackupImportResult(false, "Backup JSON is empty.")
        }
        return try {
            val obj = JSONObject(trimmed)
            val importedMemory = parseMemory(obj.optJSONArray("memoryFacts"))
            val importedReminders = parseReminders(obj.optJSONArray("reminders"))
            val importedModels = parseStringList(obj.optJSONArray("availableModels"))
            val importedKeys = parseKeys(obj.optJSONArray("keys"))
            val importedGroqKey = obj.optString("groqApiKey", "").trim()

            var addedFacts = 0
            var mergedReminders = 0

            update { current ->
                // Merge memory facts (case-insensitive dedupe)
                val existingLower = current.memoryFacts.map { it.fact.trim().lowercase(Locale.US) }.toHashSet()
                val mergedMemory = current.memoryFacts.toMutableList()
                importedMemory.forEach { fact ->
                    val key = fact.fact.trim().lowercase(Locale.US)
                    if (key.isNotBlank() && existingLower.add(key)) {
                        mergedMemory.add(fact)
                        addedFacts++
                    }
                }

                // Merge reminders by id or (title + category) non-destructively
                val reminderMap = current.reminders.associateBy { it.id }.toMutableMap()
                val titleCatIndex = current.reminders.associateBy {
                    "${it.title.trim().lowercase(Locale.US)}|${it.category.name}"
                }
                importedReminders.forEach { imp ->
                    val existingById = reminderMap[imp.id]
                    val existingByTitle = titleCatIndex["${imp.title.trim().lowercase(Locale.US)}|${imp.category.name}"]
                    when {
                        existingById != null -> {
                            reminderMap[imp.id] = imp
                            mergedReminders++
                        }
                        existingByTitle != null -> {
                            reminderMap[existingByTitle.id] = imp.copy(id = existingByTitle.id)
                            mergedReminders++
                        }
                        else -> {
                            reminderMap[imp.id] = imp
                            mergedReminders++
                        }
                    }
                }

                // Merge API keys if included
                val existingKeyStrings = current.keys.map { it.key.trim() }.toHashSet()
                val mergedKeys = current.keys.toMutableList()
                importedKeys.forEach { k ->
                    if (mergedKeys.size < 10 && existingKeyStrings.add(k.key.trim())) {
                        mergedKeys.add(k)
                    }
                }

                current.copy(
                    keys = mergedKeys,
                    primaryModel = obj.optString("primaryModel", current.primaryModel).ifBlank { current.primaryModel },
                    secondaryModel = obj.optString("secondaryModel", current.secondaryModel).ifBlank { current.secondaryModel },
                    tertiaryModel = obj.optString("tertiaryModel", current.tertiaryModel).ifBlank { current.tertiaryModel },
                    availableModels = (current.availableModels + importedModels).distinct(),
                    groqApiKey = if (importedGroqKey.isNotBlank() && current.groqApiKey.isBlank()) importedGroqKey else current.groqApiKey,
                    groqModel = obj.optString("groqModel", current.groqModel).ifBlank { current.groqModel },
                    aiRoutingMode = if (obj.has("aiRoutingMode")) {
                        AiRoutingMode.fromRaw(obj.optString("aiRoutingMode"))
                    } else current.aiRoutingMode,
                    localLlmUseGpu = if (obj.has("localLlmUseGpu")) {
                        obj.optBoolean("localLlmUseGpu", current.localLlmUseGpu)
                    } else current.localLlmUseGpu,
                    wakeWordEnabled = if (obj.has("wakeWordEnabled")) {
                        obj.optBoolean("wakeWordEnabled", current.wakeWordEnabled)
                    } else current.wakeWordEnabled,
                    geminiNaturalVoiceEnabled = if (obj.has("geminiNaturalVoiceEnabled")) {
                        obj.optBoolean("geminiNaturalVoiceEnabled", current.geminiNaturalVoiceEnabled)
                    } else current.geminiNaturalVoiceEnabled,
                    earphonesOnlyEnabled = if (obj.has("earphonesOnlyEnabled")) {
                        obj.optBoolean("earphonesOnlyEnabled", current.earphonesOnlyEnabled)
                    } else current.earphonesOnlyEnabled,
                    confirmBeforeCallOrWhatsapp = if (obj.has("confirmBeforeCallOrWhatsapp")) {
                        obj.optBoolean("confirmBeforeCallOrWhatsapp", current.confirmBeforeCallOrWhatsapp)
                    } else current.confirmBeforeCallOrWhatsapp,
                    autoListenAfterReply = if (obj.has("autoListenAfterReply")) {
                        obj.optBoolean("autoListenAfterReply", current.autoListenAfterReply)
                    } else current.autoListenAfterReply,
                    waterGoalGlasses = obj.optInt("waterGoalGlasses", current.waterGoalGlasses).coerceIn(1, 24),
                    memoryFacts = mergedMemory,
                    reminders = reminderMap.values.toList()
                )
            }

            BackupImportResult(
                success = true,
                message = "Merged $addedFacts new memory facts & $mergedReminders reminders."
            )
        } catch (e: Exception) {
            BackupImportResult(
                success = false,
                message = "Invalid backup JSON: ${e.localizedMessage ?: "parse error"}"
            )
        }
    }

    private fun saveJson(data: BmAppData) {
        val obj = JSONObject().apply {
            put("activeKeyIndex", data.activeKeyIndex)
            put("primaryModel", data.primaryModel)
            put("secondaryModel", data.secondaryModel)
            put("tertiaryModel", data.tertiaryModel)
            put("availableModels", JSONArray(data.availableModels))
            put("groqApiKey", data.groqApiKey)
            put("groqModel", data.groqModel)
            put("aiRoutingMode", data.aiRoutingMode.name)
            put("localLlmUseGpu", data.localLlmUseGpu)
            put("wakeWordEnabled", data.wakeWordEnabled)
            put("geminiNaturalVoiceEnabled", data.geminiNaturalVoiceEnabled)
            put("earphonesOnlyEnabled", data.earphonesOnlyEnabled)
            put("quickMuted", data.quickMuted)
            put("confirmBeforeCallOrWhatsapp", data.confirmBeforeCallOrWhatsapp)
            put("autoListenAfterReply", data.autoListenAfterReply)
            put("waterGlassesToday", data.waterGlassesToday)
            put("waterGoalGlasses", data.waterGoalGlasses)
            put("waterDateKey", data.waterDateKey)

            put("keys", serializeKeys(data.keys))
            put("reminders", serializeReminders(data.reminders))
            put("memoryFacts", serializeMemory(data.memoryFacts))

            put("chatHistory", JSONArray().apply {
                data.chatHistory.takeLast(50).forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("isUser", c.isUser)
                        put("text", c.text)
                        put("actionBadge", c.actionBadge)
                        put("actionBadges", JSONArray(c.actionBadges))
                        put("isOfflineFallback", c.isOfflineFallback)
                        put("actionType", c.actionType.name)
                        put("timestampMs", c.timestampMs)
                        put("disambiguationContacts", JSONArray().apply {
                            c.disambiguationContacts.forEach { cand ->
                                put(JSONObject().apply {
                                    put("name", cand.name)
                                    put("phoneNumber", cand.phoneNumber)
                                })
                            }
                        })
                        c.pendingParams?.let { p ->
                            put("pendingParams", JSONObject().apply {
                                put("contactName", p.contactName)
                                put("callType", p.callType)
                                put("message", p.message)
                                put("query", p.query)
                                put("domain", p.domain)
                                put("appName", p.appName)
                                put("reminderTitle", p.reminderTitle)
                                put("reminderCategory", p.reminderCategory)
                                put("time24h", p.time24h)
                                put("delayMinutes", p.delayMinutes)
                                put("durationMinutes", p.durationMinutes)
                                put("state", p.state)
                                put("memoryFact", p.memoryFact)
                            })
                        }
                    })
                }
            })

            put("debugLogs", JSONArray().apply {
                data.debugLogs.takeLast(20).forEach { l ->
                    put(JSONObject().apply {
                        put("id", l.id)
                        put("timestampMs", l.timestampMs)
                        put("provider", l.provider)
                        put("keyLabel", l.keyLabel)
                        put("modelId", l.modelId)
                        put("httpCode", l.httpCode)
                        put("latencyMs", l.latencyMs)
                        put("rotationNote", l.rotationNote)
                        put("actionResult", l.actionResult)
                    })
                }
            })
        }
        prefs.edit().putString(KEY_STATE_JSON, obj.toString()).commit()
    }

    private fun serializeKeys(keys: List<ApiKeyEntry>): JSONArray = JSONArray().apply {
        keys.forEach { k ->
            put(JSONObject().apply {
                put("id", k.id)
                put("label", k.label)
                put("key", k.key)
                put("cooldownUntilMs", k.cooldownUntilMs)
                put("lastHttpCode", k.lastHttpCode)
                put("lastLatencyMs", k.lastLatencyMs)
                put("failedPermanently", k.failedPermanently)
            })
        }
    }

    private fun serializeReminders(reminders: List<ReminderItem>): JSONArray = JSONArray().apply {
        reminders.forEach { r ->
            put(JSONObject().apply {
                put("id", r.id)
                put("title", r.title)
                put("category", r.category.name)
                put("recurrence", r.recurrence.name)
                put("time24h", r.time24h)
                put("intervalHours", r.intervalHours)
                put("startHour", r.startHour)
                put("endHour", r.endHour)
                put("enabled", r.enabled)
                put("notes", r.notes)
                put("triggerAtMs", r.triggerAtMs)
            })
        }
    }

    private fun serializeMemory(facts: List<MemoryFact>): JSONArray = JSONArray().apply {
        facts.forEach { m ->
            put(JSONObject().apply {
                put("id", m.id)
                put("fact", m.fact)
                put("updatedAtMs", m.updatedAtMs)
            })
        }
    }

    private fun parseKeys(arr: JSONArray?): List<ApiKeyEntry> {
        if (arr == null) return emptyList()
        val list = mutableListOf<ApiKeyEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rawKey = o.optString("key", "").trim()
            if (rawKey.isBlank()) continue
            list.add(
                ApiKeyEntry(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    label = o.optString("label", "Key ${i + 1}"),
                    key = rawKey,
                    cooldownUntilMs = o.optLong("cooldownUntilMs", 0L),
                    lastHttpCode = o.optInt("lastHttpCode", 0),
                    lastLatencyMs = o.optLong("lastLatencyMs", 0L),
                    failedPermanently = o.optBoolean("failedPermanently", false)
                )
            )
        }
        return list.take(10)
    }

    private fun parseReminders(arr: JSONArray?): List<ReminderItem> {
        if (arr == null) return emptyList()
        val list = mutableListOf<ReminderItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("title", "").trim()
            if (title.isBlank()) continue
            list.add(
                ReminderItem(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    title = title,
                    category = ReminderCategory.fromRaw(o.optString("category")),
                    recurrence = ReminderRecurrence.fromRaw(o.optString("recurrence")),
                    time24h = o.optString("time24h", "09:00"),
                    intervalHours = o.optInt("intervalHours", 2).coerceIn(1, 12),
                    startHour = o.optInt("startHour", 9).coerceIn(0, 23),
                    endHour = o.optInt("endHour", 22).coerceIn(0, 23),
                    enabled = o.optBoolean("enabled", false),
                    notes = o.optString("notes", ""),
                    triggerAtMs = o.optLong("triggerAtMs", 0L)
                )
            )
        }
        return list
    }

    private fun parseMemory(arr: JSONArray?): List<MemoryFact> {
        if (arr == null) return emptyList()
        val list = mutableListOf<MemoryFact>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val fact = o.optString("fact", "").trim()
            if (fact.isBlank()) continue
            list.add(
                MemoryFact(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    fact = fact,
                    updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
                )
            )
        }
        return list
    }

    private fun parseChatHistory(arr: JSONArray?): List<ChatMessage> {
        if (arr == null) return emptyList()
        val list = mutableListOf<ChatMessage>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val contactsArr = o.optJSONArray("disambiguationContacts")
            val contacts = mutableListOf<ContactCandidate>()
            if (contactsArr != null) {
                for (j in 0 until contactsArr.length()) {
                    val c = contactsArr.optJSONObject(j) ?: continue
                    contacts.add(
                        ContactCandidate(
                            name = c.optString("name", ""),
                            phoneNumber = c.optString("phoneNumber", "")
                        )
                    )
                }
            }
            val pendingObj = o.optJSONObject("pendingParams")
            val pendingParams = pendingObj?.let { p ->
                BmActionParams(
                    contactName = p.optString("contactName", ""),
                    callType = p.optString("callType", "SIM").ifBlank { "SIM" },
                    message = p.optString("message", ""),
                    query = p.optString("query", ""),
                    domain = p.optString("domain", ""),
                    appName = p.optString("appName", ""),
                    reminderTitle = p.optString("reminderTitle", ""),
                    reminderCategory = p.optString("reminderCategory", "CUSTOM"),
                    time24h = p.optString("time24h", ""),
                    delayMinutes = p.optInt("delayMinutes", 0),
                    durationMinutes = p.optInt("durationMinutes", 0),
                    state = p.optString("state", ""),
                    memoryFact = p.optString("memoryFact", "")
                )
            }
            list.add(
                ChatMessage(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    isUser = o.optBoolean("isUser", false),
                    text = o.optString("text", ""),
                    actionBadge = o.optString("actionBadge", ""),
                    actionBadges = parseStringList(o.optJSONArray("actionBadges")),
                    isOfflineFallback = o.optBoolean("isOfflineFallback", false),
                    actionType = BmActionType.fromRaw(o.optString("actionType")),
                    disambiguationContacts = contacts,
                    pendingParams = pendingParams,
                    timestampMs = o.optLong("timestampMs", System.currentTimeMillis())
                )
            )
        }
        return list
    }

    private fun parseDebugLogs(arr: JSONArray?): List<DebugLogEntry> {
        if (arr == null) return emptyList()
        val list = mutableListOf<DebugLogEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                DebugLogEntry(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    timestampMs = o.optLong("timestampMs", 0L),
                    provider = o.optString("provider", "Gemini"),
                    keyLabel = o.optString("keyLabel", "Key 1"),
                    modelId = o.optString("modelId", ""),
                    httpCode = o.optInt("httpCode", 0),
                    latencyMs = o.optLong("latencyMs", 0L),
                    rotationNote = o.optString("rotationNote", ""),
                    actionResult = o.optString("actionResult", "")
                )
            )
        }
        return list
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) list.add(s)
        }
        return list
    }

    fun incrementWaterGlass(): Int {
        val updated = update { current ->
            val next = (current.waterGlassesToday + 1).coerceAtMost(24)
            current.copy(waterGlassesToday = next)
        }
        return updated.waterGlassesToday
    }

    companion object {
        private const val PREFS_NAME = "bm_vault_local_prefs"
        private const val KEY_STATE_JSON = "bm_state_json_v1"

        @Volatile
        private var instance: BmLocalStore? = null

        fun getInstance(context: Context): BmLocalStore {
            return instance ?: synchronized(this) {
                instance ?: BmLocalStore(context.applicationContext).also { instance = it }
            }
        }
    }
}
