package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.diagnostics.BurstPacketLossMetrics
import com.example.domain.diagnostics.DevicePowerRuntimeSnapshot
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.NetworkPrivacyPosture
import com.example.domain.diagnostics.PrivacyPostureGrade
import com.example.domain.diagnostics.ProtocolSuiteAuditResult
import com.example.domain.diagnostics.ProtocolSuiteTarget
import com.example.domain.diagnostics.ProtocolTimingBreakdown
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import java.util.Locale

@Composable
fun ProtocolBurstPrivacyCard(
    selectedTarget: ProtocolSuiteTarget,
    state: DiagnosticModuleState<ProtocolSuiteAuditResult>,
    onSelectTarget: (ProtocolSuiteTarget) -> Unit,
    onRunAudit: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showRecommendations by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("diag_protocol_suite_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NetworkCheck,
                    contentDescription = stringResource(R.string.diag_protocol_suite_icon_cd),
                    tint = ElectricCyan,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = stringResource(R.string.diag_protocol_suite_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.diag_protocol_suite_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onRunAudit,
                enabled = state !is DiagnosticModuleState.Running,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("run_protocol_suite_button")
            ) {
                Text(
                    text = stringResource(R.string.action_run_probe),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Target endpoint selector chips (3 compact targets laid out evenly without nested scroll)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ProtocolSuiteTarget.entries.forEach { target ->
                val isSelected = target == selectedTarget
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (isSelected) ElectricCyan.copy(alpha = 0.16f) else ObsidianBg)
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) ElectricCyan else GraphiteBorder,
                            shape = RoundedCornerShape(50)
                        )
                        .clickable { onSelectTarget(target) }
                        .minimumInteractiveComponentSize()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag("protocol_target_${target.name.lowercase(Locale.US)}")
                ) {
                    Text(
                        text = target.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) ElectricCyan else SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (state) {
            is DiagnosticModuleState.Idle -> {
                Text(
                    text = stringResource(R.string.diag_protocol_suite_idle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted,
                    modifier = Modifier.testTag("diag_protocol_suite_idle")
                )
            }

            is DiagnosticModuleState.Running -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBg)
                        .border(1.dp, ElectricCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(14.dp)
                        .testTag("diag_protocol_suite_running")
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.5.dp,
                        color = ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = state.statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkPrimary
                    )
                }
            }

            is DiagnosticModuleState.Error -> {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SignalCoral.copy(alpha = 0.12f))
                        .border(1.dp, SignalCoral.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("diag_protocol_suite_error")
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SignalCoral
                    )
                    OutlinedButton(
                        onClick = onRunAudit,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = InkPrimary),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("retry_protocol_suite_button")
                    ) {
                        Text(
                            text = stringResource(R.string.action_retry_scan),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            is DiagnosticModuleState.Ready -> {
                val res = state.data
                val scoreColor = when {
                    res.overallScore >= 85 -> SignalEmerald
                    res.overallScore >= 65 -> ElectricCyan
                    res.overallScore >= 45 -> AmberPulse
                    else -> SignalCoral
                }

                // 1. Top score + HTTP/3 Alt-Svc & Negotiated Protocol Banner
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBg)
                        .border(1.dp, scoreColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("protocol_suite_score_banner")
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${res.targetLabel} • ${res.targetHost}",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (res.protocolTiming.http3Advertised) {
                                "${res.protocolTiming.negotiatedProtocol} • HTTP/3 Ready (${res.protocolTiming.altSvcSummary ?: "h3"})"
                            } else {
                                "${res.protocolTiming.negotiatedProtocol} • HTTP/3 Not Advertised"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (res.protocolTiming.http3Advertised) SignalEmerald else AmberPulse,
                            modifier = Modifier.testTag("protocol_http3_badge")
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(scoreColor.copy(alpha = 0.16f))
                            .border(1.dp, scoreColor.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${res.overallScore}/100",
                            style = MaterialTheme.typography.titleMedium,
                            color = scoreColor
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 2. Animated Protocol Timing Waterfall (DNS -> TCP -> TLS -> TTFB) + DoH Comparison
                ProtocolWaterfallSection(timing = res.protocolTiming)

                Spacer(modifier = Modifier.height(12.dp))

                // 3. 12-Slot Burst Packet-Loss & Micro-Jitter Visualizer
                BurstPacketLossSection(burst = res.burstMetrics)

                Spacer(modifier = Modifier.height(12.dp))

                // 4. Privacy & Path Posture Banner (VPN / Private DNS / Redacted Proxy)
                PrivacyPostureSection(privacy = res.privacyPosture)

                Spacer(modifier = Modifier.height(10.dp))

                // 5. Battery & Adaptive Background Execution Guardrails Strip
                PowerRuntimeSection(power = res.powerRuntime)

                Spacer(modifier = Modifier.height(10.dp))

                // 6. Expandable Recommendations Checklist
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBg)
                        .border(1.dp, GraphiteBorder, RoundedCornerShape(10.dp))
                        .clickable { showRecommendations = !showRecommendations }
                        .minimumInteractiveComponentSize()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("protocol_recommendations_toggle")
                ) {
                    Text(
                        text = stringResource(
                            R.string.diag_protocol_recommendations_title,
                            res.recommendations.size
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = InkPrimary
                    )
                    Icon(
                        imageVector = if (showRecommendations) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = ElectricCyan
                    )
                }

                AnimatedVisibility(visible = showRecommendations) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("protocol_recommendations_list")
                    ) {
                        res.recommendations.forEach { tip ->
                            Text(
                                text = "• $tip",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SlateMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProtocolWaterfallSection(timing: ProtocolTimingBreakdown) {
    val total = (timing.dnsMs + timing.tcpMs + timing.tlsMs + timing.ttfbMs).coerceAtLeast(1.0)
    val animatedFill by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "protocol_waterfall_fill"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "PROTOCOL HANDSHAKE WATERFALL",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
            Text(
                text = String.format(Locale.US, "Total %.1f ms", timing.totalMs),
                style = MaterialTheme.typography.labelLarge,
                color = ElectricCyan
            )
        }
        Spacer(modifier = Modifier.height(8.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .testTag("protocol_waterfall_canvas")
        ) {
            val w = size.width * animatedFill
            val h = size.height
            drawRoundRect(color = CardSubtle, cornerRadius = CornerRadius(h / 2f, h / 2f))

            val segments = listOf(
                (timing.dnsMs / total).toFloat() to ElectricCyan,
                (timing.tcpMs / total).toFloat() to SignalEmerald,
                (timing.tlsMs / total).toFloat() to AmberPulse,
                (timing.ttfbMs / total).toFloat() to SignalCoral
            )
            var cursor = 0f
            segments.forEach { (frac, color) ->
                val segW = (w * frac).coerceAtLeast(if (frac > 0f) 4f else 0f)
                if (segW > 0f && cursor < w) {
                    val drawW = segW.coerceAtMost(w - cursor)
                    drawRect(
                        color = color,
                        topLeft = Offset(cursor, 0f),
                        size = Size(drawW, h)
                    )
                    cursor += drawW
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            TimingMiniChip("DNS", timing.dnsMs, ElectricCyan, Modifier.weight(1f))
            TimingMiniChip("TCP", timing.tcpMs, SignalEmerald, Modifier.weight(1f))
            TimingMiniChip("TLS", timing.tlsMs, AmberPulse, Modifier.weight(1f))
            TimingMiniChip("TTFB", timing.ttfbMs, SignalCoral, Modifier.weight(1f))
        }

        Spacer(modifier = Modifier.height(8.dp))

        val sysDns = timing.systemDnsMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "—"
        val dohDns = timing.dohDnsMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "Unavailable"
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "System DNS: $sysDns",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
            Text(
                text = "DoH (1.1.1.1): $dohDns",
                style = MaterialTheme.typography.labelSmall,
                color = if (timing.dohDnsMs != null) SignalEmerald else AmberPulse
            )
        }
    }
}

@Composable
private fun TimingMiniChip(
    label: String,
    valueMs: Double,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CardSubtle)
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent
        )
        Text(
            text = String.format(Locale.US, "%.0fms", valueMs),
            style = MaterialTheme.typography.labelLarge,
            color = InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BurstPacketLossSection(burst: BurstPacketLossMetrics) {
    val lossColor = when {
        burst.lossPercent == 0.0 -> SignalEmerald
        burst.lossPercent < 5.0 -> AmberPulse
        else -> SignalCoral
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "BURST PACKET LOSS & JITTER (${burst.receivedCount}/${burst.sentCount})",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
            Text(
                text = "Stability ${burst.stabilityScore}/100",
                style = MaterialTheme.typography.labelLarge,
                color = lossColor
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        val maxRtt = burst.slots.mapNotNull { it.rttMs }.maxOrNull()?.coerceAtLeast(25.0) ?: 100.0
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .testTag("burst_loss_strip_canvas")
        ) {
            val count = burst.slots.size.coerceAtLeast(1)
            val gap = 6f
            val slotW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(4f)
            burst.slots.forEachIndexed { idx, slot ->
                val x = idx * (slotW + gap)
                // Background track
                drawRoundRect(
                    color = CardSubtle,
                    topLeft = Offset(x, 0f),
                    size = Size(slotW, size.height),
                    cornerRadius = CornerRadius(4f, 4f)
                )
                if (slot.succeeded && slot.rttMs != null) {
                    val normH = ((slot.rttMs / maxRtt).toFloat().coerceIn(0.22f, 1f)) * size.height
                    val barColor = if (slot.isJitterSpike) AmberPulse else SignalEmerald
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, size.height - normH),
                        size = Size(slotW, normH),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                } else {
                    // Lost probe full coral alert slot
                    drawRoundRect(
                        color = SignalCoral,
                        topLeft = Offset(x, size.height * 0.2f),
                        size = Size(slotW, size.height * 0.8f),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            CompactStatBox(
                label = "Packet Loss",
                value = String.format(Locale.US, "%.1f%%", burst.lossPercent),
                accent = lossColor,
                modifier = Modifier.weight(1f)
            )
            CompactStatBox(
                label = "P50 / P95",
                value = if (burst.p50Ms != null && burst.p95Ms != null) {
                    String.format(Locale.US, "%.0f / %.0fms", burst.p50Ms, burst.p95Ms)
                } else {
                    "—"
                },
                accent = ElectricCyan,
                modifier = Modifier.weight(1f)
            )
            CompactStatBox(
                label = "Jitter",
                value = burst.jitterMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "—",
                accent = if ((burst.jitterMs ?: 0.0) > 15.0) AmberPulse else SignalEmerald,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PrivacyPostureSection(privacy: NetworkPrivacyPosture) {
    val gradeColor = when (privacy.grade) {
        PrivacyPostureGrade.HARDENED -> SignalEmerald
        PrivacyPostureGrade.PROTECTED -> ElectricCyan
        PrivacyPostureGrade.ADVISORY -> AmberPulse
        PrivacyPostureGrade.EXPOSED -> SignalCoral
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(gradeColor.copy(alpha = 0.11f))
            .border(1.dp, gradeColor.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("privacy_posture_banner")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = gradeColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Privacy & Path: ${privacy.grade.label}",
                    style = MaterialTheme.typography.titleSmall,
                    color = gradeColor
                )
            }
            Text(
                text = privacy.signalSummary,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = privacy.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = InkPrimary
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            StatusPill(
                label = if (privacy.vpnActive) "VPN Active" else "No VPN",
                accent = if (privacy.vpnActive) SignalEmerald else SlateMuted
            )
            StatusPill(
                label = if (privacy.privateDnsActive) "Private DNS" else "DNS Cleartext",
                accent = if (privacy.privateDnsActive) SignalEmerald else AmberPulse
            )
            StatusPill(
                label = if (privacy.httpProxyDetected) "Proxy Detected" else "Direct Proxy",
                accent = if (privacy.httpProxyDetected) AmberPulse else SignalEmerald
            )
        }
    }
}

@Composable
private fun PowerRuntimeSection(power: DevicePowerRuntimeSnapshot) {
    val accent = if (power.decision.allowed) SignalEmerald else AmberPulse

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("power_runtime_strip")
    ) {
        Icon(
            imageVector = Icons.Rounded.BatteryChargingFull,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Background Power Guardrails • ${power.batteryPercent}%${if (power.isCharging) " (Charging)" else ""}",
                style = MaterialTheme.typography.labelMedium,
                color = InkPrimary
            )
            Text(
                text = "${power.decision.reason} • Power Saver: ${if (power.isPowerSaveMode) "On" else "Off"} • Data Saver: ${power.dataSaverStatus.label}",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
    }
}

@Composable
private fun CompactStatBox(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CardSubtle)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StatusPill(label: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
