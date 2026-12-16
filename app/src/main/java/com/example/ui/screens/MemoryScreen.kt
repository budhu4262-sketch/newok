package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DebugLogEntry
import com.example.data.MemoryFact
import com.example.ui.components.BmGlassCard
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MemoryScreen(
    state: BmUiState,
    onAddFact: (String) -> Unit,
    onUpdateFact: (id: String, text: String) -> Unit,
    onDeleteFact: (String) -> Unit,
    onAddBlockedWebsite: (String) -> Unit,
    onGrantWebGuardTempPass: (String) -> Unit,
    onRemoveBlockedWebsite: (String) -> Unit,
    onClearDebugLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var newFactInput by remember { mutableStateOf("") }
    var newBlockedSiteInput by remember { mutableStateOf("") }
    var editingFact by remember { mutableStateOf<MemoryFact?>(null) }
    var debugExpanded by rememberSaveable { mutableStateOf(true) }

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
            contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.memory_title),
                        style = MaterialTheme.typography.displayLarge,
                        color = BmOnSurface,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.memory_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BmOnSurfaceVariant
                    )
                }
            }

            // Add Memory Input Card
            item {
                BmGlassCard(borderColor = BmPrimary.copy(alpha = 0.4f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newFactInput,
                            onValueChange = { newFactInput = it },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.memory_add_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BmOnSurfaceVariant
                                )
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = BmPrimary,
                                unfocusedBorderColor = BmOutline
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("memory_add_input")
                        )
                        Button(
                            onClick = {
                                if (newFactInput.isNotBlank()) {
                                    onAddFact(newFactInput)
                                    newFactInput = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BmPrimary,
                                contentColor = BmOnPrimary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("memory_add_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Save memory")
                        }
                    }
                }
            }

            // Memory List
            if (state.appData.memoryFacts.isEmpty()) {
                item {
                    BmGlassCard {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Psychology,
                                contentDescription = null,
                                tint = BmSecondary
                            )
                            Text(
                                text = stringResource(R.string.memory_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = BmOnSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(state.appData.memoryFacts, key = { it.id }) { item ->
                    BmGlassCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Psychology,
                                contentDescription = null,
                                tint = BmPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = item.fact,
                                style = MaterialTheme.typography.bodyLarge,
                                color = BmOnSurface,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { editingFact = item }) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "Edit fact",
                                    tint = BmOnSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteFact(item.id) }) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete fact",
                                    tint = BmError
                                )
                            }
                        }
                    }
                }
            }

            // BM Web Guard (Blocked Websites on Chrome)
            item {
                Spacer(modifier = Modifier.height(6.dp))
                BmGlassCard(borderColor = BmAmber.copy(alpha = 0.45f)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = null,
                                tint = BmAmber
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.web_guard_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = BmOnSurface
                                )
                                Text(
                                    text = stringResource(R.string.web_guard_subtitle),
                                    style = MonoSmallStyle,
                                    color = BmOnSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = newBlockedSiteInput,
                                onValueChange = { newBlockedSiteInput = it },
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.web_guard_add_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BmOnSurfaceVariant
                                    )
                                },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = BmAmber,
                                    unfocusedBorderColor = BmOutline
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("web_guard_add_input")
                            )
                            Button(
                                onClick = {
                                    if (newBlockedSiteInput.isNotBlank()) {
                                        onAddBlockedWebsite(newBlockedSiteInput)
                                        newBlockedSiteInput = ""
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BmAmber,
                                    contentColor = BmOnPrimary
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("web_guard_add_button")
                            ) {
                                Text("+ Add")
                            }
                        }

                        if (state.blockedWebsites.isEmpty()) {
                            Text(
                                text = "No websites blocked yet. Add a domain above or say \"Block instagram.com\".",
                                style = MonoSmallStyle,
                                color = BmOnSurfaceVariant
                            )
                        } else {
                            val now = System.currentTimeMillis()
                            state.blockedWebsites.forEach { rule ->
                                val hasPass = rule.tempUnlockUntilMillis > now
                                val minsLeft = if (hasPass) {
                                    ((rule.tempUnlockUntilMillis - now) / 60_000L).coerceAtLeast(1L)
                                } else 0L

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = BmSurface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (hasPass) BmSuccess.copy(alpha = 0.45f) else BmOutline
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Language,
                                            contentDescription = null,
                                            tint = if (hasPass) BmSuccess else BmAmber,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = rule.domain,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = BmOnSurface
                                            )
                                            Text(
                                                text = if (hasPass) {
                                                    "Temp Pass active (${minsLeft}m left)"
                                                } else {
                                                    "Blocked (incl. subdomains)"
                                                },
                                                style = MonoSmallStyle,
                                                color = if (hasPass) BmSuccess else BmAmber
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { onGrantWebGuardTempPass(rule.domain) },
                                            border = BorderStroke(1.dp, BmPrimary.copy(alpha = 0.5f)),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("+10m Pass", style = MonoSmallStyle, color = BmPrimary)
                                        }
                                        IconButton(onClick = { onRemoveBlockedWebsite(rule.domain) }) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = "Remove ${rule.domain} from Web Guard",
                                                tint = BmError
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Collapsible API & Action Debug Log
            item {
                Spacer(modifier = Modifier.height(6.dp))
                BmGlassCard(borderColor = BmSecondary.copy(alpha = 0.4f)) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { debugExpanded = !debugExpanded }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Terminal,
                                    contentDescription = null,
                                    tint = BmSecondary
                                )
                                Text(
                                    text = "${stringResource(R.string.debug_log_title)} (${state.appData.debugLogs.size}/20)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = BmOnSurface
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (state.appData.debugLogs.isNotEmpty()) {
                                    TextButton(onClick = onClearDebugLogs) {
                                        Text("Clear", color = BmOnSurfaceVariant)
                                    }
                                }
                                Icon(
                                    imageVector = if (debugExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = "Toggle debug log",
                                    tint = BmOnSurfaceVariant
                                )
                            }
                        }

                        AnimatedVisibility(visible = debugExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (state.appData.debugLogs.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.debug_log_empty),
                                        style = MonoSmallStyle,
                                        color = BmOnSurfaceVariant
                                    )
                                } else {
                                    state.appData.debugLogs.reversed().forEach { log ->
                                        DebugLogRow(log)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingFact?.let { target ->
        var editText by remember(target.id) { mutableStateOf(target.fact) }
        AlertDialog(
            onDismissRequest = { editingFact = null },
            containerColor = BmSurfaceContainer,
            title = { Text("Edit Personal Fact", color = BmOnSurface) },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateFact(target.id, editText)
                        editingFact = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BmPrimary, contentColor = BmOnPrimary)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingFact = null }) {
                    Text("Cancel", color = BmOnSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun DebugLogRow(log: DebugLogEntry) {
    val timeStr = remember(log.timestampMs) {
        if (log.timestampMs <= 0L) "--:--:--"
        else SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(log.timestampMs))
    }
    val statusColor = when (log.httpCode) {
        in 200..299 -> BmSuccess
        429, 503 -> BmAmber
        0 -> BmPrimary
        else -> BmError
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = BmSurface,
        border = BorderStroke(1.dp, BmOutline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$timeStr • ${log.provider} (${log.keyLabel})",
                    style = MonoSmallStyle,
                    color = BmOnSurface
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = statusColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (log.httpCode > 0) "HTTP ${log.httpCode} • ${log.latencyMs}ms" else log.rotationNote,
                        style = MonoSmallStyle,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = "Model: ${log.modelId} | ${log.rotationNote}",
                style = MonoSmallStyle,
                color = BmOnSurfaceVariant
            )
            if (log.actionResult.isNotBlank()) {
                Text(
                    text = "Action: ${log.actionResult}",
                    style = MonoSmallStyle,
                    color = BmPrimary
                )
            }
        }
    }
}
