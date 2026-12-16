package com.example.viewmodel

import android.Manifest
import android.app.AlarmManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.accessibility.BMAccessibilityService
import com.example.actions.ActionExecutionOutcome
import com.example.actions.ActionExecutor
import com.example.ai.BmAiEngine
import com.example.ai.KeyTestResult
import com.example.ai.LocalEmbeddedLlmEngine
import com.example.ai.LocalModelStatus
import com.example.ai.OfflineCommandRouter
import com.example.ai.OfflineRouteOutcome
import com.example.data.AiRoutingMode
import com.example.data.ApiKeyEntry
import com.example.data.BackupImportResult
import com.example.data.BlockedWebsiteRule
import com.example.data.BlockedWebsitesStore
import com.example.data.BmActionParams
import com.example.data.BmActionStep
import com.example.data.BmActionType
import com.example.data.BmAppData
import com.example.data.BmLocalStore
import com.example.data.BmParsedResponse
import com.example.data.ChatMessage
import com.example.data.ContactCandidate
import com.example.data.DailySummaryInfo
import com.example.data.DebugLogEntry
import com.example.data.DeviceLiveContext
import com.example.data.MemoryFact
import com.example.data.OrbState
import com.example.data.PendingSafetyConfirmation
import com.example.data.ReminderCategory
import com.example.data.ReminderItem
import com.example.data.ReminderRecurrence
import com.example.reminders.ReminderScheduler
import com.example.voice.AudioRouteMonitor
import com.example.voice.BMWakeWordService
import com.example.voice.VoiceManager
import com.example.voice.WakeAudioCoordinator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PermissionsStatus(
    val micGranted: Boolean = false,
    val contactsGranted: Boolean = false,
    val callGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val exactAlarmGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val batteryIgnored: Boolean = false,
    val isDefaultAssistant: Boolean = false
)

data class BmUiState(
    val appData: BmAppData = BmAppData(),
    val orbState: OrbState = OrbState.IDLE,
    val voiceRmsNormalized: Float = 0f,
    val partialTranscript: String = "",
    val bannerNotice: String? = null,
    val earphonesConnected: Boolean = false,
    val permissions: PermissionsStatus = PermissionsStatus(),
    val keyTestResults: Map<String, KeyTestResult> = emptyMap(),
    val isTestingKey: Boolean = false,
    val isFetchingModels: Boolean = false,
    val modelsFetchMessage: String? = null,
    val focusSecondsRemaining: Int = 25 * 60,
    val focusTotalSeconds: Int = 25 * 60,
    val focusRunning: Boolean = false,
    val pendingSafetyConfirmation: PendingSafetyConfirmation? = null,
    val hapticPulseCounter: Int = 0,
    val blockedWebsites: List<BlockedWebsiteRule> = emptyList(),
    val localModelStatus: LocalModelStatus = LocalModelStatus(),
    val wakeServiceRunning: Boolean = false
)

class BmViewModel(
    appContext: Context
) : ViewModel() {

    private val context = appContext.applicationContext
    private val store = BmLocalStore.getInstance(context)
    private val blockedWebsitesStore = BlockedWebsitesStore.getInstance(context)
    private val localLlmEngine = LocalEmbeddedLlmEngine.getInstance(context)
    private val aiEngine = BmAiEngine()
    private val actionExecutor = ActionExecutor(context)

    private val _uiState = MutableStateFlow(
        BmUiState(
            appData = store.data.value,
            blockedWebsites = blockedWebsitesStore.rules.value,
            localModelStatus = localLlmEngine.status.value,
            wakeServiceRunning = WakeAudioCoordinator.wakeServiceRunning.value
        )
    )
    val uiState: StateFlow<BmUiState> = _uiState.asStateFlow()

    private var focusTimerJob: Job? = null
    private var safetyCountdownJob: Job? = null
    private var autoListenJob: Job? = null
    private var pendingSafetyTargetMessageId: String? = null
    private var isAutoListenFollowUpSession = false

    private val voiceManager: VoiceManager = VoiceManager(
        context = context,
        aiEngine = aiEngine,
        scope = viewModelScope,
        onListeningChanged = { listening ->
            _uiState.update { state ->
                val nextOrb = when {
                    listening -> OrbState.LISTENING
                    state.orbState == OrbState.LISTENING -> OrbState.IDLE
                    else -> state.orbState
                }
                state.copy(
                    orbState = nextOrb,
                    voiceRmsNormalized = if (!listening) 0f else state.voiceRmsNormalized,
                    partialTranscript = if (!listening) "" else state.partialTranscript
                )
            }
        },
        onReadyHapticCue = {
            emitHapticPulse()
        },
        onRmsNormalized = { rms ->
            _uiState.update { it.copy(voiceRmsNormalized = rms) }
        },
        onPartialResult = { partial ->
            _uiState.update { it.copy(partialTranscript = partial) }
        },
        onFinalResult = { spokenText ->
            isAutoListenFollowUpSession = false
            _uiState.update { it.copy(partialTranscript = "", voiceRmsNormalized = 0f) }
            sendCommand(spokenText)
        },
        onSpeechError = { err, isSilentTimeout ->
            val wasFollowUp = isAutoListenFollowUpSession
            isAutoListenFollowUpSession = false
            if (wasFollowUp && isSilentTimeout) {
                _uiState.update { it.copy(orbState = OrbState.IDLE, partialTranscript = "", voiceRmsNormalized = 0f) }
            } else {
                _uiState.update {
                    it.copy(
                        bannerNotice = err,
                        orbState = OrbState.IDLE,
                        partialTranscript = "",
                        voiceRmsNormalized = 0f
                    )
                }
            }
        },
        onSpeakingChanged = { speaking, finishedNaturally ->
            _uiState.update { state ->
                val nextOrb = when {
                    speaking -> OrbState.SPEAKING
                    state.orbState == OrbState.SPEAKING -> OrbState.IDLE
                    else -> state.orbState
                }
                state.copy(orbState = nextOrb)
            }
            if (!speaking && finishedNaturally) {
                maybeTriggerAutoListenFollowUp()
            }
        }
    )

    init {
        ReminderScheduler.ensureChannel(context)
        ReminderScheduler.rescheduleAll(context, store.data.value.reminders)
        refreshPermissions()

        viewModelScope.launch {
            store.data.collect { data ->
                _uiState.update { it.copy(appData = data) }
            }
        }

        viewModelScope.launch {
            blockedWebsitesStore.rules.collect { rules ->
                _uiState.update { it.copy(blockedWebsites = rules) }
            }
        }

        viewModelScope.launch {
            localLlmEngine.status.collect { modelStatus ->
                _uiState.update { it.copy(localModelStatus = modelStatus) }
            }
        }

        viewModelScope.launch {
            WakeAudioCoordinator.wakeServiceRunning.collect { running ->
                _uiState.update { it.copy(wakeServiceRunning = running) }
            }
        }

        viewModelScope.launch {
            AudioRouteMonitor.observeEarphonesConnected(context).collect { connected ->
                _uiState.update { it.copy(earphonesConnected = connected) }
            }
        }

        if (store.data.value.wakeWordEnabled &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) {
            BMWakeWordService.start(context)
        }
    }

    private fun emitHapticPulse() {
        _uiState.update { it.copy(hapticPulseCounter = it.hapticPulseCounter + 1) }
    }

    private fun maybeTriggerAutoListenFollowUp() {
        val data = store.data.value
        val earphonesReady = _uiState.value.earphonesConnected
        val allowedByPrivacy = earphonesReady || (!data.earphonesOnlyEnabled && !data.quickMuted)
        if (!data.autoListenAfterReply || !allowedByPrivacy || data.quickMuted) return
        if (_uiState.value.pendingSafetyConfirmation != null) return

        autoListenJob?.cancel()
        autoListenJob = viewModelScope.launch {
            delay(500L)
            if (_uiState.value.orbState == OrbState.IDLE &&
                store.data.value.autoListenAfterReply &&
                !store.data.value.quickMuted
            ) {
                isAutoListenFollowUpSession = true
                voiceManager.startListening()
            }
        }
    }

    private fun buildLiveContext(appData: BmAppData): DeviceLiveContext {
        val dateStr = SimpleDateFormat("EEEE, dd MMM yyyy, HH:mm", Locale.US).format(Date())
        var batteryPct = -1
        var isCharging = false
        try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            batteryPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            val batteryStatus = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (batteryStatus != null) {
                if (batteryPct < 0) {
                    val level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level >= 0 && scale > 0) {
                        batteryPct = (level * 100) / scale
                    }
                }
                val status = batteryStatus.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
        } catch (_: Exception) {
        }

        return DeviceLiveContext(
            dateTimeLabel = dateStr,
            batteryPercent = batteryPct.coerceIn(-1, 100),
            isCharging = isCharging,
            waterToday = appData.waterGlassesToday,
            waterGoal = appData.waterGoalGlasses,
            blockedDomains = blockedWebsitesStore.activeBlockedDomains()
        )
    }

    fun getDailySummary(): DailySummaryInfo =
        ReminderScheduler.computeDailySummary(_uiState.value.appData)

    fun refreshPermissions() {
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val contacts = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        val call = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val exactAlarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.canScheduleExactAlarms()
        } else {
            true
        }
        val accessibility = BMAccessibilityService.isEnabled(context)
        val batteryIgnored = try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } catch (_: Exception) {
            false
        }
        val defaultAssistant = checkIsDefaultAssistant()

        _uiState.update {
            it.copy(
                permissions = PermissionsStatus(
                    micGranted = mic,
                    contactsGranted = contacts,
                    callGranted = call,
                    notificationsGranted = notifications,
                    exactAlarmGranted = exactAlarm,
                    accessibilityEnabled = accessibility,
                    batteryIgnored = batteryIgnored,
                    isDefaultAssistant = defaultAssistant
                )
            )
        }
    }

    private fun checkIsDefaultAssistant(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                    if (rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) return true
                }
            } catch (_: Exception) {
            }
        }
        return try {
            val setting = Settings.Secure.getString(context.contentResolver, "assistant").orEmpty()
            if (setting.contains(context.packageName)) return true
            val resolved = context.packageManager.resolveActivity(
                Intent(Intent.ACTION_ASSIST),
                PackageManager.MATCH_DEFAULT_ONLY
            )
            resolved?.activityInfo?.packageName == context.packageName
        } catch (_: Exception) {
            false
        }
    }

    private fun isDeviceOnline(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    fun toggleMic() {
        autoListenJob?.cancel()
        isAutoListenFollowUpSession = false
        val currentOrb = _uiState.value.orbState
        if (currentOrb == OrbState.LISTENING) {
            voiceManager.stopListening()
        } else {
            voiceManager.startListening()
        }
    }

    fun startVoiceListening() {
        autoListenJob?.cancel()
        isAutoListenFollowUpSession = false
        voiceManager.startListening()
    }

    fun stopVoiceListening() {
        autoListenJob?.cancel()
        isAutoListenFollowUpSession = false
        voiceManager.stopListening()
    }

    fun dismissBanner() {
        _uiState.update { it.copy(bannerNotice = null) }
    }

    fun toggleQuickMute() {
        val updated = store.update { current ->
            current.copy(quickMuted = !current.quickMuted)
        }
        if (updated.quickMuted) {
            autoListenJob?.cancel()
            voiceManager.stopSpeaking()
        }
    }

    fun sendCommand(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isBlank()) return

        autoListenJob?.cancel()
        voiceManager.stopSpeaking()
        cancelSafetyCountdown(silent = true)

        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = prompt
        )
        val snapshotBeforeCall = store.update { current ->
            current.copy(chatHistory = current.chatHistory + userMsg)
        }

        // Exact local Daily Summary check
        val localRoute = OfflineCommandRouter.parse(prompt)
        if (localRoute is OfflineRouteOutcome.DailySummary) {
            val summary = ReminderScheduler.computeDailySummary(snapshotBeforeCall)
            val briefing = ReminderScheduler.formatDailySummaryHinglish(summary)
            val msg = ChatMessage(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = briefing,
                actionBadge = "✓ Daily Briefing • ${summary.waterGlasses}/${summary.waterGoal} water",
                actionBadges = listOf("✓ Daily Briefing • ${summary.waterGlasses}/${summary.waterGoal} water"),
                isOfflineFallback = !isDeviceOnline()
            )
            val afterSave = store.update { current ->
                current.copy(chatHistory = current.chatHistory + msg)
            }
            emitHapticPulse()
            speakAssistantReply(briefing, afterSave)
            return
        }

        val routingMode = snapshotBeforeCall.aiRoutingMode
        val hasLocalModel = localLlmEngine.hasModelFile()
        val isOnline = isDeviceOnline()
        val hasCloudKey = snapshotBeforeCall.keys.isNotEmpty() || snapshotBeforeCall.groqApiKey.isNotBlank()

        // Fast zero-latency offline routing if no local LLM and no cloud path available
        if (!hasLocalModel && (!isOnline || !hasCloudKey)) {
            if (handleOfflineFallback(localRoute, prompt, reason = if (!isOnline) "No Internet" else "No API Key")) {
                return
            }
        }

        _uiState.update { it.copy(orbState = OrbState.THINKING, bannerNotice = null) }

        val liveContext = buildLiveContext(snapshotBeforeCall)
        val systemPrompt = aiEngine.buildJarvisSystemPrompt(snapshotBeforeCall.memoryFacts, liveContext)

        viewModelScope.launch {
            val accumulatedLogs = mutableListOf<DebugLogEntry>()
            var resolvedParsed: BmParsedResponse? = null
            var updatedKeys = snapshotBeforeCall.keys
            var newActiveKeyIdx = snapshotBeforeCall.activeKeyIndex
            var lastErrorMsg: String? = null
            var resolvedViaLocalGemma = false

            // 1. LOCAL_FIRST tries on-device Gemma first
            if (routingMode == AiRoutingMode.LOCAL_FIRST && hasLocalModel) {
                val localResult = tryLocalGemma(systemPrompt, prompt)
                accumulatedLogs.add(localResult.log)
                if (localResult.parsed != null) {
                    resolvedParsed = localResult.parsed
                    resolvedViaLocalGemma = true
                }
            }

            // 2. Try Cloud (Gemini multi-key pool -> Groq backup) if needed & online
            if (resolvedParsed == null && isOnline && hasCloudKey) {
                val cloudOutcome = aiEngine.sendCommand(
                    userPrompt = prompt,
                    appData = snapshotBeforeCall,
                    liveContext = liveContext,
                    onKeyRotated = { newIndex, keyLabel ->
                        store.update { cur -> cur.copy(activeKeyIndex = newIndex) }
                        _uiState.update { it.copy(bannerNotice = "Rotated to $keyLabel") }
                    }
                )
                accumulatedLogs.addAll(cloudOutcome.logsToAppend)
                updatedKeys = cloudOutcome.updatedKeys
                newActiveKeyIdx = cloudOutcome.newActiveKeyIndex
                lastErrorMsg = cloudOutcome.errorMessage
                resolvedParsed = cloudOutcome.response
            }

            // 3. CLOUD_FIRST falls back to on-device Gemma if cloud failed or offline
            if (resolvedParsed == null && routingMode == AiRoutingMode.CLOUD_FIRST && hasLocalModel) {
                val localResult = tryLocalGemma(systemPrompt, prompt)
                accumulatedLogs.add(localResult.log)
                if (localResult.parsed != null) {
                    resolvedParsed = localResult.parsed
                    resolvedViaLocalGemma = true
                }
            }

            // 4. Final fallback: OfflineCommandRouter
            if (resolvedParsed == null) {
                store.update { current ->
                    current.copy(
                        keys = updatedKeys,
                        activeKeyIndex = newActiveKeyIdx,
                        debugLogs = current.debugLogs + accumulatedLogs
                    )
                }
                if (handleOfflineFallback(localRoute, prompt, reason = "Layer-4 Offline Fallback")) {
                    _uiState.update { it.copy(orbState = OrbState.IDLE) }
                    return@launch
                }

                val errText = lastErrorMsg ?: when {
                    !isOnline && !hasLocalModel ->
                        "Offline ho aur local Gemma model imported nahi hai. Settings mein Gemma model import karo ya internet on karo."
                    !hasCloudKey && !hasLocalModel ->
                        "Settings mein Gemini API key add karo ya offline Gemma model import karo."
                    else ->
                        "Saare AI layers busy ya fail ho gaye. Thodi der baad try karo."
                }
                val errMsg = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    text = errText,
                    actionBadge = "⚠ AI Unavailable",
                    actionBadges = listOf("⚠ AI Unavailable")
                )
                store.update { current ->
                    current.copy(chatHistory = current.chatHistory + errMsg)
                }
                _uiState.update { it.copy(orbState = OrbState.IDLE, bannerNotice = errText) }
                return@launch
            }

            processParsedAiResponse(
                parsed = resolvedParsed,
                updatedKeys = updatedKeys,
                newActiveKeyIndex = newActiveKeyIdx,
                logsToAppend = accumulatedLogs,
                isOfflineFallback = resolvedViaLocalGemma && !isOnline,
                isLocalGemmaOrigin = resolvedViaLocalGemma
            )
        }
    }

    private data class LocalGemmaAttempt(
        val parsed: BmParsedResponse?,
        val log: DebugLogEntry
    )

    private suspend fun tryLocalGemma(
        systemPrompt: String,
        userPrompt: String
    ): LocalGemmaAttempt {
        val useGpu = store.data.value.localLlmUseGpu
        val start = SystemClock.elapsedRealtime()
        val result = localLlmEngine.generateJsonReply(systemPrompt, userPrompt, useGpu = useGpu)
        val latency = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
        return result.fold(
            onSuccess = { raw ->
                val parsed = aiEngine.parseStructuredJson(raw)
                val note = if (parsed.thought.isNotBlank()) {
                    "Thought: ${parsed.thought.take(90)}"
                } else {
                    if (useGpu) "On-Device GPU OK" else "On-Device CPU OK"
                }
                LocalGemmaAttempt(
                    parsed = parsed,
                    log = DebugLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        provider = "LocalGemma",
                        keyLabel = if (useGpu) "On-Device GPU" else "On-Device CPU",
                        modelId = "gemma-4-litertlm",
                        httpCode = 200,
                        latencyMs = latency,
                        rotationNote = note,
                        actionResult = "Parsed JSON"
                    )
                )
            },
            onFailure = { err ->
                LocalGemmaAttempt(
                    parsed = null,
                    log = DebugLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        provider = "LocalGemma",
                        keyLabel = if (useGpu) "On-Device GPU" else "On-Device CPU",
                        modelId = "gemma-4-litertlm",
                        httpCode = 0,
                        latencyMs = latency,
                        rotationNote = err.localizedMessage?.take(80) ?: "Inference error",
                        actionResult = "Failed"
                    )
                )
            }
        )
    }

    private fun handleOfflineFallback(
        localRoute: OfflineRouteOutcome,
        originalPrompt: String,
        reason: String
    ): Boolean {
        return when (localRoute) {
            is OfflineRouteOutcome.WaterIncrement -> {
                val nextCount = store.incrementWaterGlass()
                val reply = "Paani log ho gaya! Aaj $nextCount/${store.data.value.waterGoalGlasses} glasses ho gaye."
                val badges = listOf("Offline Mode • Local Command", "✓ Water logged ($nextCount)")
                val msg = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    text = reply,
                    actionBadge = badges.last(),
                    actionBadges = badges,
                    isOfflineFallback = true
                )
                val saved = store.update { current ->
                    current.copy(
                        chatHistory = current.chatHistory + msg,
                        debugLogs = current.debugLogs + DebugLogEntry(
                            id = UUID.randomUUID().toString(),
                            timestampMs = System.currentTimeMillis(),
                            provider = "OfflineRouter",
                            keyLabel = "Local",
                            modelId = reason,
                            httpCode = 0,
                            latencyMs = 1L,
                            rotationNote = originalPrompt.take(40),
                            actionResult = "Water +1"
                        )
                    )
                }
                emitHapticPulse()
                _uiState.update { it.copy(orbState = OrbState.IDLE) }
                speakAssistantReply(reply, saved)
                true
            }
            is OfflineRouteOutcome.ActionCommand -> {
                val parsed = localRoute.parsed
                val logEntry = DebugLogEntry(
                    id = UUID.randomUUID().toString(),
                    timestampMs = System.currentTimeMillis(),
                    provider = "OfflineRouter",
                    keyLabel = "Local",
                    modelId = reason,
                    httpCode = 0,
                    latencyMs = 1L,
                    rotationNote = parsed.thought.ifBlank { "Zero-latency offline match" },
                    actionResult = parsed.action.name
                )
                processParsedAiResponse(
                    parsed = parsed,
                    updatedKeys = store.data.value.keys,
                    newActiveKeyIndex = store.data.value.activeKeyIndex,
                    logsToAppend = listOf(logEntry),
                    isOfflineFallback = true
                )
                true
            }
            is OfflineRouteOutcome.DailySummary -> true
            is OfflineRouteOutcome.NotMatched -> false
        }
    }

    private fun processParsedAiResponse(
        parsed: BmParsedResponse,
        updatedKeys: List<ApiKeyEntry>,
        newActiveKeyIndex: Int,
        logsToAppend: List<DebugLogEntry>,
        isOfflineFallback: Boolean = false,
        isLocalGemmaOrigin: Boolean = false
    ) {
        val steps = parsed.effectiveSteps()
        val badges = mutableListOf<String>()
        if (isLocalGemmaOrigin) {
            badges.add("On-Device Gemma")
        } else if (isOfflineFallback) {
            badges.add("Offline Mode • Local Command")
        }

        var disambiguationCandidates: List<ContactCandidate> = emptyList()
        var disambiguationAction: BmActionType = BmActionType.NONE
        var disambiguationParams: BmActionParams? = null
        var gatedStepForSafety: BmActionStep? = null

        val safetyEnabled = store.data.value.confirmBeforeCallOrWhatsapp
        val memorySnapshot = store.data.value.memoryFacts

        for (step in steps) {
            val isSafetyGated = safetyEnabled &&
                (step.action == BmActionType.CALL_CONTACT || step.action == BmActionType.SEND_WHATSAPP)

            if (isSafetyGated && gatedStepForSafety == null) {
                gatedStepForSafety = step
                val targetName = step.params.contactName.ifBlank { "contact" }
                badges.add(
                    if (step.action == BmActionType.SEND_WHATSAPP) {
                        "⏳ Waiting 3s confirm for WhatsApp ($targetName)"
                    } else {
                        val label = when (step.params.callType.uppercase(Locale.US)) {
                            "WHATSAPP_VIDEO" -> "WA Video Call"
                            "WHATSAPP_VOICE" -> "WA Call"
                            else -> "Call"
                        }
                        "⏳ Waiting 3s confirm for $label ($targetName)"
                    }
                )
                continue
            }

            val outcome = actionExecutor.execute(
                action = step.action,
                params = step.params,
                memoryFacts = memorySnapshot,
                onSaveMemory = { factText -> addMemoryFactInternal(factText) },
                onSaveReminder = { item -> addAndScheduleReminderInternal(item) }
            )
            when (outcome) {
                is ActionExecutionOutcome.Executed -> {
                    badges.add(outcome.badge)
                }
                is ActionExecutionOutcome.NeedsDisambiguation -> {
                    badges.add(outcome.badge)
                    disambiguationCandidates = outcome.candidates
                    disambiguationAction = outcome.actionType
                    disambiguationParams = outcome.params
                }
                is ActionExecutionOutcome.InfoOnly -> Unit
            }
        }

        if (badges.any { it.startsWith("✓") }) {
            emitHapticPulse()
        }

        val primaryBadge = badges.firstOrNull { it.startsWith("✓") || it.startsWith("⚠") || it.startsWith("⏳") }
            ?: badges.firstOrNull().orEmpty()
        val actionSummary = if (badges.isEmpty()) "Conversation only" else badges.joinToString(" | ")
        val thoughtSuffix = if (parsed.thought.isNotBlank()) " | Thought: ${parsed.thought.take(90)}" else ""

        val enrichedLogs = if (logsToAppend.isNotEmpty()) {
            val last = logsToAppend.last().let { entry ->
                val note = if (entry.rotationNote.startsWith("Thought:") || thoughtSuffix.isBlank()) {
                    entry.rotationNote
                } else {
                    "${entry.rotationNote}$thoughtSuffix"
                }
                entry.copy(rotationNote = note, actionResult = actionSummary)
            }
            logsToAppend.dropLast(1) + last
        } else {
            emptyList()
        }

        val assistantMsgId = UUID.randomUUID().toString()
        val assistantMsg = ChatMessage(
            id = assistantMsgId,
            isUser = false,
            text = parsed.speak,
            actionBadge = primaryBadge,
            actionBadges = badges,
            isOfflineFallback = isOfflineFallback || isLocalGemmaOrigin,
            actionType = disambiguationAction,
            disambiguationContacts = disambiguationCandidates,
            pendingParams = disambiguationParams
        )

        val afterSave = store.update { current ->
            current.copy(
                keys = updatedKeys,
                activeKeyIndex = newActiveKeyIndex,
                chatHistory = current.chatHistory + assistantMsg,
                debugLogs = current.debugLogs + enrichedLogs
            )
        }

        _uiState.update { it.copy(orbState = OrbState.IDLE) }

        if (gatedStepForSafety != null) {
            startSafetyCountdown(assistantMsgId, gatedStepForSafety)
        }

        speakAssistantReply(parsed.speak, afterSave)
    }

    private fun startSafetyCountdown(messageId: String, step: BmActionStep) {
        safetyCountdownJob?.cancel()
        pendingSafetyTargetMessageId = messageId

        val targetName = step.params.contactName.ifBlank { "Contact" }
        val previewTitle = when (step.action) {
            BmActionType.SEND_WHATSAPP -> {
                val msgSnippet = step.params.message.take(45)
                if (msgSnippet.isNotBlank()) "Sending WhatsApp to $targetName: \"$msgSnippet\""
                else "Opening WhatsApp to $targetName"
            }
            BmActionType.CALL_CONTACT -> when (step.params.callType.uppercase(Locale.US)) {
                "WHATSAPP_VIDEO" -> "WhatsApp Video calling $targetName"
                "WHATSAPP_VOICE" -> "WhatsApp Voice calling $targetName"
                else -> "Calling $targetName"
            }
            else -> targetName
        }

        val confirmation = PendingSafetyConfirmation(
            id = UUID.randomUUID().toString(),
            actionType = step.action,
            params = step.params,
            previewTitle = previewTitle,
            secondsRemaining = 3
        )
        _uiState.update { it.copy(pendingSafetyConfirmation = confirmation) }

        safetyCountdownJob = viewModelScope.launch {
            for (sec in 3 downTo 1) {
                _uiState.update { state ->
                    state.copy(
                        pendingSafetyConfirmation = state.pendingSafetyConfirmation?.copy(secondsRemaining = sec)
                    )
                }
                delay(1000L)
            }
            executePendingSafetyAction()
        }
    }

    fun confirmSafetyNow() {
        safetyCountdownJob?.cancel()
        executePendingSafetyAction()
    }

    fun cancelSafetyCountdown(silent: Boolean = false) {
        safetyCountdownJob?.cancel()
        safetyCountdownJob = null
        val targetMsgId = pendingSafetyTargetMessageId
        pendingSafetyTargetMessageId = null
        val hadPending = _uiState.value.pendingSafetyConfirmation != null
        _uiState.update { it.copy(pendingSafetyConfirmation = null) }

        if (hadPending && !silent && targetMsgId != null) {
            replaceCountdownBadgeOnMessage(targetMsgId, "✕ Cancelled by user")
        }
    }

    private fun executePendingSafetyAction() {
        val pending = _uiState.value.pendingSafetyConfirmation ?: return
        val targetMsgId = pendingSafetyTargetMessageId
        safetyCountdownJob?.cancel()
        safetyCountdownJob = null
        pendingSafetyTargetMessageId = null
        _uiState.update { it.copy(pendingSafetyConfirmation = null) }

        val outcome = actionExecutor.execute(
            action = pending.actionType,
            params = pending.params,
            memoryFacts = store.data.value.memoryFacts,
            onSaveMemory = { addMemoryFactInternal(it) },
            onSaveReminder = { addAndScheduleReminderInternal(it) }
        )

        if (targetMsgId != null) {
            when (outcome) {
                is ActionExecutionOutcome.Executed -> {
                    emitHapticPulse()
                    replaceCountdownBadgeOnMessage(targetMsgId, outcome.badge)
                }
                is ActionExecutionOutcome.NeedsDisambiguation -> {
                    store.update { current ->
                        current.copy(
                            chatHistory = current.chatHistory.map { msg ->
                                if (msg.id == targetMsgId) {
                                    val updatedBadges = msg.displayBadges()
                                        .filterNot { it.startsWith("⏳") } + outcome.badge
                                    msg.copy(
                                        actionBadge = outcome.badge,
                                        actionBadges = updatedBadges,
                                        actionType = outcome.actionType,
                                        disambiguationContacts = outcome.candidates,
                                        pendingParams = outcome.params
                                    )
                                } else msg
                            }
                        )
                    }
                }
                is ActionExecutionOutcome.InfoOnly -> Unit
            }
        }
    }

    private fun replaceCountdownBadgeOnMessage(messageId: String, replacementBadge: String) {
        store.update { current ->
            current.copy(
                chatHistory = current.chatHistory.map { msg ->
                    if (msg.id == messageId) {
                        val updatedBadges = msg.displayBadges()
                            .filterNot { it.startsWith("⏳") } + replacementBadge
                        msg.copy(
                            actionBadge = replacementBadge,
                            actionBadges = updatedBadges
                        )
                    } else msg
                }
            )
        }
    }

    private fun speakAssistantReply(text: String, appData: BmAppData) {
        val activeKeyString = appData.keys.getOrNull(appData.activeKeyIndex)?.key.orEmpty()
        voiceManager.speakReply(
            text = text,
            geminiNaturalVoiceEnabled = appData.geminiNaturalVoiceEnabled,
            activeGeminiKey = activeKeyString,
            earphonesOnlyEnabled = appData.earphonesOnlyEnabled,
            quickMuted = appData.quickMuted
        )
    }

    fun selectDisambiguationCandidate(messageId: String, candidate: ContactCandidate) {
        val msg = store.data.value.chatHistory.firstOrNull { it.id == messageId } ?: return
        val params = msg.pendingParams ?: return
        val result = actionExecutor.executeWithSelectedCandidate(msg.actionType, params, candidate)
        val badge = when (result) {
            is ActionExecutionOutcome.Executed -> {
                emitHapticPulse()
                result.badge
            }
            else -> "✓ Done"
        }
        store.update { current ->
            current.copy(
                chatHistory = current.chatHistory.map { item ->
                    if (item.id == messageId) {
                        val updatedBadges = item.displayBadges()
                            .filterNot { it.startsWith("Pick contact") } + badge
                        item.copy(
                            actionBadge = badge,
                            actionBadges = updatedBadges,
                            disambiguationContacts = emptyList(),
                            pendingParams = null
                        )
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun clearChatHistory() {
        cancelSafetyCountdown(silent = true)
        store.update { it.copy(chatHistory = emptyList()) }
    }

    // =========================================================================
    // Chrome Web Guard (Blocked Websites)
    // =========================================================================

    fun addBlockedWebsite(domain: String) {
        blockedWebsitesStore.addBlockedWebsite(domain)
        emitHapticPulse()
    }

    fun removeBlockedWebsite(domain: String) {
        blockedWebsitesStore.removeBlockedWebsite(domain)
    }

    fun grantWebGuardTempPass(domain: String, minutes: Int = 10) {
        blockedWebsitesStore.grantTempPass(domain, minutes)
        emitHapticPulse()
    }

    // =========================================================================
    // Offline Gemma Model & Routing + Wake Word Service
    // =========================================================================

    fun importLocalGemmaModel(uri: Uri) {
        viewModelScope.launch {
            val res = localLlmEngine.importModelFromUri(uri)
            if (res.isSuccess) {
                // Confirmed Decision 1: auto-switch to LOCAL_FIRST immediately after importing Gemma model
                store.update { it.copy(aiRoutingMode = AiRoutingMode.LOCAL_FIRST) }
                _uiState.update {
                    it.copy(bannerNotice = "Gemma 4 (.litertlm) imported! Switched to Local First (Offline Brain + Gemini Voice).")
                }
                emitHapticPulse()
            } else {
                _uiState.update {
                    it.copy(bannerNotice = res.exceptionOrNull()?.localizedMessage ?: "Model import failed.")
                }
            }
        }
    }

    fun deleteLocalGemmaModel() {
        viewModelScope.launch {
            localLlmEngine.deleteModel()
            if (store.data.value.aiRoutingMode == AiRoutingMode.LOCAL_FIRST) {
                store.update { it.copy(aiRoutingMode = AiRoutingMode.CLOUD_FIRST) }
            }
            _uiState.update { it.copy(bannerNotice = "Offline Gemma 4 model deleted.") }
        }
    }

    fun setAiRoutingMode(mode: AiRoutingMode) {
        if (mode == AiRoutingMode.LOCAL_FIRST && !localLlmEngine.hasModelFile()) {
            _uiState.update {
                it.copy(bannerNotice = "Import a Gemma 4 (.litertlm) model first to use Local First mode.")
            }
            return
        }
        store.update { it.copy(aiRoutingMode = mode) }
    }

    fun toggleLocalGemmaGpu(enabled: Boolean) {
        store.update { it.copy(localLlmUseGpu = enabled) }
        viewModelScope.launch {
            localLlmEngine.unloadModel()
        }
    }

    fun toggleWakeWordMode(enabled: Boolean) {
        if (enabled) {
            val micGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!micGranted) {
                store.update { it.copy(wakeWordEnabled = false) }
                _uiState.update { it.copy(bannerNotice = "Grant Microphone permission first to enable 'Hey BM' wake mode.") }
                return
            }
            store.update { it.copy(wakeWordEnabled = true) }
            BMWakeWordService.start(context)
        } else {
            store.update { it.copy(wakeWordEnabled = false) }
            BMWakeWordService.stop(context)
        }
    }

    // =========================================================================
    // Key Pool & Model Management
    // =========================================================================

    fun addApiKey(label: String, rawKey: String) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isBlank()) return
        store.update { current ->
            if (current.keys.size >= 10) return@update current
            val cleanLabel = label.trim().ifBlank { "Key ${current.keys.size + 1}" }
            val newEntry = ApiKeyEntry(
                id = UUID.randomUUID().toString(),
                label = cleanLabel,
                key = cleanKey
            )
            current.copy(keys = current.keys + newEntry)
        }
    }

    fun updateApiKey(id: String, label: String, rawKey: String) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isBlank()) return
        store.update { current ->
            current.copy(
                keys = current.keys.map { k ->
                    if (k.id == id) {
                        k.copy(
                            label = label.trim().ifBlank { k.label },
                            key = cleanKey,
                            cooldownUntilMs = 0L,
                            failedPermanently = false
                        )
                    } else k
                }
            )
        }
    }

    fun deleteApiKey(id: String) {
        store.update { current ->
            val filtered = current.keys.filterNot { it.id == id }
            current.copy(
                keys = filtered,
                activeKeyIndex = if (filtered.isEmpty()) 0 else current.activeKeyIndex.coerceIn(0, filtered.lastIndex)
            )
        }
    }

    fun moveApiKey(id: String, delta: Int) {
        store.update { current ->
            val list = current.keys.toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx == -1) return@update current
            val targetIdx = (idx + delta).coerceIn(0, list.lastIndex)
            if (targetIdx == idx) return@update current
            val activeId = list.getOrNull(current.activeKeyIndex)?.id
            val item = list.removeAt(idx)
            list.add(targetIdx, item)
            val newActiveIdx = list.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
            current.copy(keys = list, activeKeyIndex = newActiveIdx)
        }
    }

    fun selectActiveKey(index: Int) {
        store.update { current ->
            if (current.keys.isEmpty()) return@update current
            current.copy(activeKeyIndex = index.coerceIn(0, current.keys.lastIndex))
        }
    }

    fun testActiveKey() {
        val data = store.data.value
        val activeEntry = data.keys.getOrNull(data.activeKeyIndex) ?: run {
            _uiState.update { it.copy(bannerNotice = "Add a Gemini API key first.") }
            return
        }
        testKeyById(activeEntry.id)
    }

    fun testKeyById(keyId: String) {
        val data = store.data.value
        val entry = data.keys.firstOrNull { it.id == keyId } ?: return
        _uiState.update { it.copy(isTestingKey = true) }

        viewModelScope.launch {
            val result = aiEngine.testKey(entry.key, data.primaryModel)
            store.update { current ->
                current.copy(
                    keys = current.keys.map { k ->
                        if (k.id == keyId) {
                            k.copy(
                                lastHttpCode = result.httpCode,
                                lastLatencyMs = result.latencyMs,
                                cooldownUntilMs = if (result.httpCode == 429) System.currentTimeMillis() + 60_000L else 0L,
                                failedPermanently = result.httpCode == 401
                            )
                        } else k
                    },
                    debugLogs = current.debugLogs + DebugLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        provider = "Gemini",
                        keyLabel = entry.label,
                        modelId = data.primaryModel,
                        httpCode = result.httpCode,
                        latencyMs = result.latencyMs,
                        rotationNote = "Manual Key Test",
                        actionResult = result.message
                    )
                )
            }
            _uiState.update { state ->
                state.copy(
                    isTestingKey = false,
                    keyTestResults = state.keyTestResults + (keyId to result)
                )
            }
        }
    }

    fun updateModels(primary: String, secondary: String, tertiary: String) {
        store.update { current ->
            current.copy(
                primaryModel = primary.trim().ifBlank { current.primaryModel },
                secondaryModel = secondary.trim().ifBlank { current.secondaryModel },
                tertiaryModel = tertiary.trim().ifBlank { current.tertiaryModel }
            )
        }
    }

    fun fetchAvailableModels() {
        val data = store.data.value
        val activeKey = data.keys.getOrNull(data.activeKeyIndex)?.key.orEmpty()
        _uiState.update { it.copy(isFetchingModels = true, modelsFetchMessage = null) }
        viewModelScope.launch {
            val res = aiEngine.fetchAvailableModels(activeKey)
            if (res.success && res.models.isNotEmpty()) {
                store.update { current ->
                    current.copy(availableModels = res.models)
                }
            }
            _uiState.update {
                it.copy(
                    isFetchingModels = false,
                    modelsFetchMessage = res.message
                )
            }
        }
    }

    fun updateGroqConfig(apiKey: String, model: String) {
        store.update { current ->
            current.copy(
                groqApiKey = apiKey.trim(),
                groqModel = model.trim().ifBlank { "llama-3.3-70b-versatile" }
            )
        }
    }

    fun toggleGeminiNaturalVoice(enabled: Boolean) {
        store.update { it.copy(geminiNaturalVoiceEnabled = enabled) }
    }

    fun toggleEarphonesOnly(enabled: Boolean) {
        store.update { it.copy(earphonesOnlyEnabled = enabled) }
    }

    fun toggleConfirmBeforeCallOrWhatsapp(enabled: Boolean) {
        store.update { it.copy(confirmBeforeCallOrWhatsapp = enabled) }
    }

    fun toggleAutoListenAfterReply(enabled: Boolean) {
        store.update { it.copy(autoListenAfterReply = enabled) }
    }

    // =========================================================================
    // Backup Export / Merge Import
    // =========================================================================

    fun exportBackupJson(includeApiKeys: Boolean): String =
        store.exportBackupJson(includeApiKeys)

    fun importBackupJson(rawJson: String): BackupImportResult {
        val res = store.importBackupJson(rawJson)
        if (res.success) {
            ReminderScheduler.rescheduleAll(context, store.data.value.reminders)
        }
        return res
    }

    // =========================================================================
    // Reminders, Water Tracker & Built-In Focus Timer
    // =========================================================================

    fun incrementWaterGlass() {
        store.incrementWaterGlass()
        emitHapticPulse()
    }

    fun toggleReminder(id: String) {
        val updated = store.update { current ->
            current.copy(
                reminders = current.reminders.map { item ->
                    if (item.id == id) item.copy(enabled = !item.enabled) else item
                }
            )
        }
        updated.reminders.firstOrNull { it.id == id }?.let { toggled ->
            ReminderScheduler.scheduleReminder(context, toggled)
        }
    }

    fun updateReminderTime(id: String, time24h: String) {
        val parts = time24h.trim().split(":")
        val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: return
        val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: return
        val formatted = "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
        val updated = store.update { current ->
            current.copy(
                reminders = current.reminders.map { item ->
                    if (item.id == id) {
                        item.copy(time24h = formatted, notes = "Daily at $formatted • Silent")
                    } else item
                }
            )
        }
        updated.reminders.firstOrNull { it.id == id }?.let { item ->
            if (item.enabled) ReminderScheduler.scheduleReminder(context, item)
        }
    }

    fun updateWaterSchedule(id: String, startHour: Int, endHour: Int, intervalHours: Int) {
        val sH = startHour.coerceIn(5, 21)
        val eH = endHour.coerceIn(sH + 1, 23)
        val interval = intervalHours.coerceIn(1, 6)
        val updated = store.update { current ->
            current.copy(
                reminders = current.reminders.map { item ->
                    if (item.id == id) {
                        item.copy(
                            startHour = sH,
                            endHour = eH,
                            intervalHours = interval,
                            notes = "Every $interval hr${if (interval > 1) "s" else ""} • ${sH}:00 - ${eH}:00"
                        )
                    } else item
                }
            )
        }
        updated.reminders.firstOrNull { it.id == id }?.let { item ->
            if (item.enabled) ReminderScheduler.scheduleReminder(context, item)
        }
    }

    fun addReminder(
        title: String,
        category: ReminderCategory,
        recurrence: ReminderRecurrence,
        time24h: String,
        intervalHours: Int
    ) {
        val cleanTitle = title.trim().ifBlank { "Silent Reminder" }
        val cleanTime = time24h.trim().ifBlank { "09:00" }
        val notes = when (recurrence) {
            ReminderRecurrence.INTERVAL -> "Every $intervalHours hrs • 9 AM - 10 PM"
            ReminderRecurrence.DAILY -> "Daily at $cleanTime • Silent"
            ReminderRecurrence.ONCE -> "One-time at $cleanTime • Silent"
        }
        val item = ReminderItem(
            id = UUID.randomUUID().toString(),
            title = cleanTitle,
            category = category,
            recurrence = recurrence,
            time24h = cleanTime,
            intervalHours = intervalHours.coerceIn(1, 12),
            startHour = 9,
            endHour = 22,
            enabled = true,
            notes = notes
        )
        addAndScheduleReminderInternal(item)
    }

    private fun addAndScheduleReminderInternal(item: ReminderItem) {
        store.update { current ->
            current.copy(reminders = current.reminders + item)
        }
        ReminderScheduler.scheduleReminder(context, item)
    }

    fun deleteReminder(id: String) {
        ReminderScheduler.cancelReminder(context, id)
        store.update { current ->
            current.copy(reminders = current.reminders.filterNot { it.id == id })
        }
    }

    fun setFocusDurationMinutes(minutes: Int) {
        focusTimerJob?.cancel()
        val secs = minutes.coerceIn(5, 120) * 60
        _uiState.update {
            it.copy(
                focusSecondsRemaining = secs,
                focusTotalSeconds = secs,
                focusRunning = false
            )
        }
    }

    fun toggleFocusTimerRunning() {
        val currentlyRunning = _uiState.value.focusRunning
        if (currentlyRunning) {
            focusTimerJob?.cancel()
            _uiState.update { it.copy(focusRunning = false) }
        } else {
            val remaining = if (_uiState.value.focusSecondsRemaining <= 0) {
                _uiState.value.focusTotalSeconds
            } else {
                _uiState.value.focusSecondsRemaining
            }
            _uiState.update {
                it.copy(focusSecondsRemaining = remaining, focusRunning = true)
            }
            focusTimerJob?.cancel()
            focusTimerJob = viewModelScope.launch {
                while (_uiState.value.focusRunning && _uiState.value.focusSecondsRemaining > 0) {
                    delay(1000L)
                    _uiState.update { state ->
                        val next = (state.focusSecondsRemaining - 1).coerceAtLeast(0)
                        state.copy(
                            focusSecondsRemaining = next,
                            focusRunning = next > 0
                        )
                    }
                }
            }
        }
    }

    fun resetFocusTimer() {
        focusTimerJob?.cancel()
        _uiState.update {
            it.copy(
                focusSecondsRemaining = it.focusTotalSeconds,
                focusRunning = false
            )
        }
    }

    // =========================================================================
    // Personal Memory & Debug Logs
    // =========================================================================

    fun addMemoryFact(factText: String) {
        addMemoryFactInternal(factText)
    }

    private fun addMemoryFactInternal(factText: String) {
        val clean = factText.trim()
        if (clean.isBlank()) return
        store.update { current ->
            val duplicate = current.memoryFacts.any { it.fact.equals(clean, ignoreCase = true) }
            if (duplicate) return@update current
            current.copy(
                memoryFacts = current.memoryFacts + MemoryFact(
                    id = UUID.randomUUID().toString(),
                    fact = clean
                )
            )
        }
    }

    fun updateMemoryFact(id: String, newText: String) {
        val clean = newText.trim()
        if (clean.isBlank()) return
        store.update { current ->
            current.copy(
                memoryFacts = current.memoryFacts.map {
                    if (it.id == id) it.copy(fact = clean, updatedAtMs = System.currentTimeMillis()) else it
                }
            )
        }
    }

    fun deleteMemoryFact(id: String) {
        store.update { current ->
            current.copy(memoryFacts = current.memoryFacts.filterNot { it.id == id })
        }
    }

    fun clearDebugLogs() {
        store.update { it.copy(debugLogs = emptyList()) }
    }

    override fun onCleared() {
        focusTimerJob?.cancel()
        safetyCountdownJob?.cancel()
        autoListenJob?.cancel()
        voiceManager.release()
        super.onCleared()
    }
}
