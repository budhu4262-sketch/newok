package com.example.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ReminderCategory
import com.example.data.ReminderItem
import com.example.data.ReminderRecurrence
import com.example.ui.components.BmGlassCard
import com.example.ui.components.BmToggleSwitch
import com.example.ui.theme.BmOnPrimary
import com.example.ui.theme.BmOnSurface
import com.example.ui.theme.BmOnSurfaceVariant
import com.example.ui.theme.BmOutline
import com.example.ui.theme.BmPrimary
import com.example.ui.theme.BmSecondary
import com.example.ui.theme.BmSuccess
import com.example.ui.theme.BmSurface
import com.example.ui.theme.BmSurfaceContainer
import com.example.ui.theme.BmSurfaceContainerHigh
import com.example.ui.theme.MonoMediumStyle
import com.example.ui.theme.MonoSmallStyle
import com.example.viewmodel.BmUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(
    state: BmUiState,
    onIncrementWater: () -> Unit,
    onToggleReminder: (String) -> Unit,
    onUpdateReminderTime: (id: String, time24h: String) -> Unit,
    onUpdateWaterSchedule: (id: String, startHour: Int, endHour: Int, intervalHours: Int) -> Unit,
    onAddReminder: (title: String, category: ReminderCategory, recurrence: ReminderRecurrence, time24h: String, intervalHours: Int) -> Unit,
    onDeleteReminder: (String) -> Unit,
    onSetFocusMinutes: (Int) -> Unit,
    onToggleFocusRunning: () -> Unit,
    onResetFocusTimer: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddSheet by remember { mutableStateOf(false) }
    var editingTimeReminder by remember { mutableStateOf<ReminderItem?>(null) }

    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val dailySummary = remember(state.appData) {
        com.example.reminders.ReminderScheduler.computeDailySummary(state.appData)
    }

    val waterReminder = state.appData.reminders.firstOrNull { it.category == ReminderCategory.WATER }
    val dietReminders = state.appData.reminders.filter { it.category == ReminderCategory.DIET }
    val studyReminders = state.appData.reminders.filter { it.category == ReminderCategory.STUDY }
    val customReminders = state.appData.reminders.filter { it.category == ReminderCategory.CUSTOM }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = BmSurface,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddSheet = true },
                containerColor = BmPrimary,
                contentColor = BmOnPrimary,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.btn_add_reminder)) },
                modifier = Modifier.testTag("add_reminder_fab")
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding()),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.reminders_title),
                            style = MaterialTheme.typography.displayLarge,
                            color = BmOnSurface,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = CircleShape,
                            color = BmSuccess.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, BmSuccess.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.NotificationsOff,
                                    contentDescription = null,
                                    tint = BmSuccess,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = stringResource(R.string.reminders_badge),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BmSuccess
                                )
                            }
                        }
                    }
                }

                // Daily Status Summary Card (Today's Silent Briefing)
                item {
                    BmGlassCard(borderColor = BmSecondary.copy(alpha = 0.45f)) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.daily_summary_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = BmOnSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Water: ${dailySummary.waterGlasses}/${dailySummary.waterGoal} glasses",
                                    style = MonoSmallStyle,
                                    color = BmPrimary
                                )
                                Text(
                                    text = "${dailySummary.activeDietCount} Diet • ${dailySummary.activeStudyCount} Study active",
                                    style = MonoSmallStyle,
                                    color = BmSecondary
                                )
                            }
                            Text(
                                text = if (dailySummary.nextReminderTitle != null && dailySummary.nextReminderCountdown != null) {
                                    "Next silent reminder: ${dailySummary.nextReminderTitle} (${dailySummary.nextReminderCountdown})"
                                } else {
                                    "Next silent reminder: None scheduled yet"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = BmOnSurfaceVariant
                            )
                        }
                    }
                }

                // Daily Water Intake Progress Card
                item {
                    val glasses = state.appData.waterGlassesToday
                    val goal = state.appData.waterGoalGlasses.coerceAtLeast(1)
                    val progress = (glasses.toFloat() / goal.toFloat()).coerceIn(0f, 1f)

                    BmGlassCard(borderColor = BmPrimary.copy(alpha = 0.45f)) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(BmPrimary.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.WaterDrop,
                                            contentDescription = null,
                                            tint = BmPrimary
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.water_tracker_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = BmOnSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.water_progress_label, glasses, goal),
                                            style = MonoMediumStyle,
                                            color = BmPrimary
                                        )
                                    }
                                }

                                Button(
                                    onClick = {
                                        haptic.performHapticFeedback(
                                            androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove
                                        )
                                        onIncrementWater()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BmPrimary,
                                        contentColor = BmOnPrimary
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("drink_water_button")
                                ) {
                                    Text(stringResource(R.string.btn_drink_glass))
                                }
                            }

                            LinearProgressIndicator(
                                progress = { progress },
                                color = BmPrimary,
                                trackColor = BmSurfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(CircleShape)
                            )

                            if (waterReminder != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Interval Schedule (${waterReminder.startHour}:00 - ${waterReminder.endHour}:00)",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = BmOnSurface
                                        )
                                        Text(
                                            text = "Every ${waterReminder.intervalHours}h • Silent Notification",
                                            style = MonoSmallStyle,
                                            color = BmOnSurfaceVariant
                                        )
                                    }
                                    BmToggleSwitch(
                                        checked = waterReminder.enabled,
                                        onCheckedChange = { onToggleReminder(waterReminder.id) },
                                        contentDescriptionText = "Toggle Water Intake interval reminders",
                                        testTagName = "toggle_water_schedule"
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(1, 2, 3).forEach { hrs ->
                                        FilterChip(
                                            selected = waterReminder.intervalHours == hrs,
                                            onClick = {
                                                onUpdateWaterSchedule(
                                                    waterReminder.id,
                                                    waterReminder.startHour,
                                                    waterReminder.endHour,
                                                    hrs
                                                )
                                            },
                                            label = { Text("Every ${hrs}h") },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = BmPrimary.copy(alpha = 0.2f),
                                                selectedLabelColor = BmPrimary
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Diet & Meals Section
                item {
                    SectionLabel("Diet & Meals")
                }
                items(dietReminders, key = { it.id }) { item ->
                    ReminderRowCard(
                        item = item,
                        icon = Icons.Filled.Restaurant,
                        accentColor = BmSuccess,
                        onToggle = { onToggleReminder(item.id) },
                        onEditTime = { editingTimeReminder = item },
                        onDelete = null
                    )
                }

                // Study / Focus Sessions & Built-in Focus Timer
                item {
                    SectionLabel("Study & Focus Sessions")
                }
                items(studyReminders, key = { it.id }) { item ->
                    ReminderRowCard(
                        item = item,
                        icon = Icons.Filled.MenuBook,
                        accentColor = BmSecondary,
                        onToggle = { onToggleReminder(item.id) },
                        onEditTime = { editingTimeReminder = item },
                        onDelete = null
                    )
                }
                item {
                    FocusTimerCard(
                        secondsRemaining = state.focusSecondsRemaining,
                        totalSeconds = state.focusTotalSeconds,
                        isRunning = state.focusRunning,
                        onSelectPresetMinutes = onSetFocusMinutes,
                        onToggleRun = onToggleFocusRunning,
                        onReset = onResetFocusTimer
                    )
                }

                // Custom Reminders
                if (customReminders.isNotEmpty()) {
                    item {
                        SectionLabel("Custom Silent Reminders")
                    }
                    items(customReminders, key = { it.id }) { item ->
                        ReminderRowCard(
                            item = item,
                            icon = Icons.Filled.Schedule,
                            accentColor = BmPrimary,
                            onToggle = { onToggleReminder(item.id) },
                            onEditTime = { editingTimeReminder = item },
                            onDelete = { onDeleteReminder(item.id) }
                        )
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        AddReminderBottomSheet(
            onDismiss = { showAddSheet = false },
            onSave = { title, cat, rec, time, interval ->
                onAddReminder(title, cat, rec, time, interval)
                showAddSheet = false
            }
        )
    }

    editingTimeReminder?.let { target ->
        EditTimeDialog(
            initialTime = target.time24h,
            title = target.title,
            onDismiss = { editingTimeReminder = null },
            onConfirm = { newTime ->
                onUpdateReminderTime(target.id, newTime)
                editingTimeReminder = null
            }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = BmOnSurface,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun ReminderRowCard(
    item: ReminderItem,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: androidx.compose.ui.graphics.Color,
    onToggle: () -> Unit,
    onEditTime: () -> Unit,
    onDelete: (() -> Unit)?
) {
    BmGlassCard(
        borderColor = if (item.enabled) accentColor.copy(alpha = 0.45f) else BmOutline
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onEditTime)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = BmOnSurface
                )
                Text(
                    text = "${item.time24h} • ${item.notes}",
                    style = MonoSmallStyle,
                    color = BmOnSurfaceVariant
                )
            }

            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Delete reminder",
                        tint = BmOnSurfaceVariant
                    )
                }
            }

            BmToggleSwitch(
                checked = item.enabled,
                onCheckedChange = { onToggle() },
                contentDescriptionText = "Toggle ${item.title}",
                testTagName = "toggle_reminder_${item.id}"
            )
        }
    }
}

@Composable
private fun FocusTimerCard(
    secondsRemaining: Int,
    totalSeconds: Int,
    isRunning: Boolean,
    onSelectPresetMinutes: (Int) -> Unit,
    onToggleRun: () -> Unit,
    onReset: () -> Unit
) {
    val mins = secondsRemaining / 60
    val secs = secondsRemaining % 60
    val formatted = "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"

    BmGlassCard(borderColor = BmSecondary.copy(alpha = 0.45f)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.focus_timer_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = BmOnSurface
                    )
                    Text(
                        text = "Silent Pomodoro • No Audio Interruption",
                        style = MonoSmallStyle,
                        color = BmOnSurfaceVariant
                    )
                }
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.headlineLarge,
                    color = BmSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 25, 45).forEach { m ->
                        FilterChip(
                            selected = totalSeconds == m * 60,
                            onClick = { onSelectPresetMinutes(m) },
                            label = { Text("${m}m") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BmSecondary.copy(alpha = 0.2f),
                                selectedLabelColor = BmSecondary
                            )
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onReset) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Reset focus timer",
                            tint = BmOnSurfaceVariant
                        )
                    }
                    Surface(
                        onClick = onToggleRun,
                        shape = CircleShape,
                        color = BmSecondary,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isRunning) "Pause timer" else "Start timer",
                                tint = BmOnSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddReminderBottomSheet(
    onDismiss: () -> Unit,
    onSave: (title: String, category: ReminderCategory, recurrence: ReminderRecurrence, time24h: String, intervalHours: Int) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(ReminderCategory.CUSTOM) }
    var recurrence by remember { mutableStateOf(ReminderRecurrence.DAILY) }
    var time24h by remember { mutableStateOf("09:00") }
    var intervalHours by remember { mutableIntStateOf(2) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = BmSurfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.sheet_new_reminder_title),
                style = MaterialTheme.typography.titleLarge,
                color = BmOnSurface
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Reminder title") },
                placeholder = { Text("e.g., Drink Water, Take Vitamin D") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BmPrimary,
                    unfocusedBorderColor = BmOutline
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Text("Category", style = MaterialTheme.typography.labelLarge, color = BmOnSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReminderCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(cat.name) }
                    )
                }
            }

            Text("Schedule Type", style = MaterialTheme.typography.labelLarge, color = BmOnSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReminderRecurrence.entries.forEach { rec ->
                    FilterChip(
                        selected = recurrence == rec,
                        onClick = { recurrence = rec },
                        label = { Text(rec.name) }
                    )
                }
            }

            if (recurrence == ReminderRecurrence.INTERVAL) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 4).forEach { hrs ->
                        FilterChip(
                            selected = intervalHours == hrs,
                            onClick = { intervalHours = hrs },
                            label = { Text("Every ${hrs}h") }
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = time24h,
                    onValueChange = { time24h = it },
                    label = { Text("Time (24h HH:mm)") },
                    placeholder = { Text("09:00") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BmPrimary,
                        unfocusedBorderColor = BmOutline
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = BmOnSurfaceVariant)
                }
                Button(
                    onClick = { onSave(title, category, recurrence, time24h, intervalHours) },
                    colors = ButtonDefaults.buttonColors(containerColor = BmPrimary, contentColor = BmOnPrimary)
                ) {
                    Text("Save Silent Reminder")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun EditTimeDialog(
    initialTime: String,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var timeInput by remember { mutableStateOf(initialTime) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BmSurfaceContainer,
        title = { Text("Edit time • $title", color = BmOnSurface) },
        text = {
            OutlinedTextField(
                value = timeInput,
                onValueChange = { timeInput = it },
                label = { Text("24-hour time (HH:mm)") },
                singleLine = true
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(timeInput) },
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
