package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import com.example.domain.model.SpeedUnit
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald

@Composable
fun SpeedometerGauge(
    displaySpeedMbps: Double,
    unit: SpeedUnit,
    phaseLabel: String,
    phaseProgress: Float,
    accentColor: Color,
    isActive: Boolean,
    isWarmUp: Boolean = false,
    peakSpeedMbps: Double? = null,
    loadedLatencyDeltaMs: Double? = null,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.testTag("speedometer_gauge")
    ) {
        CircularSpeedGauge(
            displaySpeedMbps = displaySpeedMbps,
            unit = unit,
            phaseLabel = phaseLabel,
            phaseProgress = phaseProgress,
            accentColor = accentColor,
            isActive = isActive,
            isWarmUp = isWarmUp,
            peakSpeedMbps = peakSpeedMbps,
            loadedLatencyDeltaMs = loadedLatencyDeltaMs
        )
    }
}

fun phaseAccentColor(isUpload: Boolean, isError: Boolean, isComplete: Boolean): Color = when {
    isError -> SignalCoral
    isUpload -> SignalEmerald
    isComplete -> SignalEmerald
    else -> ElectricCyan
}
