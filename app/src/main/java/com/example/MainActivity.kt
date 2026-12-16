package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.BmBottomNavBar
import com.example.ui.components.BmSideNavigationRail
import com.example.ui.components.ROUTE_BM
import com.example.ui.components.ROUTE_MEMORY
import com.example.ui.components.ROUTE_REMINDERS
import com.example.ui.components.ROUTE_SETTINGS
import com.example.ui.screens.AssistantScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.RemindersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.BmSurface
import com.example.ui.theme.BmTheme
import com.example.viewmodel.BmViewModel

class MainActivity : ComponentActivity() {

    private var autoListenTriggerCounter = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        if (shouldAutoListenFromIntent(intent)) {
            autoListenTriggerCounter.intValue += 1
        }

        setContent {
            BmTheme {
                BmAppShell(autoListenTrigger = autoListenTriggerCounter.intValue)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (shouldAutoListenFromIntent(intent)) {
            autoListenTriggerCounter.intValue += 1
        }
    }

    private fun shouldAutoListenFromIntent(launchIntent: Intent?): Boolean {
        if (launchIntent == null) return false
        return launchIntent.action == Intent.ACTION_ASSIST ||
            launchIntent.getBooleanExtra(EXTRA_AUTO_LISTEN, false)
    }

    companion object {
        const val EXTRA_AUTO_LISTEN = "extra_auto_listen"
    }
}

@Composable
private fun BmAppShell(autoListenTrigger: Int) {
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
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_BM

    fun navigateToTab(route: String) {
        if (route == currentRoute) return
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Immediate voice capture when launched via ACTION_ASSIST or Quick Settings tile (EXTRA_AUTO_LISTEN)
    LaunchedEffect(autoListenTrigger) {
        if (autoListenTrigger > 0) {
            if (currentRoute != ROUTE_BM) {
                navigateToTab(ROUTE_BM)
            }
            bmViewModel.startVoiceListening()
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
                    currentRoute = currentRoute,
                    onSelectRoute = ::navigateToTab
                )
                Box(modifier = Modifier.weight(1f)) {
                    BmNavHost(
                        navController = navController,
                        uiState = uiState,
                        bmViewModel = bmViewModel,
                        onNavigateToSettings = { navigateToTab(ROUTE_SETTINGS) }
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = BmSurface,
                bottomBar = {
                    BmBottomNavBar(
                        currentRoute = currentRoute,
                        onSelectRoute = ::navigateToTab
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = innerPadding.calculateBottomPadding())
                ) {
                    BmNavHost(
                        navController = navController,
                        uiState = uiState,
                        bmViewModel = bmViewModel,
                        onNavigateToSettings = { navigateToTab(ROUTE_SETTINGS) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BmNavHost(
    navController: androidx.navigation.NavHostController,
    uiState: com.example.viewmodel.BmUiState,
    bmViewModel: BmViewModel,
    onNavigateToSettings: () -> Unit
) {
    NavHost(
        navController = navController,
        startDestination = ROUTE_BM,
        modifier = Modifier.fillMaxSize()
    ) {
        composable(ROUTE_BM) {
            AssistantScreen(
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
        }
        composable(ROUTE_REMINDERS) {
            RemindersScreen(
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
        }
        composable(ROUTE_MEMORY) {
            MemoryScreen(
                state = uiState,
                onAddFact = bmViewModel::addMemoryFact,
                onUpdateFact = bmViewModel::updateMemoryFact,
                onDeleteFact = bmViewModel::deleteMemoryFact,
                onClearDebugLogs = bmViewModel::clearDebugLogs
            )
        }
        composable(ROUTE_SETTINGS) {
            SettingsScreen(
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
}
