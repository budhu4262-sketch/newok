package com.example.ui.screens

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ai.LocalEmbeddedLlmEngine
import com.example.data.AiRoutingMode
import com.example.data.ApiKeyEntry
import com.example.data.BackupImportResult
import com.example.data.KeyStatus
import com.example.ui.components.BmGlassCard
import com.example.ui.components.BmToggleSwitch
import com.example.ui.theme.BmAmber
import com.example.ui.theme.BmError
import com.example.ui.theme.BmOnPrimary
import com.example.ui.theme.BmOnSurface
import com.example.ui.theme.BmOnSurfaceVariant
import com.example.ui.theme.BmOutline
import com.example.ui.theme.BmPrimary
import com.example.ui.theme.BmSecondary
import com.example.ui.theme.BmSuccess
import com.example.ui.theme.BmSurface
import com.example.ui.theme.BmSurfaceContainer
import com.example.ui.theme.MonoSmallStyle
import com.example.viewmodel.BmUiState

@Composable
fun SettingsScreen(
    state: BmUiState,
    onAddKey: (label: String, key: String) -> Unit,
    onEditKey: (id: String, label: String, key: String) -> Unit,
    onDeleteKey: (String) -> Unit,
    onMoveKey: (id: String, delta: Int) -> Unit,
    onSelectActiveKey: (Int) -> Unit,
    onTestActiveKey: () -> Unit,
    onUpdateModels: (primary: String, secondary: String, tertiary: String) -> Unit,
    onFetchModels: () -> Unit,
    onSaveGroqConfig: (key: String, model: String) -> Unit,
    onImportGemmaModel: (Uri) -> Unit,
    onDeleteGemmaModel: () -> Unit,
    onSelectAiRoutingMode: (AiRoutingMode) -> Unit,
    onToggleLocalGemmaGpu: (Boolean) -> Unit,
    onToggleWakeWordMode: (Boolean) -> Unit,
    onToggleNaturalVoice: (Boolean) -> Unit,
    onToggleEarphonesOnly: (Boolean) -> Unit,
    onToggleConfirmSafety: (Boolean) -> Unit,
    onToggleAutoListenAfterReply: (Boolean) -> Unit,
    onExportBackupJson: (includeApiKeys: Boolean) -> String,
    onImportBackupJson: (rawJson: String) -> BackupImportResult,
    onRefreshPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboard = LocalClipboardManager.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onRefreshPermissions()
    }
    val wakeMicLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onRefreshPermissions()
        if (granted) {
            onToggleWakeWordMode(true)
        }
    }
    val modelPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            onImportGemmaModel(uri)
        }
    }
    val contactsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onRefreshPermissions()
    }
    val callLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onRefreshPermissions()
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onRefreshPermissions()
    }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRefreshPermissions()
    }

    var showAddKeyDialog by remember { mutableStateOf(false) }
    var editingKeyEntry by remember { mutableStateOf<ApiKeyEntry?>(null) }

    var primaryModel by remember(state.appData.primaryModel) { mutableStateOf(state.appData.primaryModel) }
    var secondaryModel by remember(state.appData.secondaryModel) { mutableStateOf(state.appData.secondaryModel) }
    var tertiaryModel by remember(state.appData.tertiaryModel) { mutableStateOf(state.appData.tertiaryModel) }

    var groqKey by remember(state.appData.groqApiKey) { mutableStateOf(state.appData.groqApiKey) }
    var groqModel by remember(state.appData.groqModel) { mutableStateOf(state.appData.groqModel) }
    var showGroqKey by remember { mutableStateOf(false) }

    var includeApiKeysInBackup by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var backupFeedback by remember { mutableStateOf<String?>(null) }
    var backupFeedbackError by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BmSurface)
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.displayLarge,
                        color = BmOnSurface,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.settings_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BmOnSurfaceVariant
                    )
                }
            }

            // 0. Inbuilt Offline AI (Gemma On-Device)
            item {
                val modelStatus = state.localModelStatus
                val statusLabel = when {
                    modelStatus.isImporting -> "Importing Gemma 4 Model…"
                    modelStatus.isLoaded -> "Gemma 4 Loaded • Ready Offline"
                    modelStatus.hasModelFile ->
                        "Gemma 4 Ready (${LocalEmbeddedLlmEngine.formatSizeMb(modelStatus.modelSizeBytes)}) • Ready Offline"
                    else -> "No .litertlm Model Imported"
                }
                val statusColor = when {
                    modelStatus.isImporting -> BmPrimary
                    modelStatus.hasModelFile -> BmSuccess
                    else -> BmAmber
                }

                BmGlassCard(borderColor = BmSecondary.copy(alpha = 0.55f)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Memory, contentDescription = null, tint = BmSecondary)
                                Text(
                                    text = stringResource(R.string.section_offline_gemma),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = BmOnSurface
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = statusColor.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = statusLabel,
                                style = MonoSmallStyle,
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }

                        if (modelStatus.isImporting) {
                            LinearProgressIndicator(
                                progress = { modelStatus.importProgress },
                                color = BmPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                                enabled = !modelStatus.isImporting,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BmSecondary,
                                    contentColor = BmOnSurface
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("import_gemma_btn")
                            ) {
                                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Import Gemma 4 Model (.litertlm)", maxLines = 1)
                            }

                            if (modelStatus.hasModelFile) {
                                OutlinedButton(
                                    onClick = onDeleteGemmaModel,
                                    enabled = !modelStatus.isImporting,
                                    border = BorderStroke(1.dp, BmError.copy(alpha = 0.6f)),
                                    modifier = Modifier.testTag("delete_gemma_btn")
                                ) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete Model File", tint = BmError)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Use GPU Acceleration (Experimental)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = BmOnSurface
                                )
                                Text(
                                    text = if (state.appData.localLlmUseGpu) {
                                        "Backend: GPU (OpenCL) • Faster on supported GPUs"
                                    } else {
                                        "Backend: CPU (Default) • Most stable across devices"
                                    },
                                    style = MonoSmallStyle,
                                    color = BmOnSurfaceVariant
                                )
                            }
                            BmToggleSwitch(
                                checked = state.appData.localLlmUseGpu,
                                onCheckedChange = onToggleLocalGemmaGpu,
                                contentDescriptionText = "Toggle GPU Acceleration",
                                testTagName = "toggle_gemma_gpu"
                            )
                        }

                        Text(
                            text = "AI Brain Routing Mode (Voice stays independent):",
                            style = MonoSmallStyle,
                            color = BmOnSurfaceVariant
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AiRoutingMode.entries.forEach { mode ->
                                val selected = state.appData.aiRoutingMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectAiRoutingMode(mode) },
                                    label = {
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = BmPrimary.copy(alpha = 0.2f),
                                        selectedLabelColor = BmPrimary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("routing_mode_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            // 1. Gemini API Key Pool
            item {
                BmGlassCard(borderColor = BmPrimary.copy(alpha = 0.45f)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.Key, contentDescription = null, tint = BmPrimary)
                                Text(
                                    text = "${stringResource(R.string.section_api_pool)} (${state.appData.keys.size}/10)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = BmOnSurface
                                )
                            }
                            if (state.appData.keys.size < 10) {
                                Button(
                                    onClick = { showAddKeyDialog = true },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BmPrimary,
                                        contentColor = BmOnPrimary
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("add_api_key_btn")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.btn_add_key))
                                }
                            }
                        }

                        if (state.appData.keys.isEmpty()) {
                            Text(
                                text = "No Gemini keys added yet. Tap Add Key to paste your key locally.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = BmOnSurfaceVariant
                            )
                        } else {
                            state.appData.keys.forEachIndexed { index, entry ->
                                val isActive = index == state.appData.activeKeyIndex
                                val status = entry.effectiveStatus(isActive)
                                val statusColor = when (status) {
                                    KeyStatus.ACTIVE -> BmSuccess
                                    KeyStatus.COOLDOWN -> BmAmber
                                    KeyStatus.FAILED -> BmError
                                    KeyStatus.STANDBY -> BmOnSurfaceVariant
                                }
                                val testResult = state.keyTestResults[entry.id]

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = BmSurface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isActive) BmPrimary.copy(alpha = 0.65f) else BmOutline
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectActiveKey(index) }
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(statusColor)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${entry.label} • ${status.name}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = if (isActive) BmPrimary else BmOnSurface
                                                )
                                                Text(
                                                    text = entry.masked(),
                                                    style = MonoSmallStyle,
                                                    color = BmOnSurfaceVariant
                                                )
                                            }
                                            IconButton(
                                                onClick = { onMoveKey(entry.id, -1) },
                                                enabled = index > 0
                                            ) {
                                                Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up", tint = BmOnSurfaceVariant)
                                            }
                                            IconButton(
                                                onClick = { onMoveKey(entry.id, 1) },
                                                enabled = index < state.appData.keys.lastIndex
                                            ) {
                                                Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down", tint = BmOnSurfaceVariant)
                                            }
                                            IconButton(onClick = { editingKeyEntry = entry }) {
                                                Icon(Icons.Filled.Edit, contentDescription = "Edit key", tint = BmOnSurfaceVariant)
                                            }
                                            IconButton(onClick = { onDeleteKey(entry.id) }) {
                                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete key", tint = BmError)
                                            }
                                        }
                                        if (testResult != null) {
                                            Text(
                                                text = testResult.message,
                                                style = MonoSmallStyle,
                                                color = if (testResult.success) BmSuccess else BmError,
                                                modifier = Modifier.padding(top = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = onTestActiveKey,
                                enabled = !state.isTestingKey,
                                border = BorderStroke(1.dp, BmPrimary.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("test_active_key_btn")
                            ) {
                                if (state.isTestingKey) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = BmPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                } else {
                                    Icon(Icons.Filled.Speed, contentDescription = null, tint = BmPrimary)
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(stringResource(R.string.btn_test_active_key), color = BmPrimary)
                            }
                        }
                    }
                }
            }

            // 2. Model Fallback Chain
            item {
                BmGlassCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.section_model_fallback),
                            style = MaterialTheme.typography.titleMedium,
                            color = BmOnSurface
                        )
                        OutlinedTextField(
                            value = primaryModel,
                            onValueChange = { primaryModel = it },
                            label = { Text("Primary Model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = secondaryModel,
                            onValueChange = { secondaryModel = it },
                            label = { Text("Secondary Model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tertiaryModel,
                            onValueChange = { tertiaryModel = it },
                            label = { Text("Tertiary Model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (state.appData.availableModels.isNotEmpty()) {
                            Text(
                                text = "Tap chip to set Primary:",
                                style = MonoSmallStyle,
                                color = BmOnSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.appData.availableModels.take(8).forEach { m ->
                                    Surface(
                                        onClick = {
                                            primaryModel = m
                                            onUpdateModels(m, secondaryModel, tertiaryModel)
                                        },
                                        shape = CircleShape,
                                        color = BmSurface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (primaryModel == m) BmPrimary else BmOutline
                                        )
                                    ) {
                                        Text(
                                            text = m,
                                            style = MonoSmallStyle,
                                            color = if (primaryModel == m) BmPrimary else BmOnSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onFetchModels,
                                enabled = !state.isFetchingModels,
                                border = BorderStroke(1.dp, BmOutline),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (state.isFetchingModels) "Fetching…" else stringResource(R.string.btn_fetch_models),
                                    maxLines = 1
                                )
                            }
                            Button(
                                onClick = { onUpdateModels(primaryModel, secondaryModel, tertiaryModel) },
                                colors = ButtonDefaults.buttonColors(containerColor = BmPrimary, contentColor = BmOnPrimary)
                            ) {
                                Text("Save Chain")
                            }
                        }

                        if (!state.modelsFetchMessage.isNullOrBlank()) {
                            Text(
                                text = state.modelsFetchMessage,
                                style = MonoSmallStyle,
                                color = BmPrimary
                            )
                        }
                    }
                }
            }

            // 3. Optional Backup Provider (Groq)
            item {
                BmGlassCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.section_groq_backup),
                            style = MaterialTheme.typography.titleMedium,
                            color = BmOnSurface
                        )
                        OutlinedTextField(
                            value = groqKey,
                            onValueChange = { groqKey = it },
                            label = { Text("Groq API Key (gsk_...)") },
                            singleLine = true,
                            visualTransformation = if (showGroqKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                TextButton(onClick = { showGroqKey = !showGroqKey }) {
                                    Text(if (showGroqKey) "Hide" else "Show", color = BmPrimary)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = groqModel,
                            onValueChange = { groqModel = it },
                            label = { Text("Groq Model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onSaveGroqConfig(groqKey, groqModel) },
                            colors = ButtonDefaults.buttonColors(containerColor = BmSecondary, contentColor = BmOnSurface),
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Save Groq Backup")
                        }
                    }
                }
            }

            // 4. Voice & Public Privacy Shield
            item {
                BmGlassCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Headphones, contentDescription = null, tint = BmPrimary)
                            Text(
                                text = stringResource(R.string.section_voice_privacy),
                                style = MaterialTheme.typography.titleMedium,
                                color = BmOnSurface
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Gemini Natural Voice", style = MaterialTheme.typography.labelLarge, color = BmOnSurface)
                                Text(
                                    text = "Uses gemini-2.5-flash-preview-tts (3s timeout -> Android TTS fallback)",
                                    style = MonoSmallStyle,
                                    color = BmOnSurfaceVariant
                                )
                            }
                            BmToggleSwitch(
                                checked = state.appData.geminiNaturalVoiceEnabled,
                                onCheckedChange = onToggleNaturalVoice,
                                contentDescriptionText = "Toggle Gemini Natural Voice",
                                testTagName = "toggle_gemini_voice"
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Public Privacy Shield", style = MaterialTheme.typography.labelLarge, color = BmOnSurface)
                                Text(
                                    text = "Speak only when Bluetooth/wired earphones are connected",
                                    style = MonoSmallStyle,
                                    color = BmOnSurfaceVariant
                                )
                            }
                            BmToggleSwitch(
                                checked = state.appData.earphonesOnlyEnabled,
                                onCheckedChange = onToggleEarphonesOnly,
                                contentDescriptionText = "Toggle Speak Only on Earphones",
                                testTagName = "toggle_earphones_only"
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = BmSurface,
                            border = BorderStroke(1.dp, BmOutline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (state.earphonesConnected) {
                                    "Audio Route: Earphones / Bluetooth Connected"
                                } else {
                                    "Audio Route: Phone Speaker (Silent Shield will mute voice if enabled)"
                                },
                                style = MonoSmallStyle,
                                color = if (state.earphonesConnected) BmSuccess else BmOnSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            // 5. Safety & Hands-Free Mode (v2)
            item {
                BmGlassCard(borderColor = BmAmber.copy(alpha = 0.4f)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Shield, contentDescription = null, tint = BmAmber)
                            Text(
                                text = stringResource(R.string.section_safety_voice),
                                style = MaterialTheme.typography.titleMedium,
                                color = BmOnSurface
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "3-Second Cancel Countdown Before Call/WhatsApp",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = BmOnSurface
                                )
                                Text(
                                    text = "Shows inline Cancel / Send Now card so misheard commands never fire",
                                    style = MonoSmallStyle,
                                    color = BmOnSurfaceVariant
                                )
                            }
                            BmToggleSwitch(
                                checked = state.appData.confirmBeforeCallOrWhatsapp,
                                onCheckedChange = onToggleConfirmSafety,
                                contentDescriptionText = "Toggle 3-Second Cancel Countdown",
                                testTagName = "toggle_safety_countdown"
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-Listen After BM Speaks",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = BmOnSurface
                                )
                                Text(
                                    text = "Resumes mic 500ms after reply (auto-stops after 1 silent timeout)",
                                    style = MonoSmallStyle,
                                    color = BmOnSurfaceVariant
                                )
                            }
                            BmToggleSwitch(
                                checked = state.appData.autoListenAfterReply,
                                onCheckedChange = onToggleAutoListenAfterReply,
                                contentDescriptionText = "Toggle Auto-Listen After BM Speaks",
                                testTagName = "toggle_auto_listen"
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Mic,
                                        contentDescription = null,
                                        tint = if (state.wakeServiceRunning) BmSuccess else BmOnSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.section_wake_word),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = BmOnSurface
                                    )
                                }
                                Text(
                                    text = if (state.wakeServiceRunning) {
                                        "Active offline: \"Hey BM\", \"OK BM\", \"Hello BM\", \"BM sun\""
                                    } else {
                                        "100% offline mic foreground listener (uses extra battery when ON)"
                                    },
                                    style = MonoSmallStyle,
                                    color = if (state.wakeServiceRunning) BmSuccess else BmOnSurfaceVariant
                                )
                            }
                            BmToggleSwitch(
                                checked = state.appData.wakeWordEnabled,
                                onCheckedChange = { enable ->
                                    if (enable && !state.permissions.micGranted) {
                                        wakeMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        onToggleWakeWordMode(enable)
                                    }
                                },
                                contentDescriptionText = "Toggle Hey BM Wake-Word Mode",
                                testTagName = "toggle_wake_word"
                            )
                        }
                    }
                }
            }

            // 6. Backup & Restore Vault (v2)
            item {
                BmGlassCard(borderColor = BmPrimary.copy(alpha = 0.4f)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Backup, contentDescription = null, tint = BmPrimary)
                            Text(
                                text = stringResource(R.string.section_backup_vault),
                                style = MaterialTheme.typography.titleMedium,
                                color = BmOnSurface
                            )
                        }

                        Text(
                            text = "Back up Memory, Reminders, Water Goal, Models, and Preferences to portable JSON.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BmOnSurfaceVariant
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { includeApiKeysInBackup = !includeApiKeysInBackup }
                        ) {
                            Checkbox(
                                checked = includeApiKeysInBackup,
                                onCheckedChange = { includeApiKeysInBackup = it },
                                colors = CheckboxDefaults.colors(checkedColor = BmPrimary)
                            )
                            Text(
                                text = "Include API Keys in Export",
                                style = MaterialTheme.typography.bodyMedium,
                                color = BmOnSurface
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val json = onExportBackupJson(includeApiKeysInBackup)
                                    clipboard.setText(AnnotatedString(json))
                                    backupFeedbackError = false
                                    backupFeedback = "Backup JSON copied to clipboard."
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BmPrimary,
                                    contentColor = BmOnPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_backup_copy_btn")
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Export (Copy JSON)", maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = {
                                    val json = onExportBackupJson(includeApiKeysInBackup)
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "BM Assistant Backup JSON")
                                        putExtra(Intent.EXTRA_TEXT, json)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share BM Backup"))
                                    }
                                },
                                border = BorderStroke(1.dp, BmOutline)
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = "Share JSON", tint = BmPrimary)
                            }
                        }

                        OutlinedButton(
                            onClick = { showImportDialog = true },
                            border = BorderStroke(1.dp, BmSecondary.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("import_backup_btn")
                        ) {
                            Icon(Icons.Filled.ContentPaste, contentDescription = null, tint = BmSecondary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import BM Backup (Paste JSON)", color = BmSecondary)
                        }

                        if (!backupFeedback.isNullOrBlank()) {
                            Text(
                                text = backupFeedback.orEmpty(),
                                style = MonoSmallStyle,
                                color = if (backupFeedbackError) BmError else BmSuccess
                            )
                        }
                    }
                }
            }

            // 7. Permissions & Reliability Hub
            item {
                val p = state.permissions
                BmGlassCard(borderColor = BmSecondary.copy(alpha = 0.4f)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Security, contentDescription = null, tint = BmSecondary)
                            Text(
                                text = stringResource(R.string.section_permissions_hub),
                                style = MaterialTheme.typography.titleMedium,
                                color = BmOnSurface
                            )
                        }

                        PermissionRow(
                            title = "Microphone (Voice Input)",
                            granted = p.micGranted,
                            actionLabel = "Grant",
                            onAction = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                        )
                        PermissionRow(
                            title = "Contacts (Call & WhatsApp lookup)",
                            granted = p.contactsGranted,
                            actionLabel = "Grant",
                            onAction = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) }
                        )
                        PermissionRow(
                            title = "Phone Call (Direct ACTION_CALL)",
                            granted = p.callGranted,
                            actionLabel = "Grant",
                            onAction = { callLauncher.launch(Manifest.permission.CALL_PHONE) }
                        )
                        PermissionRow(
                            title = "Notifications (Silent Reminders)",
                            granted = p.notificationsGranted,
                            actionLabel = "Grant",
                            onAction = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    }
                                    runCatching { context.startActivity(i) }
                                }
                            }
                        )
                        PermissionRow(
                            title = "Exact Alarms (On-time Reminders)",
                            granted = p.exactAlarmGranted,
                            actionLabel = "Open",
                            onAction = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    val i = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    runCatching { context.startActivity(i) }
                                }
                            }
                        )
                        PermissionRow(
                            title = "Accessibility (WhatsApp Auto-Send)",
                            granted = p.accessibilityEnabled,
                            actionLabel = "Enable",
                            onAction = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                            }
                        )
                        PermissionRow(
                            title = "Unrestricted Battery (Background)",
                            granted = p.batteryIgnored,
                            actionLabel = "Allow",
                            onAction = {
                                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                runCatching { context.startActivity(intent) }.onFailure {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                    }
                                }
                            }
                        )
                        PermissionRow(
                            title = "Default Digital Assistant",
                            granted = p.isDefaultAssistant,
                            actionLabel = "Set",
                            onAction = {
                                var launchedRole = false
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    val rm = context.getSystemService(RoleManager::class.java)
                                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                                        roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
                                        launchedRole = true
                                    }
                                }
                                if (!launchedRole) {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showAddKeyDialog) {
        KeyEditorDialog(
            title = "Add Gemini API Key",
            initialLabel = "Key ${state.appData.keys.size + 1}",
            initialKey = "",
            onDismiss = { showAddKeyDialog = false },
            onSave = { lbl, key ->
                onAddKey(lbl, key)
                showAddKeyDialog = false
            }
        )
    }

    editingKeyEntry?.let { target ->
        KeyEditorDialog(
            title = "Edit Gemini Key",
            initialLabel = target.label,
            initialKey = target.key,
            onDismiss = { editingKeyEntry = null },
            onSave = { lbl, key ->
                onEditKey(target.id, lbl, key)
                editingKeyEntry = null
            }
        )
    }

    if (showImportDialog) {
        var jsonInput by remember {
            mutableStateOf(clipboard.getText()?.text.orEmpty())
        }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = BmSurfaceContainer,
            title = { Text("Import BM Backup JSON", color = BmOnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Merges backup into existing Memory facts and Reminders.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BmOnSurfaceVariant
                    )
                    OutlinedTextField(
                        value = jsonInput,
                        onValueChange = { jsonInput = it },
                        label = { Text("Paste BM Backup JSON") },
                        maxLines = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val res = onImportBackupJson(jsonInput)
                        backupFeedbackError = !res.success
                        backupFeedback = res.message
                        if (res.success) showImportDialog = false
                    },
                    enabled = jsonInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = BmPrimary, contentColor = BmOnPrimary)
                ) {
                    Text("Merge & Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel", color = BmOnSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = if (granted) BmSuccess else BmAmber,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = BmOnSurface
            )
        }
        if (granted) {
            Text(
                text = "Granted",
                style = MonoSmallStyle,
                color = BmSuccess
            )
        } else {
            TextButton(onClick = onAction) {
                Text(actionLabel, color = BmPrimary)
            }
        }
    }
}

@Composable
private fun KeyEditorDialog(
    title: String,
    initialLabel: String,
    initialKey: String,
    onDismiss: () -> Unit,
    onSave: (label: String, key: String) -> Unit
) {
    var label by remember { mutableStateOf(initialLabel) }
    var key by remember { mutableStateOf(initialKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BmSurfaceContainer,
        title = { Text(title, color = BmOnSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label (e.g., Personal Free Tier)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BmPrimary,
                        unfocusedBorderColor = BmOutline
                    )
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("Gemini API Key (AIza...)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BmPrimary,
                        unfocusedBorderColor = BmOutline
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(label, key) },
                enabled = key.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = BmPrimary, contentColor = BmOnPrimary)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = BmOnSurfaceVariant)
            }
        }
    )
}
