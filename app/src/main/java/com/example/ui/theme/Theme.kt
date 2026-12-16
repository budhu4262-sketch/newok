package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val BmDarkColorScheme = darkColorScheme(
    primary = BmPrimary,
    onPrimary = BmOnPrimary,
    primaryContainer = BmPrimaryContainer,
    onPrimaryContainer = BmOnPrimaryContainer,
    secondary = BmSecondary,
    onSecondary = BmOnSecondary,
    secondaryContainer = BmSecondaryContainer,
    onSecondaryContainer = BmOnSecondaryContainer,
    tertiary = BmSuccess,
    onTertiary = BmOnSuccess,
    background = BmSurface,
    onBackground = BmOnSurface,
    surface = BmSurface,
    onSurface = BmOnSurface,
    surfaceVariant = BmSurfaceContainer,
    onSurfaceVariant = BmOnSurfaceVariant,
    surfaceContainer = BmSurfaceContainer,
    surfaceContainerHigh = BmSurfaceContainerHigh,
    surfaceContainerHighest = BmOutlineVariant,
    surfaceContainerLow = BmSurface,
    surfaceContainerLowest = BmSurface,
    outline = BmOutline,
    outlineVariant = BmOutlineVariant,
    error = BmError,
    onError = BmOnError,
)

val BmShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun BmTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = BmDarkColorScheme,
        typography = BmTypography,
        shapes = BmShapes,
        content = content
    )
}
