package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.OrbState
import com.example.ui.theme.BmOnPrimary
import com.example.ui.theme.BmOnSurfaceVariant
import com.example.ui.theme.BmOutline
import com.example.ui.theme.BmPrimary
import com.example.ui.theme.BmSecondary
import com.example.ui.theme.BmSuccess
import com.example.ui.theme.BmSurfaceContainer
import com.example.ui.theme.BmSurfaceContainerHigh

const val ROUTE_BM = "bm"
const val ROUTE_REMINDERS = "reminders"
const val ROUTE_MEMORY = "memory"
const val ROUTE_SETTINGS = "settings"

data class BmNavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

val bmNavDestinations = listOf(
    BmNavDestination(
        route = ROUTE_BM,
        labelRes = R.string.nav_bm,
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_bm"
    ),
    BmNavDestination(
        route = ROUTE_REMINDERS,
        labelRes = R.string.nav_reminders,
        selectedIcon = Icons.Filled.NotificationsOff,
        unselectedIcon = Icons.Outlined.NotificationsOff,
        testTag = "nav_reminders"
    ),
    BmNavDestination(
        route = ROUTE_MEMORY,
        labelRes = R.string.nav_memory,
        selectedIcon = Icons.Filled.Psychology,
        unselectedIcon = Icons.Outlined.Psychology,
        testTag = "nav_memory"
    ),
    BmNavDestination(
        route = ROUTE_SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_settings"
    )
)

@Composable
fun NeuralVoiceOrb(
    orbState: OrbState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    voiceRms: Float = 0f,
    contentDescriptionText: String = stringResource(R.string.cd_tap_to_speak)
) {
    val infiniteTransition = rememberInfiniteTransition(label = "neural_orb_transition")

    val smoothRms by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (orbState == OrbState.LISTENING) voiceRms.coerceIn(0f, 1f) else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "orb_rms_smooth"
    )

    val rotationDuration = when (orbState) {
        OrbState.IDLE -> 22000
        OrbState.LISTENING -> 5000
        OrbState.THINKING -> 2200
        OrbState.SPEAKING -> 3800
    }
    val ringRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = rotationDuration, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_ring_rotation"
    )

    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (orbState) {
                    OrbState.LISTENING -> 1100
                    OrbState.SPEAKING -> 850
                    OrbState.THINKING -> 1300
                    OrbState.IDLE -> 2800
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = if (orbState == OrbState.LISTENING) RepeatMode.Restart else RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )

    val barDuration = when (orbState) {
        OrbState.IDLE -> 1600
        OrbState.LISTENING -> 340
        OrbState.THINKING -> 620
        OrbState.SPEAKING -> 320
    }
    val barDelays = listOf(0, 140, 280, 90, 210)
    val barBaseHeights = listOf(22.dp, 36.dp, 46.dp, 34.dp, 20.dp)
    val barScales = barDelays.mapIndexed { idx, delay ->
        val minScale = when (orbState) {
            OrbState.IDLE -> 0.34f
            OrbState.LISTENING -> (0.28f + smoothRms * 0.28f).coerceAtMost(0.7f)
            OrbState.THINKING -> 0.45f
            OrbState.SPEAKING -> 0.22f
        }
        val maxScale = when (orbState) {
            OrbState.IDLE -> 0.68f
            OrbState.LISTENING -> (0.60f + smoothRms * 0.48f).coerceAtMost(1.08f)
            OrbState.THINKING -> 0.85f
            OrbState.SPEAKING -> 1.0f
        }
        val animated by infiniteTransition.animateFloat(
            initialValue = minScale,
            targetValue = maxScale,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = barDuration,
                    delayMillis = delay,
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar_$idx"
        )
        animated
    }

    val coreColorPrimary = when (orbState) {
        OrbState.IDLE -> BmPrimary
        OrbState.LISTENING -> BmPrimary
        OrbState.THINKING -> BmSecondary
        OrbState.SPEAKING -> BmSuccess
    }
    val coreColorSecondary = when (orbState) {
        OrbState.IDLE -> BmSecondary
        OrbState.LISTENING -> BmSuccess
        OrbState.THINKING -> BmPrimary
        OrbState.SPEAKING -> BmPrimary
    }

    Box(
        modifier = modifier
            .size(164.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true, color = coreColorPrimary),
                onClick = onClick
            )
            .semantics { contentDescription = contentDescriptionText }
            .testTag("orb_trigger"),
        contentAlignment = Alignment.Center
    ) {
        // Ambient radial aura + expanding waveform rings in LISTENING/SPEAKING
        Canvas(modifier = Modifier.size(164.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val glowAlpha = when (orbState) {
                OrbState.IDLE -> 0.10f + 0.08f * pulseProgress
                OrbState.LISTENING -> 0.22f + 0.34f * smoothRms
                OrbState.THINKING -> 0.24f
                OrbState.SPEAKING -> 0.22f + 0.14f * pulseProgress
            }
            val glowRadius = size.minDimension * when (orbState) {
                OrbState.LISTENING -> (0.44f + 0.06f * smoothRms)
                else -> 0.50f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreColorPrimary.copy(alpha = glowAlpha.coerceIn(0f, 0.7f)),
                        coreColorSecondary.copy(alpha = (glowAlpha * 0.6f).coerceIn(0f, 0.5f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = glowRadius
                ),
                radius = glowRadius,
                center = center
            )

            if (orbState == OrbState.LISTENING) {
                val rmsRingRadius = 48.dp.toPx() + (30.dp.toPx() * maxOf(pulseProgress * 0.65f, smoothRms))
                drawCircle(
                    color = coreColorPrimary.copy(
                        alpha = ((1f - pulseProgress * 0.6f) * (0.35f + 0.5f * smoothRms)).coerceIn(0.15f, 0.85f)
                    ),
                    radius = rmsRingRadius,
                    center = center,
                    style = Stroke(width = (1.5f + 2f * smoothRms).dp.toPx())
                )
            } else if (orbState == OrbState.SPEAKING) {
                val expandRadius = (48.dp.toPx() + 30.dp.toPx() * pulseProgress)
                drawCircle(
                    color = coreColorPrimary.copy(alpha = (1f - pulseProgress) * 0.55f),
                    radius = expandRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        // Orbiting neural segmented rings
        Canvas(
            modifier = Modifier
                .size(164.dp)
                .rotate(ringRotation)
        ) {
            val grad = Brush.linearGradient(
                colors = listOf(
                    coreColorPrimary,
                    coreColorSecondary,
                    coreColorPrimary.copy(alpha = 0.25f)
                ),
                start = Offset(size.width * 0.1f, size.height * 0.1f),
                end = Offset(size.width * 0.9f, size.height * 0.9f)
            )
            val center = Offset(size.width / 2f, size.height / 2f)
            val scale = (size.minDimension / 164f) * (1f + 0.04f * smoothRms)

            drawCircle(
                brush = grad,
                radius = 74f * scale,
                center = center,
                alpha = if (orbState == OrbState.THINKING) 0.9f else (0.55f + 0.35f * smoothRms),
                style = Stroke(
                    width = if (orbState == OrbState.THINKING) 2.dp.toPx() else (1f + 1.2f * smoothRms).dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx()))
                )
            )

            drawCircle(
                brush = grad,
                radius = 62f * scale,
                center = center,
                alpha = 0.92f,
                style = Stroke(
                    width = if (orbState != OrbState.IDLE) (2.0f + 1.0f * smoothRms).dp.toPx() else 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(36.dp.toPx(), 14.dp.toPx(), 12.dp.toPx(), 14.dp.toPx())
                    )
                )
            )

            drawCircle(
                color = BmOutline,
                radius = 50f * scale,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
        }

        // Inner glass core & 5-bar animated waveform
        val coreSize = (96f + 8f * smoothRms).dp
        Box(
            modifier = Modifier
                .size(coreSize)
                .clip(CircleShape)
                .background(BmSurfaceContainer.copy(alpha = 0.96f))
                .border(
                    width = if (orbState == OrbState.IDLE) 1.dp else (1.6f + 0.8f * smoothRms).dp,
                    color = if (orbState == OrbState.IDLE) BmOutline else coreColorPrimary.copy(alpha = 0.78f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                barBaseHeights.forEachIndexed { idx, baseHeight ->
                    val scale = barScales[idx]
                    val barColor = if (idx == 2) coreColorSecondary else coreColorPrimary
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(baseHeight * scale)
                            .clip(CircleShape)
                            .background(barColor.copy(alpha = 0.65f + 0.35f * scale))
                    )
                }
            }
        }
    }
}

@Composable
fun BmToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    contentDescriptionText: String,
    testTagName: String,
    modifier: Modifier = Modifier
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) BmPrimary else BmSurfaceContainerHigh,
        animationSpec = tween(durationMillis = 150),
        label = "switch_track"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) BmPrimary else BmOutline,
        animationSpec = tween(durationMillis = 150),
        label = "switch_border"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) BmOnPrimary else BmOnSurfaceVariant,
        animationSpec = tween(durationMillis = 150),
        label = "switch_thumb"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 4.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "switch_offset"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 24.dp, color = BmPrimary),
                onClick = { onCheckedChange(!checked) }
            )
            .semantics {
                contentDescription = contentDescriptionText
                stateDescription = if (checked) "On" else "Off"
            }
            .testTag(testTagName),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(48.dp)
                .height(28.dp)
                .clip(CircleShape)
                .background(trackColor)
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }
    }
}

@Composable
fun BmBottomNavBar(
    currentRoute: String,
    onSelectRoute: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = BmSurfaceContainer.copy(alpha = 0.96f)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 1.dp, color = BmOutline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                bmNavDestinations.forEach { dest ->
                    val selected = currentRoute == dest.route
                    val tint = if (selected) BmPrimary else BmOnSurfaceVariant
                    val label = stringResource(dest.labelRes)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(
                                role = Role.Tab,
                                onClick = { onSelectRoute(dest.route) }
                            )
                            .padding(vertical = 4.dp)
                            .testTag(dest.testTag),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                            contentDescription = label,
                            tint = tint,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BmSideNavigationRail(
    currentRoute: String,
    onSelectRoute: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationRail(
        modifier = modifier,
        containerColor = BmSurfaceContainer,
        contentColor = BmOnSurfaceVariant
    ) {
        Spacer(modifier = Modifier.height(24.dp))
        bmNavDestinations.forEach { dest ->
            val selected = currentRoute == dest.route
            val label = stringResource(dest.labelRes)
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectRoute(dest.route) },
                modifier = Modifier.testTag(dest.testTag),
                icon = {
                    Icon(
                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                        contentDescription = label
                    )
                },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = BmPrimary,
                    selectedTextColor = BmPrimary,
                    unselectedIconColor = BmOnSurfaceVariant,
                    unselectedTextColor = BmOnSurfaceVariant,
                    indicatorColor = BmSurfaceContainerHigh
                )
            )
        }
    }
}

@Composable
fun BmGlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = BmOutline,
    containerColor: Color = BmSurfaceContainer.copy(alpha = 0.92f),
    shape: RoundedCornerShape = RoundedCornerShape(16.dp),
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        content = content
    )
}
