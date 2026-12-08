package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.LatencySample
import com.example.domain.model.SpeedTestUiState
import com.example.domain.model.StabilityGrade
import com.example.domain.model.ThroughputStability
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateDim
import com.example.ui.theme.SlateMuted
import java.util.Locale

/**
 * Compact live telemetry cockpit rendered beneath the hero speedometer during active benchmarks.
 * Surfaces protocol negotiation, deterministic throughput stability (CoV %), loaded-RTT delta,
 * live bytes transferred, phase ETA countdown, and real-time parallel stream lane saturation bars.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveTelemetryCockpitStrip(
    uiState: SpeedTestUiState,
    configuredStreams: Int,
    modifier: Modifier = Modifier
) {
    val cockpitCd = stringResource(R.string.cd_live_telemetry_cockpit)
    val accent = when (uiState) {
        is SpeedTestUiState.TestingUpload -> SignalEmerald
        is SpeedTestUiState.TestingPing -> AmberPulse
        else -> ElectricCyan
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("live_telemetry_cockpit")
            .semantics { contentDescription = cockpitCd }
    ) {
        when (uiState) {
            is SpeedTestUiState.TestingPing -> {
                PingCockpitBody(
                    completedProbes = uiState.completedProbes,
                    totalProbes = uiState.totalProbes,
                    packetLossPercent = uiState.packetLossPercent,
                    probeSamples = uiState.probeSamples
                )
            }

            is SpeedTestUiState.TestingDownload -> {
                TransferCockpitBody(
                    accent = ElectricCyan,
                    protocolRaw = uiState.negotiatedProtocol,
                    stability = uiState.stability,
                    bytesTransferred = uiState.bytesTransferred,
                    remainingMillis = uiState.remainingMillis,
                    idlePingMs = uiState.pingMs,
                    loadedPingMs = uiState.loadedPingMs,
                    streamMbps = uiState.streamThroughputMbps,
                    targetStreams = if (uiState.isSingleStreamPhase) 1 else configuredStreams
                )
            }

            is SpeedTestUiState.TestingUpload -> {
                TransferCockpitBody(
                    accent = SignalEmerald,
                    protocolRaw = uiState.negotiatedProtocol,
                    stability = uiState.stability,
                    bytesTransferred = uiState.bytesTransferred,
                    remainingMillis = uiState.remainingMillis,
                    idlePingMs = uiState.pingMs,
                    loadedPingMs = uiState.loadedPingMs,
                    streamMbps = uiState.streamThroughputMbps,
                    targetStreams = configuredStreams
                )
            }

            else -> {
                // Resolving edge lightweight status row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.cockpit_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                    Text(
                        text = stringResource(R.string.isp_detecting),
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan
                    )
                }
            }
        }
    }
}

@Composable
private fun PingCockpitBody(
    completedProbes: Int,
    totalProbes: Int,
    packetLossPercent: Double,
    probeSamples: List<LatencySample>
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = stringResource(R.string.cockpit_title),
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CockpitMetricPill(
                text = stringResource(R.string.cockpit_ping_probes_fmt, completedProbes, totalProbes),
                accent = AmberPulse
            )
            CockpitMetricPill(
                text = stringResource(R.string.cockpit_packet_loss_fmt, packetLossPercent),
                accent = if (packetLossPercent > 0.0) SignalCoral else SignalEmerald
            )
        }
    }

    if (probeSamples.isNotEmpty()) {
        Spacer(modifier = Modifier.height(10.dp))
        val maxRtt = (probeSamples.maxOfOrNull { it.rttMs } ?: 40.0).coerceAtLeast(15.0)
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ObsidianBg.copy(alpha = 0.65f))
                .border(1.dp, GraphiteBorder.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp)
                .testTag("cockpit_ping_sparkbars")
        ) {
            probeSamples.takeLast(16).forEach { sample ->
                val heightFrac = (sample.rttMs / maxRtt).toFloat().coerceIn(0.16f, 1f)
                val barColor = when {
                    sample.rttMs < 30.0 -> SignalEmerald
                    sample.rttMs < 80.0 -> AmberPulse
                    else -> SignalCoral
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(heightFrac)
                        .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                        .background(barColor.copy(alpha = 0.85f))
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransferCockpitBody(
    accent: Color,
    protocolRaw: String?,
    stability: ThroughputStability,
    bytesTransferred: Long,
    remainingMillis: Long,
    idlePingMs: Double,
    loadedPingMs: Double?,
    streamMbps: List<Double>,
    targetStreams: Int
) {
    val protocolLabel = when {
        protocolRaw.isNullOrBlank() -> stringResource(R.string.cockpit_protocol_h2)
        protocolRaw.contains("1.1", ignoreCase = true) -> stringResource(R.string.cockpit_protocol_h1)
        else -> stringResource(R.string.cockpit_protocol_h2)
    }
    val (stabilityText, stabilityColor) = when (stability.grade) {
        StabilityGrade.CALIBRATING -> stringResource(R.string.cockpit_stability_calibrating) to SlateMuted
        StabilityGrade.STEADY -> stringResource(
            R.string.cockpit_stability_cov_fmt,
            stringResource(R.string.cockpit_stability_steady),
            stability.coefficientOfVariationPercent
        ) to SignalEmerald
        StabilityGrade.VARIABLE -> stringResource(
            R.string.cockpit_stability_cov_fmt,
            stringResource(R.string.cockpit_stability_variable),
            stability.coefficientOfVariationPercent
        ) to AmberPulse
        StabilityGrade.UNSTABLE -> stringResource(
            R.string.cockpit_stability_cov_fmt,
            stringResource(R.string.cockpit_stability_unstable),
            stability.coefficientOfVariationPercent
        ) to SignalCoral
    }
    val bloatDeltaMs = loadedPingMs?.let { (it - idlePingMs).coerceAtLeast(0.0) }
    val bloatColor = when {
        bloatDeltaMs == null -> SlateMuted
        bloatDeltaMs < 30.0 -> SignalEmerald
        bloatDeltaMs < 80.0 -> AmberPulse
        else -> SignalCoral
    }
    val mbTransferred = bytesTransferred / 1_000_000.0
    val etaSeconds = (remainingMillis / 1_000.0).coerceAtLeast(0.0)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = stringResource(R.string.cockpit_title),
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.cockpit_bytes_mb_fmt, mbTransferred),
                style = MaterialTheme.typography.labelSmall,
                color = InkPrimary,
                modifier = Modifier.testTag("cockpit_bytes_label")
            )
            Text(
                text = stringResource(R.string.cockpit_eta_fmt, etaSeconds),
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                modifier = Modifier.testTag("cockpit_eta_label")
            )
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        CockpitMetricPill(
            text = protocolLabel,
            accent = accent,
            modifier = Modifier.testTag("cockpit_protocol_pill")
        )
        CockpitMetricPill(
            text = stabilityText,
            accent = stabilityColor,
            modifier = Modifier.testTag("cockpit_stability_pill")
        )
        if (bloatDeltaMs != null) {
            CockpitMetricPill(
                text = stringResource(R.string.cockpit_loaded_delta_fmt, bloatDeltaMs),
                accent = bloatColor,
                modifier = Modifier.testTag("cockpit_bloat_pill")
            )
        }
    }

    val safeTarget = targetStreams.coerceIn(1, 16)
    val displayedLanes = if (streamMbps.isNotEmpty()) {
        streamMbps.take(16)
    } else {
        List(safeTarget) { 0.0 }
    }
    val activeCount = displayedLanes.count { it > 0.05 }
    val peakLaneMbps = (displayedLanes.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
    val lanesCd = stringResource(R.string.cd_stream_lanes_bars)

    Spacer(modifier = Modifier.height(10.dp))

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = stringResource(R.string.cockpit_streams_header, activeCount, displayedLanes.size),
            style = MaterialTheme.typography.labelSmall,
            color = SlateDim
        )
        val topLane = displayedLanes.maxOrNull() ?: 0.0
        if (topLane > 0.05) {
            Text(
                text = String.format(Locale.US, "max %.1f Mbps/lane", topLane),
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
    }

    Spacer(modifier = Modifier.height(6.dp))

    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.65f))
            .border(1.dp, GraphiteBorder.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("cockpit_stream_lanes")
            .semantics { contentDescription = lanesCd }
    ) {
        displayedLanes.forEachIndexed { idx, mbps ->
            val targetFrac = if (mbps > 0.05) {
                (mbps / peakLaneMbps).toFloat().coerceIn(0.14f, 1f)
            } else {
                0.08f
            }
            val animatedFrac by animateFloatAsState(
                targetValue = targetFrac,
                animationSpec = spring(
                    stiffness = Spring.StiffnessMediumLow,
                    dampingRatio = Spring.DampingRatioNoBouncy
                ),
                label = "stream_lane_$idx"
            )
            val isLaneHot = mbps > 0.05
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(animatedFrac)
                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(
                                if (isLaneHot) {
                                    Brush.verticalGradient(
                                        colors = listOf(accent, accent.copy(alpha = 0.35f))
                                    )
                                } else {
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            GraphiteBorder.copy(alpha = 0.8f),
                                            GraphiteBorder.copy(alpha = 0.4f)
                                        )
                                    )
                                }
                            )
                    )
                }
                if (displayedLanes.size <= 8) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.cockpit_stream_lane_fmt, idx + 1),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isLaneHot) SlateMuted else SlateDim,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun CockpitMetricPill(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .clip(RoundedCornerShape(8.dp))
            .background(CardSubtle)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = InkPrimary,
            maxLines = 1
        )
    }
}
