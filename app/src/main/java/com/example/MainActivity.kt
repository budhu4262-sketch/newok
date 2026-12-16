package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.MainTab
import com.example.ui.components.BmBottomNavBar
import com.example.ui.components.BmSideNavigationRail
import com.example.ui.screens.AssistantScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.RemindersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.BmSurface
import com.example.ui.theme.BmTheme
import com.example.viewmodel.BmUiState
import com.example.viewmodel.BmViewModel

class MainActivity : ComponentActivity() {

    private var externalLaunchCounter = mutableIntStateOf(0)
    private var pendingAutoListen = mutableStateOf(false)
    private var pendingDirectCommand = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        handleExternalIntent(intent)

        setContent {
            BmTheme {
                BmAppShell(
                    externalLaunchCounter = externalLaunchCounter.intValue,
                    autoListenRequested = pendingAutoListen.value,
                    directCommandRequested = pendingDirectCommand.value,
                    onConsumeExternalTrigger = {
                        pendingAutoListen.value = false
                        pendingDirectCommand.value = ""
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExternalIntent(intent)
    }

    private fun handleExternalIntent(launchIntent: Intent?) {
        if (launchIntent == null) return
        val isAssist = launchIntent.action == Intent.ACTION_ASSIST
        val autoListen = launchIntent.getBooleanExtra(EXTRA_AUTO_LISTEN, false)
        val fromWakeWord = launchIntent.getBooleanExtra(EXTRA_FROM_WAKE_WORD, false)
        val directCmd = launchIntent.getStringExtra(EXTRA_DIRECT_COMMAND)?.trim().orEmpty()

        if (isAssist || autoListen || fromWakeWord || directCmd.isNotBlank()) {
            pendingDirectCommand.value = directCmd
            pendingAutoListen.value = (isAssist || autoListen || fromWakeWord) && directCmd.isBlank()
            externalLaunchCounter.intValue += 1
        }
    }

    companion object {
        const val EXTRA_AUTO_LISTEN = "extra_auto_listen"
        const val EXTRA_FROM_WAKE_WORD = "extra_from_wake_word"
        const val EXTRA_DIRECT_COMMAND = "extra_direct_command"
    }
}

@Composable
private fun BmAppShell(
    externalLaunchCounter: Int,
    autoListenRequested: Boolean,
    directCommandRequested: String,
    onConsumeExternalTrigger: () -> Unit
) {
    val bmViewModel: BmViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                BmViewModel(appContext = app.applicationContext)
            }
        }
    )

    val uiState by bmViewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(MainTab.BM) }

    BackHandler(enabled = currentTab != MainTab.BM) {
        currentTab = MainTab.BM
    }

    // Immediate reset to BM tab + voice capture or direct command on Quick Settings / ASSIST / Wake Word
    LaunchedEffect(externalLaunchCounter) {
        if (externalLaunchCounter > 0) {
            currentTab = MainTab.BM
            when {
                directCommandRequested.isNotBlank() -> bmViewModel.sendCommand(directCommandRequested)
                autoListenRequested -> bmViewModel.startVoiceListening()
            }
            onConsumeExternalTrigger()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(BmSurface)
    ) {
        val useNavigationRail = maxWidth >= 600.dp

        if (useNavigationRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                BmSideNavigationRail(
                    currentTab = currentTab,
                    onSelectTab = { currentTab = it }
                )
                Box(modifier = Modifier.weight(1f)) {
                    BmTabContent(
                        currentTab = currentTab,
                        uiState = uiState,
                        bmViewModel = bmViewModel,
                        onNavigateToSettings = { currentTab = MainTab.SETTINGS }
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = BmSurface,
                bottomBar = {
                    BmBottomNavBar(
                        currentTab = currentTab,
                        onSelectTab = { currentTab = it }
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = innerPadding.calculateBottomPadding())
                ) {
                    BmTabContent(
                        currentTab = currentTab,
                        uiState = uiState,
                        bmViewModel = bmViewModel,
                        onNavigateToSettings = { currentTab = MainTab.SETTINGS }
                    )
                }
            }
        }
    }
}

@Composable
private fun BmTabContent(
    currentTab: MainTab,
    uiState: BmUiState,
    bmViewModel: BmViewModel,
    onNavigateToSettings: () -> Unit
) {
    when (currentTab) {
        MainTab.BM -> AssistantScreen(
            state = uiState,
            onMicClick = bmViewModel::toggleMic,
            onSendCommand = bmViewModel::sendCommand,
            onSelectCandidate = bmViewModel::selectDisambiguationCandidate,
            onConfirmSafetyNow = bmViewModel::confirmSafetyNow,
            onCancelSafetyCountdown = { bmViewModel.cancelSafetyCountdown(silent = false) },
            onToggleQuickMute = bmViewModel::toggleQuickMute,
            onClearChatHistory = bmViewModel::clearChatHistory,
            onQuickWaterPlusOne = bmViewModel::incrementWaterGlass,
            onDismissBanner = bmViewModel::dismissBanner,
            onNavigateToSettings = onNavigateToSettings
        )

        MainTab.REMINDERS -> RemindersScreen(
            state = uiState,
            onIncrementWater = bmViewModel::incrementWaterGlass,
            onToggleReminder = bmViewModel::toggleReminder,
            onUpdateReminderTime = bmViewModel::updateReminderTime,
            onUpdateWaterSchedule = bmViewModel::updateWaterSchedule,
            onAddReminder = bmViewModel::addReminder,
            onDeleteReminder = bmViewModel::deleteReminder,
            onSetFocusMinutes = bmViewModel::setFocusDurationMinutes,
            onToggleFocusRunning = bmViewModel::toggleFocusTimerRunning,
            onResetFocusTimer = bmViewModel::resetFocusTimer
        )

        MainTab.MEMORY -> MemoryScreen(
            state = uiState,
            onAddFact = bmViewModel::addMemoryFact,
            onUpdateFact = bmViewModel::updateMemoryFact,
            onDeleteFact = bmViewModel::deleteMemoryFact,
            onAddBlockedWebsite = bmViewModel::addBlockedWebsite,
            onGrantWebGuardTempPass = { bmViewModel.grantWebGuardTempPass(it, 10) },
            onRemoveBlockedWebsite = bmViewModel::removeBlockedWebsite,
            onClearDebugLogs = bmViewModel::clearDebugLogs
        )

        MainTab.SETTINGS -> SettingsScreen(
            state = uiState,
            onAddKey = bmViewModel::addApiKey,
            onEditKey = bmViewModel::updateApiKey,
            onDeleteKey = bmViewModel::deleteApiKey,
            onMoveKey = bmViewModel::moveApiKey,
            onSelectActiveKey = bmViewModel::selectActiveKey,
            onTestActiveKey = bmViewModel::testActiveKey,
            onUpdateModels = bmViewModel::updateModels,
            onFetchModels = bmViewModel::fetchAvailableModels,
            onSaveGroqConfig = bmViewModel::updateGroqConfig,
            onImportGemmaModel = bmViewModel::importLocalGemmaModel,
            onDeleteGemmaModel = bmViewModel::deleteLocalGemmaModel,
            onSelectAiRoutingMode = bmViewModel::setAiRoutingMode,
            onToggleLocalGemmaGpu = bmViewModel::toggleLocalGemmaGpu,
            onToggleWakeWordMode = bmViewModel::toggleWakeWordMode,
            onToggleNaturalVoice = bmViewModel::toggleGeminiNaturalVoice,
            onToggleEarphonesOnly = bmViewModel::toggleEarphonesOnly,
            onToggleConfirmSafety = bmViewModel::toggleConfirmBeforeCallOrWhatsapp,
            onToggleAutoListenAfterReply = bmViewModel::toggleAutoListenAfterReply,
            onExportBackupJson = bmViewModel::exportBackupJson,
            onImportBackupJson = bmViewModel::importBackupJson,
            onRefreshPermissions = bmViewModel::refreshPermissions
        )
    }
}
