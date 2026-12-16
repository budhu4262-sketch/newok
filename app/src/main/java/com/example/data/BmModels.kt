package com.example.data

enum class MainTab {
    BM,
    REMINDERS,
    MEMORY,
    SETTINGS
}

enum class OrbState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

enum class AiRoutingMode(val label: String, val shortTag: String) {
    LOCAL_FIRST("Local First (Offline Brain + Gemini Voice)", "Local Brain"),
    CLOUD_FIRST("Cloud First (Gemini Pool -> Local Fallback)", "Cloud First"),
    CLOUD_ONLY("Cloud Only (Gemini + Groq)", "Cloud Only");

    companion object {
        fun fromRaw(raw: String?): AiRoutingMode {
            val clean = raw.orEmpty().trim().uppercase()
            return entries.firstOrNull { it.name == clean } ?: CLOUD_FIRST
        }
    }
}

enum class KeyStatus {
    ACTIVE,
    COOLDOWN,
    FAILED,
    STANDBY
}

data class ApiKeyEntry(
    val id: String,
    val label: String,
    val key: String,
    val cooldownUntilMs: Long = 0L,
    val lastHttpCode: Int = 0,
    val lastLatencyMs: Long = 0L,
    val failedPermanently: Boolean = false
) {
    fun masked(): String {
        val clean = key.trim()
        return when {
            clean.length >= 12 -> "${clean.take(8)}••••••••${clean.takeLast(4)}"
            clean.length >= 6 -> "${clean.take(3)}••••${clean.takeLast(2)}"
            clean.isNotEmpty() -> "••••••"
            else -> "(empty)"
        }
    }

    fun effectiveStatus(isActiveIndex: Boolean, nowMs: Long = System.currentTimeMillis()): KeyStatus {
        return when {
            cooldownUntilMs > nowMs -> KeyStatus.COOLDOWN
            failedPermanently -> KeyStatus.FAILED
            isActiveIndex -> KeyStatus.ACTIVE
            else -> KeyStatus.STANDBY
        }
    }
}

enum class BmActionType {
    NONE,
    CALL_CONTACT,
    SEND_WHATSAPP,
    OPEN_YOUTUBE,
    OPEN_APP,
    SET_REMINDER,
    SAVE_MEMORY,
    SET_ALARM,
    SET_TIMER,
    TOGGLE_FLASHLIGHT,
    WEB_SEARCH,
    MAPS_NAVIGATE,
    BLOCK_WEBSITE,
    UNBLOCK_WEBSITE;

    companion object {
        fun fromRaw(raw: String?): BmActionType {
            val clean = raw.orEmpty().trim().uppercase()
            return entries.firstOrNull { it.name == clean } ?: NONE
        }
    }
}

data class BmActionParams(
    val contactName: String = "",
    val callType: String = "SIM", // SIM | WHATSAPP_VOICE | WHATSAPP_VIDEO
    val message: String = "",
    val query: String = "",
    val domain: String = "",
    val appName: String = "",
    val reminderTitle: String = "",
    val reminderCategory: String = "CUSTOM",
    val time24h: String = "",
    val delayMinutes: Int = 0,
    val durationMinutes: Int = 0,
    val state: String = "",
    val memoryFact: String = ""
)

data class BmActionStep(
    val action: BmActionType = BmActionType.NONE,
    val params: BmActionParams = BmActionParams()
)

data class BmParsedResponse(
    val thought: String = "",
    val speak: String,
    val action: BmActionType = BmActionType.NONE,
    val params: BmActionParams = BmActionParams(),
    val actions: List<BmActionStep> = emptyList()
) {
    fun effectiveSteps(): List<BmActionStep> {
        val chained = actions.filter { it.action != BmActionType.NONE }
        if (chained.isNotEmpty()) return chained
        return if (action != BmActionType.NONE) {
            listOf(BmActionStep(action = action, params = params))
        } else {
            emptyList()
        }
    }
}

data class ContactCandidate(
    val name: String,
    val phoneNumber: String
)

data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val actionBadge: String = "",
    val actionBadges: List<String> = emptyList(),
    val isOfflineFallback: Boolean = false,
    val actionType: BmActionType = BmActionType.NONE,
    val disambiguationContacts: List<ContactCandidate> = emptyList(),
    val pendingParams: BmActionParams? = null,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun displayBadges(): List<String> {
        if (actionBadges.isNotEmpty()) return actionBadges
        return if (actionBadge.isNotBlank()) listOf(actionBadge) else emptyList()
    }
}

enum class ReminderCategory {
    WATER,
    DIET,
    STUDY,
    CUSTOM;

    companion object {
        fun fromRaw(raw: String?): ReminderCategory {
            val clean = raw.orEmpty().trim().uppercase()
            return entries.firstOrNull { it.name == clean } ?: CUSTOM
        }
    }
}

enum class ReminderRecurrence {
    ONCE,
    DAILY,
    INTERVAL;

    companion object {
        fun fromRaw(raw: String?): ReminderRecurrence {
            val clean = raw.orEmpty().trim().uppercase()
            return entries.firstOrNull { it.name == clean } ?: ONCE
        }
    }
}

data class ReminderItem(
    val id: String,
    val title: String,
    val category: ReminderCategory = ReminderCategory.CUSTOM,
    val recurrence: ReminderRecurrence = ReminderRecurrence.DAILY,
    val time24h: String = "09:00",
    val intervalHours: Int = 2,
    val startHour: Int = 9,
    val endHour: Int = 22,
    val enabled: Boolean = false,
    val notes: String = "Silent notification only",
    val triggerAtMs: Long = 0L
)

data class MemoryFact(
    val id: String,
    val fact: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class BlockedWebsiteRule(
    val domain: String,
    val tempUnlockUntilMillis: Long = 0L,
    val addedAtMs: Long = System.currentTimeMillis()
)

data class DebugLogEntry(
    val id: String,
    val timestampMs: Long,
    val provider: String,
    val keyLabel: String,
    val modelId: String,
    val httpCode: Int,
    val latencyMs: Long,
    val rotationNote: String,
    val actionResult: String
)

data class PendingSafetyConfirmation(
    val id: String,
    val actionType: BmActionType,
    val params: BmActionParams,
    val previewTitle: String,
    val secondsRemaining: Int = 3
)

data class DailySummaryInfo(
    val waterGlasses: Int,
    val waterGoal: Int,
    val nextReminderTitle: String?,
    val nextReminderCountdown: String?,
    val activeDietCount: Int,
    val activeStudyCount: Int,
    val totalActiveReminders: Int
)

data class DeviceLiveContext(
    val dateTimeLabel: String,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val waterToday: Int,
    val waterGoal: Int,
    val blockedDomains: List<String>
)

data class BmAppData(
    val keys: List<ApiKeyEntry> = emptyList(),
    val activeKeyIndex: Int = 0,
    val primaryModel: String = "gemini-2.5-flash",
    val secondaryModel: String = "gemini-2.5-flash-lite",
    val tertiaryModel: String = "gemini-2.0-flash",
    val availableModels: List<String> = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.5-pro",
        "gemini-2.0-flash"
    ),
    val groqApiKey: String = "",
    val groqModel: String = "llama-3.3-70b-versatile",
    val aiRoutingMode: AiRoutingMode = AiRoutingMode.CLOUD_FIRST,
    val localLlmUseGpu: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val geminiNaturalVoiceEnabled: Boolean = false,
    val earphonesOnlyEnabled: Boolean = true,
    val quickMuted: Boolean = false,
    val confirmBeforeCallOrWhatsapp: Boolean = true,
    val autoListenAfterReply: Boolean = false,
    val waterGlassesToday: Int = 0,
    val waterGoalGlasses: Int = 8,
    val waterDateKey: String = "",
    val reminders: List<ReminderItem> = emptyList(),
    val memoryFacts: List<MemoryFact> = emptyList(),
    val chatHistory: List<ChatMessage> = emptyList(),
    val debugLogs: List<DebugLogEntry> = emptyList()
)
