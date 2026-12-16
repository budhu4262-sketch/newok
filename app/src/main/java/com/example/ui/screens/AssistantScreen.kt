package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.AiRoutingMode
import com.example.data.ChatMessage
import com.example.data.ContactCandidate
import com.example.data.OrbState
import com.example.data.PendingSafetyConfirmation
import com.example.ui.components.BmGlassCard
import com.example.ui.components.NeuralVoiceOrb
import com.example.ui.theme.BmAmber
import com.example.ui.theme.BmError
import com.example.ui.theme.BmOnPrimary
import com.example.ui.theme.BmOnSurface
import com.example.ui.theme.BmOnSurfaceVariant
import com.example.ui.theme.BmOutline
import com.example.ui.theme.BmPrimary
import com.example.ui.theme.BmPrimaryContainer
import com.example.ui.theme.BmSecondary
import com.example.ui.theme.BmSuccess
import com.example.ui.theme.BmSurface
import com.example.ui.theme.BmSurfaceContainer
import com.example.ui.theme.BmSurfaceContainerHigh
import com.example.ui.theme.MonoSmallStyle
import com.example.viewmodel.BmUiState

@Composable
fun AssistantScreen(
    state: BmUiState,
    onMicClick: () -> Unit,
    onSendCommand: (String) -> Unit,
    onSelectCandidate: (messageId: String, candidate: ContactCandidate) -> Unit,
    onConfirmSafetyNow: () -> Unit,
    onCancelSafetyCountdown: () -> Unit,
    onToggleQuickMute: () -> Unit,
    onClearChatHistory: () -> Unit,
    onQuickWaterPlusOne: () -> Unit,
    onDismissBanner: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current

    var commandText by rememberSaveable { mutableStateOf("") }
    var inputExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.hapticPulseCounter) {
        if (state.hapticPulseCounter > 0) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onMicClick()
    }

    fun triggerMicWithPermissionCheck() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            onMicClick()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun submitText() {
        val trimmed = commandText.trim()
        if (trimmed.isNotEmpty()) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onSendCommand(trimmed)
            commandText = ""
            focusManager.clearFocus()
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(state.appData.chatHistory.size) {
        if (state.appData.chatHistory.isNotEmpty()) {
            listState.animateScrollToItem(state.appData.chatHistory.lastIndex)
        }
    }

    val hasLocalModel = state.localModelStatus.hasModelFile
    val hasAnyApiKey = state.appData.keys.isNotEmpty() || state.appData.groqApiKey.isNotBlank()
    val hasAnyBrain = hasAnyApiKey || hasLocalModel
    val activeKeyDisplayIndex = (state.appData.activeKeyIndex + 1).coerceAtLeast(1)

    val statusPillText = when {
        state.appData.aiRoutingMode == AiRoutingMode.LOCAL_FIRST && hasLocalModel -> {
            if (state.appData.geminiNaturalVoiceEnabled && state.appData.keys.isNotEmpty()) {
                "Local Brain • Gemini Voice"
            } else {
                "Local Brain • Ready"
            }
        }
        state.appData.keys.isNotEmpty() -> stringResource(R.string.status_online_key, activeKeyDisplayIndex)
        state.appData.groqApiKey.isNotBlank() -> "Groq Backup"
        hasLocalModel -> "Local Brain • Ready"
        else -> stringResource(R.string.status_no_key)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BmSurface)
            .statusBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        // Top Bar: BM Brand + Status Pill + Clear Chat + Quick Mute Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displayLarge,
                    color = BmOnSurface,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = CircleShape,
                    color = BmSurfaceContainer,
                    border = BorderStroke(1.dp, BmOutline)
                ) {
                    Text(
                        text = stringResource(R.string.app_version_tag),
                        style = MonoSmallStyle,
                        color = BmPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = BmSurfaceContainer,
                    border = BorderStroke(
                        1.dp,
                        if (hasAnyBrain) BmSuccess.copy(alpha = 0.45f) else BmAmber.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { if (!hasAnyBrain) onNavigateToSettings() }
                        .testTag("status_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (hasAnyBrain) BmSuccess else BmAmber)
                        )
                        Text(
                            text = statusPillText,
                            style = MaterialTheme.typography.labelMedium,
                            color = BmOnSurface,
                            maxLines = 1
                        )
                    }
                }

                if (state.appData.chatHistory.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClearChatHistory()
                        },
                        modifier = Modifier.testTag("clear_chat_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = stringResource(R.string.cd_clear_chat),
                            tint = BmOnSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = onToggleQuickMute,
                    modifier = Modifier.testTag("quick_mute_toggle")
                ) {
                    Icon(
                        imageVector = if (state.appData.quickMuted) {
                            Icons.AutoMirrored.Filled.VolumeOff
                        } else {
                            Icons.AutoMirrored.Filled.VolumeUp
                        },
                        contentDescription = stringResource(R.string.cd_mute_toggle),
                        tint = if (state.appData.quickMuted) BmAmber else BmPrimary
                    )
                }
            }
        }

        // Public Privacy Shield subtle indicator
        if (state.appData.earphonesOnlyEnabled && !state.earphonesConnected && !state.appData.quickMuted) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Headphones,
                    contentDescription = null,
                    tint = BmOnSurfaceVariant,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Silent shield active (no earphones)",
                    style = MonoSmallStyle,
                    color = BmOnSurfaceVariant
                )
            }
        }

        // Notice Banner
        AnimatedVisibility(visible = !state.bannerNotice.isNullOrBlank()) {
            BmGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(top = 8.dp),
                borderColor = BmAmber.copy(alpha = 0.5f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = state.bannerNotice.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BmOnSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismissBanner) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_dismiss),
                            tint = BmOnSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // No-Key / No-Model Onboarding Card
        if (!hasAnyBrain) {
            BmGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(top = 10.dp),
                borderColor = BmPrimary.copy(alpha = 0.45f)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Key,
                            contentDescription = null,
                            tint = BmPrimary
                        )
                        Text(
                            text = stringResource(R.string.onboarding_no_key_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = BmOnSurface
                        )
                    }
                    Text(
                        text = stringResource(R.string.onboarding_no_key_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BmOnSurfaceVariant
                    )
                    Button(
                        onClick = onNavigateToSettings,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BmPrimary,
                            contentColor = BmOnPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("onboarding_settings_btn")
                    ) {
                        Text(stringResource(R.string.onboarding_go_settings))
                    }
                }
            }
        }

        // Voice-Reactive Neural Voice Orb Centerpiece
        Spacer(modifier = Modifier.height(6.dp))
        NeuralVoiceOrb(
            orbState = state.orbState,
            voiceRms = state.voiceRmsNormalized,
            onClick = ::triggerMicWithPermissionCheck
        )
        Text(
            text = when (state.orbState) {
                OrbState.LISTENING -> stringResource(R.string.orb_listening)
                OrbState.THINKING -> stringResource(R.string.orb_thinking)
                OrbState.SPEAKING -> stringResource(R.string.orb_speaking)
                OrbState.IDLE -> stringResource(R.string.orb_idle)
            },
            style = MaterialTheme.typography.labelLarge,
            color = when (state.orbState) {
                OrbState.LISTENING -> BmPrimary
                OrbState.THINKING -> BmSecondary
                OrbState.SPEAKING -> BmSuccess
                OrbState.IDLE -> BmOnSurfaceVariant
            },
            modifier = Modifier.padding(bottom = 8.dp)
        )

        // Conversation Feed
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.appData.chatHistory, key = { it.id }) { msg ->
                ChatBubbleItem(
                    msg = msg,
                    onCopyText = { textToCopy ->
                        clipboard.setText(AnnotatedString(textToCopy))
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    onSelectCandidate = { cand -> onSelectCandidate(msg.id, cand) }
                )
            }
        }

        // Inline 3-Second Safety Countdown Card
        AnimatedVisibility(visible = state.pendingSafetyConfirmation != null) {
            state.pendingSafetyConfirmation?.let { confirm ->
                SafetyCountdownCard(
                    confirmation = confirm,
                    onCancel = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCancelSafetyCountdown()
                    },
                    onSendNow = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onConfirmSafetyNow()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(vertical = 4.dp)
                )
            }
        }

        // Animated "BM is thinking..." Shimmer Pill
        AnimatedVisibility(visible = state.orbState == OrbState.THINKING) {
            ThinkingShimmerPill(
                sourceTag = when {
                    state.appData.aiRoutingMode == AiRoutingMode.LOCAL_FIRST && hasLocalModel -> "Local Gemma"
                    state.appData.keys.isNotEmpty() -> "Key $activeKeyDisplayIndex"
                    state.appData.groqApiKey.isNotBlank() -> "Groq"
                    else -> "Offline Brain"
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(vertical = 4.dp)
            )
        }

        // Live Streaming Partial Speech Frosted Pill right above bottom bar
        AnimatedVisibility(
            visible = state.orbState == OrbState.LISTENING && state.partialTranscript.isNotBlank()
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BmSurfaceContainer.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, BmPrimary.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = null,
                        tint = BmPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = state.partialTranscript,
                        style = MaterialTheme.typography.bodyMedium,
                        color = BmOnSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Quick Suggestion Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickSuggestionChip(label = stringResource(R.string.chip_call)) {
                commandText = "Call "
                inputExpanded = true
            }
            QuickSuggestionChip(label = stringResource(R.string.chip_whatsapp)) {
                commandText = "WhatsApp "
                inputExpanded = true
            }
            QuickSuggestionChip(label = stringResource(R.string.chip_youtube)) {
                commandText = "YouTube pe "
                inputExpanded = true
            }
            QuickSuggestionChip(label = stringResource(R.string.chip_water)) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onQuickWaterPlusOne()
            }
            QuickSuggestionChip(label = stringResource(R.string.chip_remind)) {
                commandText = "Remind me "
                inputExpanded = true
            }
        }

        // Floating Bottom Command Bar
        BmGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .padding(bottom = 10.dp),
            shape = RoundedCornerShape(24.dp),
            borderColor = if (state.orbState == OrbState.LISTENING) BmPrimary else BmOutline
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = ::triggerMicWithPermissionCheck,
                    shape = CircleShape,
                    color = if (state.orbState == OrbState.LISTENING) BmError else BmPrimary,
                    border = BorderStroke(
                        1.5.dp,
                        if (state.orbState == OrbState.LISTENING) BmError else BmPrimaryContainer
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mic_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.orbState == OrbState.LISTENING) {
                                Icons.Filled.Stop
                            } else {
                                Icons.Filled.Mic
                            },
                            contentDescription = stringResource(R.string.cd_mic_button),
                            tint = BmOnPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = commandText,
                    onValueChange = { commandText = it },
                    placeholder = {
                        Text(
                            text = if (inputExpanded) {
                                stringResource(R.string.assistant_type_placeholder)
                            } else {
                                stringResource(R.string.assistant_prompt_hint)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = BmOnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    maxLines = if (inputExpanded) 4 else 1,
                    singleLine = !inputExpanded,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitText() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BmPrimary.copy(alpha = 0.4f),
                        unfocusedBorderColor = BmSurfaceContainer,
                        focusedTextColor = BmOnSurface,
                        unfocusedTextColor = BmOnSurface,
                        cursorColor = BmPrimary
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("command_input")
                )

                IconButton(
                    onClick = ::submitText,
                    enabled = commandText.isNotBlank() && state.orbState != OrbState.THINKING,
                    modifier = Modifier.testTag("send_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.cd_send_command),
                        tint = if (commandText.isNotBlank()) BmPrimary else BmOnSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ThinkingShimmerPill(
    sourceTag: String,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "thinking_shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "thinking_alpha"
    )

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = BmSurfaceContainer,
        border = BorderStroke(1.dp, BmSecondary.copy(alpha = alpha * 0.65f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            BmSecondary.copy(alpha = 0.14f * alpha),
                            BmPrimary.copy(alpha = 0.16f * alpha),
                            BmSecondary.copy(alpha = 0.10f * alpha)
                        )
                    )
                )
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = BmPrimary.copy(alpha = alpha),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "BM is thinking… • $sourceTag",
                style = MaterialTheme.typography.labelLarge,
                color = BmOnSurface.copy(alpha = alpha)
            )
        }
    }
}

@Composable
private fun SafetyCountdownCard(
    confirmation: PendingSafetyConfirmation,
    onCancel: () -> Unit,
    onSendNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    BmGlassCard(
        modifier = modifier,
        borderColor = BmAmber.copy(alpha = 0.7f),
        containerColor = BmSurfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${confirmation.previewTitle} in ${confirmation.secondsRemaining}s…",
                    style = MaterialTheme.typography.labelLarge,
                    color = BmOnSurface,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = BmAmber.copy(alpha = 0.2f),
                    border = BorderStroke(1.dp, BmAmber)
                ) {
                    Text(
                        text = "${confirmation.secondsRemaining}s",
                        style = MonoSmallStyle,
                        color = BmAmber,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    border = BorderStroke(1.dp, BmError.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("safety_cancel_btn")
                ) {
                    Text("Cancel", color = BmError)
                }
                Button(
                    onClick = onSendNow,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BmPrimary,
                        contentColor = BmOnPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("safety_send_now_btn")
                ) {
                    Text("Send Now")
                }
            }
        }
    }
}

@Composable
private fun QuickSuggestionChip(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = BmSurfaceContainer,
        border = BorderStroke(1.dp, BmOutline),
        modifier = Modifier.height(40.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = BmPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ChatBubbleItem(
    msg: ChatMessage,
    onCopyText: (String) -> Unit,
    onSelectCandidate: (ContactCandidate) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start
    ) {
        BmGlassCard(
            modifier = Modifier
                .widthIn(max = 324.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = if (msg.isUser) 16.dp else 4.dp,
                        bottomEnd = if (msg.isUser) 4.dp else 16.dp
                    )
                )
                .clickable { onCopyText(msg.text) },
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (msg.isUser) 16.dp else 4.dp,
                bottomEnd = if (msg.isUser) 4.dp else 16.dp
            ),
            containerColor = if (msg.isUser) BmSurfaceContainerHigh else BmSurfaceContainer,
            borderColor = if (msg.isUser) BmPrimary.copy(alpha = 0.45f) else BmOutline
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = msg.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = BmOnSurface,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "Tap bubble to copy",
                        tint = BmOnSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .padding(top = 3.dp)
                            .size(13.dp)
                    )
                }

                // Multi-action checklist badges + Offline Mode badge
                val badges = msg.displayBadges()
                if (badges.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        badges.forEach { badge ->
                            val isWarning = badge.startsWith("⚠") || badge.startsWith("✕")
                            val isPending = badge.startsWith("⏳")
                            val isOffline = badge.startsWith("Offline")
                            val badgeColor = when {
                                isWarning -> BmAmber
                                isPending -> BmAmber
                                isOffline -> BmPrimary
                                else -> BmSuccess
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = badgeColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = badge,
                                    style = MonoSmallStyle,
                                    color = badgeColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Contact Disambiguation Cards
                if (msg.disambiguationContacts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.disambiguation_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = BmPrimary
                    )
                    msg.disambiguationContacts.forEach { candidate ->
                        Surface(
                            onClick = { onSelectCandidate(candidate) },
                            shape = RoundedCornerShape(10.dp),
                            color = BmSurface,
                            border = BorderStroke(1.dp, BmPrimary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Call,
                                    contentDescription = null,
                                    tint = BmPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = candidate.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = BmOnSurface
                                    )
                                    Text(
                                        text = candidate.phoneNumber,
                                        style = MonoSmallStyle,
                                        color = BmOnSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
