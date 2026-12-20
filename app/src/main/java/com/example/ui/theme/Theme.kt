package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val S3DarkColorScheme = darkColorScheme(
    primary = SignalTeal,
    onPrimary = ObsidianCanvas,
    primaryContainer = SignalTealDim,
    onPrimaryContainer = SignalTealSoft,
    secondary = LogicIndigo,
    onSecondary = ObsidianCanvas,
    secondaryContainer = LogicIndigoDim,
    onSecondaryContainer = TextPrimary,
    tertiary = PrecisionAmber,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = PrecisionAmberDim,
    onTertiaryContainer = PrecisionAmber,
    error = AlertCoral,
    onError = ObsidianCanvas,
    errorContainer = AlertCoralDim,
    onErrorContainer = AlertCoral,
    background = ObsidianCanvas,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateSurfaceHigh,
    surfaceContainerHigh = SlateSurfaceHighest,
    surfaceContainerHighest = SlateSurfaceHighest,
    outline = HairlineBorder,
    outlineVariant = HairlineBorder.copy(alpha = 0.65f),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun S3AgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = S3DarkColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
