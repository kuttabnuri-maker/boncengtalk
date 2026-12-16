package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorOutlineSubtle = CockpitSurfaceBorder.copy(alpha = 0.55f)

private val BoncengDarkColorScheme = darkColorScheme(
    primary = LiveEmerald,
    onPrimary = OnAccentDark,
    primaryContainer = LiveEmeraldContainer,
    onPrimaryContainer = LiveEmerald,
    secondary = RiderAmber,
    onSecondary = OnAccentDark,
    secondaryContainer = RiderAmberContainer,
    onSecondaryContainer = RiderAmber,
    tertiary = BoncengerCyan,
    onTertiary = OnAccentDark,
    tertiaryContainer = BoncengerCyanContainer,
    onTertiaryContainer = BoncengerCyan,
    error = MuteCrimson,
    onError = TextHighContrast,
    errorContainer = MuteCrimsonContainer,
    onErrorContainer = MuteCrimson,
    background = CockpitVoid,
    onBackground = TextHighContrast,
    surface = CockpitSurface,
    onSurface = TextHighContrast,
    surfaceVariant = CockpitSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = CockpitSurfaceBorder,
    outlineVariant = ColorOutlineSubtle
)

val BoncengShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun BoncengTalkTheme(
    content: @Composable () -> Unit
) {
    // High-contrast OLED Dark Theme intentionally enforced for day/night motorcycle riding visibility
    MaterialTheme(
        colorScheme = BoncengDarkColorScheme,
        typography = BoncengTypography,
        shapes = BoncengShapes,
        content = content
    )
}
