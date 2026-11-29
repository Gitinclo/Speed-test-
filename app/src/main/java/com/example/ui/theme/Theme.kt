package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val PulseNetDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = CyanDeep,
    primaryContainer = CardSubtle,
    onPrimaryContainer = ElectricCyan,
    secondary = SignalEmerald,
    onSecondary = EmeraldDeep,
    secondaryContainer = EmeraldDeep,
    onSecondaryContainer = SignalEmerald,
    tertiary = AmberPulse,
    onTertiary = AmberDeep,
    tertiaryContainer = AmberDeep,
    onTertiaryContainer = AmberPulse,
    error = SignalCoral,
    onError = InkPrimary,
    errorContainer = CoralDeep,
    onErrorContainer = SignalCoral,
    background = ObsidianBg,
    onBackground = InkPrimary,
    surface = SurfaceBase,
    onSurface = InkPrimary,
    surfaceVariant = CardElevated,
    onSurfaceVariant = SlateMuted,
    outline = GraphiteBorder,
    outlineVariant = SlateDim
)

@Composable
fun PulseNetTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = PulseNetDarkColorScheme,
        typography = PulseNetTypography,
        content = content
    )
}
