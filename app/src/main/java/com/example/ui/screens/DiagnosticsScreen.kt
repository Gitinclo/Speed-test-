package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Troubleshoot
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.diagnostics.BottleneckVerdict
import com.example.domain.diagnostics.ConcurrencySweepPreset
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.DualStackNatResult
import com.example.domain.diagnostics.LanWanDiagnosticResult
import com.example.domain.diagnostics.MultiRegionPathResult
import com.example.domain.diagnostics.NatClassification
import com.example.domain.diagnostics.PqcScanTarget
import com.example.domain.diagnostics.ProtocolSuiteTarget
import com.example.domain.diagnostics.RegionLatencyProbe
import com.example.domain.diagnostics.StackPreference
import com.example.ui.components.ConcurrencyBenchmarkCard
import com.example.ui.components.MemoryAndStorageVitalsCard
import com.example.ui.components.ProFeatureLockOverlay
import com.example.ui.components.ProtocolBurstPrivacyCard
import com.example.ui.components.SocketEfficiencyLabCard
import com.example.ui.components.TlsPqcReadinessCard
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.CyanDeep
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.viewmodel.DiagnosticsUiState
import java.util.Locale

@Composable
fun DiagnosticsScreen(
    uiState: DiagnosticsUiState,
    onRunAll: () -> Unit,
    onCancelAll: () -> Unit,
    onRunLanWan: () -> Unit,
    onRunDualStack: () -> Unit,
    onRunMultiRegion: () -> Unit,
    hasProAccess: Boolean = true,
    onUnlockPro: () -> Unit = {},
    onSelectSocketLabConnections: (Long) -> Unit = {},
    onSelectSocketLabRamGb: (Int) -> Unit = {},
    onSelectConcurrencyPreset: (ConcurrencySweepPreset) -> Unit = {},
    onRunConcurrencyBenchmark: () -> Unit = {},
    onSelectPqcTarget: (PqcScanTarget) -> Unit = {},
    onRunTlsPqcAudit: () -> Unit = {},
    onSelectProtocolTarget: (ProtocolSuiteTarget) -> Unit = {},
    onRunProtocolSuiteAudit: () -> Unit = {},
    onRefreshMemoryVitals: () -> Unit = {},
    onOptimizeMemoryStorage: () -> Unit = {},
    onAiAnalyzeDiagnostics: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Troubleshoot,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(26.dp)
                )
                Text(
                    text = stringResource(R.string.diagnostics_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = InkPrimary
                )
            }
            Text(
                text = stringResource(R.string.diagnostics_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )

            if (uiState.isAnyRunning) {
                OutlinedButton(
                    onClick = onCancelAll,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalCoral),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("cancel_all_diagnostics_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_cancel_diagnostics),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            } else {
                Button(
                    onClick = if (hasProAccess) onRunAll else onRunLanWan,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = CyanDeep
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("run_all_diagnostics_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (hasProAccess) {
                            stringResource(R.string.action_run_all_diagnostics)
                        } else {
                            "Run Free LAN / WAN Check"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            if (onAiAnalyzeDiagnostics != null) {
                DiagnosticsAiCopilotCard(onAnalyze = onAiAnalyzeDiagnostics)
            }

            // Module 1: LAN vs WAN Bottleneck Isolation (Always Free!)
            LanWanDiagnosticCard(
                state = uiState.lanWan,
                onRun = onRunLanWan
            )

            // Module 2: IPv4 vs IPv6 Dual-Stack & CGNAT (Pro)
            if (hasProAccess) {
                DualStackNatDiagnosticCard(
                    state = uiState.dualStackNat,
                    onRun = onRunDualStack
                )
            } else {
                ProFeatureLockOverlay(
                    featureTitle = stringResource(R.string.diag_dual_stack_title),
                    featureDescription = stringResource(R.string.diag_dual_stack_idle),
                    onUnlockClick = onUnlockPro,
                    tag = "diag_dual_stack_pro_lock"
                )
            }

            // Module 3: Multi-Region Path Latency Comparison (Pro)
            if (hasProAccess) {
                MultiRegionPathDiagnosticCard(
                    state = uiState.multiRegion,
                    partialProbes = uiState.partialRegionProbes,
                    onRun = onRunMultiRegion
                )
            } else {
                ProFeatureLockOverlay(
                    featureTitle = stringResource(R.string.diag_multi_region_title),
                    featureDescription = stringResource(R.string.diag_multi_region_idle),
                    onUnlockClick = onUnlockPro,
                    tag = "diag_multi_region_pro_lock"
                )
            }

            // Module 4: Multi-Connection Concurrency Benchmark (Live Network Sweep)
            ConcurrencyBenchmarkCard(
                selectedPreset = uiState.selectedConcurrencyPreset,
                state = uiState.concurrencyBenchmark,
                partialTiers = uiState.partialConcurrencyTiers,
                onSelectPreset = onSelectConcurrencyPreset,
                onRun = onRunConcurrencyBenchmark
            )

            // Module 5: Kernel vs. Userspace Socket Efficiency & 16M-Server Memory Lab
            SocketEfficiencyLabCard(
                report = uiState.socketLabReport,
                onSelectTargetConnections = onSelectSocketLabConnections,
                onSelectRamBudget = onSelectSocketLabRamGb
            )

            // Module 6: Live TLS 1.3 & Post-Quantum Cryptography (PQC) Readiness Scanner
            TlsPqcReadinessCard(
                selectedTarget = uiState.selectedPqcTarget,
                state = uiState.tlsPqcAudit,
                onSelectTarget = onSelectPqcTarget,
                onRunScan = onRunTlsPqcAudit
            )

            // Module 7: Protocol (DNS/DoH/HTTP/3), Burst Packet Loss, Privacy & Power Guardrails
            ProtocolBurstPrivacyCard(
                selectedTarget = uiState.selectedProtocolTarget,
                state = uiState.protocolSuiteAudit,
                onSelectTarget = onSelectProtocolTarget,
                onRunAudit = onRunProtocolSuiteAudit
            )

            // Module 8: Live Android Vitals RAM & ROM Optimizer (Play Feb 2027 Compliance)
            MemoryAndStorageVitalsCard(
                report = uiState.memoryStorageVitals,
                isOptimizing = uiState.isOptimizingMemoryStorage,
                lastOptimizationMessage = uiState.lastMemoryOptimizationSummary,
                onRefresh = onRefreshMemoryVitals,
                onOptimizeNow = onOptimizeMemoryStorage
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DiagnosticsAiCopilotCard(
    onAnalyze: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, SignalEmerald.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("diag_ai_copilot_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = SignalEmerald,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.diag_ai_copilot_title),
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        }
        Text(
            text = stringResource(R.string.diag_ai_copilot_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )
        OutlinedButton(
            onClick = onAnalyze,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalEmerald),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .minimumInteractiveComponentSize()
                .testTag("diag_ai_analyze_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.diag_ai_copilot_action),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
private fun LanWanDiagnosticCard(
    state: DiagnosticModuleState<LanWanDiagnosticResult>,
    onRun: () -> Unit
) {
    DiagnosticModuleShell(
        title = stringResource(R.string.diag_lan_wan_title),
        icon = Icons.Rounded.Router,
        isRunning = state is DiagnosticModuleState.Running,
        onRun = onRun,
        runButtonTag = "run_lan_wan_button",
        cardTag = "diag_lan_wan_card"
    ) {
        when (state) {
            is DiagnosticModuleState.Idle -> {
                Text(
                    text = stringResource(R.string.diag_lan_wan_idle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
            }
            is DiagnosticModuleState.Running -> {
                RunningStatusRow(state.statusText)
            }
            is DiagnosticModuleState.Error -> {
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalCoral
                )
            }
            is DiagnosticModuleState.Ready -> {
                val res = state.data
                val verdictColor = when (res.verdict) {
                    BottleneckVerdict.HEALTHY -> SignalEmerald
                    BottleneckVerdict.LOCAL_WIFI_OR_ROUTER -> AmberPulse
                    BottleneckVerdict.ROUTER_BUFFERBLOAT -> AmberPulse
                    BottleneckVerdict.ISP_OR_WAN -> SignalCoral
                    BottleneckVerdict.OFFLINE -> SignalCoral
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(verdictColor.copy(alpha = 0.14f))
                        .border(1.dp, verdictColor.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("lan_wan_verdict_banner")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = res.verdict.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = verdictColor
                        )
                        Text(
                            text = res.explanation,
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = res.recommendation,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    DiagMetricTile(
                        label = "Gateway Hop",
                        value = res.gatewayRttMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "—",
                        sub = res.gatewayIp ?: "No gateway",
                        accent = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    DiagMetricTile(
                        label = "WAN Edge Hop",
                        value = res.wanRttMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "—",
                        sub = "Configured edge",
                        accent = SignalEmerald,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (res.wifiBandLabel != null || res.wifiRssiDbm != null || res.wifiLinkSpeedMbps != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        DiagMetricTile(
                            label = "Wi-Fi Band",
                            value = res.wifiBandLabel ?: "—",
                            sub = null,
                            accent = InkPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        DiagMetricTile(
                            label = "RSSI",
                            value = res.wifiRssiDbm?.let { "$it dBm" } ?: "—",
                            sub = null,
                            accent = if ((res.wifiRssiDbm ?: -50) <= -72) AmberPulse else SignalEmerald,
                            modifier = Modifier.weight(1f)
                        )
                        DiagMetricTile(
                            label = "PHY Rate",
                            value = res.wifiLinkSpeedMbps?.let { "$it Mbps" } ?: "—",
                            sub = null,
                            accent = ElectricCyan,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DualStackNatDiagnosticCard(
    state: DiagnosticModuleState<DualStackNatResult>,
    onRun: () -> Unit
) {
    DiagnosticModuleShell(
        title = stringResource(R.string.diag_dual_stack_title),
        icon = Icons.Rounded.Dns,
        isRunning = state is DiagnosticModuleState.Running,
        onRun = onRun,
        runButtonTag = "run_dual_stack_button",
        cardTag = "diag_dual_stack_card"
    ) {
        when (state) {
            is DiagnosticModuleState.Idle -> {
                Text(
                    text = stringResource(R.string.diag_dual_stack_idle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
            }
            is DiagnosticModuleState.Running -> {
                RunningStatusRow(state.statusText)
            }
            is DiagnosticModuleState.Error -> {
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalCoral
                )
            }
            is DiagnosticModuleState.Ready -> {
                val res = state.data
                val natColor = when (res.natClassification) {
                    NatClassification.DIRECT_PUBLIC -> SignalEmerald
                    NatClassification.STANDARD_NAT -> ElectricCyan
                    NatClassification.CGNAT -> AmberPulse
                    NatClassification.DOUBLE_NAT_OR_VPN -> ElectricCyan
                    NatClassification.UNKNOWN -> SlateMuted
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    DiagMetricTile(
                        label = "IPv4 Stack",
                        value = if (res.ipv4Reachable && res.ipv4RttMs != null) {
                            String.format(Locale.US, "%.1f ms", res.ipv4RttMs)
                        } else {
                            "Unavailable"
                        },
                        sub = res.ipv4ResolvedHost ?: "No A record",
                        accent = if (res.ipv4Reachable) ElectricCyan else SlateMuted,
                        modifier = Modifier.weight(1f)
                    )
                    DiagMetricTile(
                        label = "IPv6 Stack",
                        value = if (res.ipv6Reachable && res.ipv6RttMs != null) {
                            String.format(Locale.US, "%.1f ms", res.ipv6RttMs)
                        } else {
                            "Unavailable"
                        },
                        sub = res.ipv6ResolvedHost ?: "No AAAA / route",
                        accent = if (res.ipv6Reachable) SignalEmerald else SlateMuted,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                val stackBadgeColor = when (res.stackPreference) {
                    StackPreference.IPV6_PREFERRED -> SignalEmerald
                    StackPreference.IPV4_PREFERRED -> ElectricCyan
                    StackPreference.IPV4_ONLY, StackPreference.IPV6_ONLY -> AmberPulse
                    StackPreference.UNREACHABLE -> SignalCoral
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBg)
                        .border(1.dp, GraphiteBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = res.stackPreference.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = stackBadgeColor
                    )
                    res.rttDeltaMs?.let { delta ->
                        Text(
                            text = String.format(Locale.US, "Δ %.1f ms", delta),
                            style = MaterialTheme.typography.labelLarge,
                            color = InkPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(natColor.copy(alpha = 0.12f))
                        .border(1.dp, natColor.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("nat_classification_banner")
                ) {
                    Text(
                        text = res.natClassification.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = natColor
                    )
                    Text(
                        text = res.natClassification.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkPrimary
                    )
                    val ipTrail = buildList {
                        res.localIpv4?.let { add("LAN $it") }
                        res.publicIp?.let { add("Public $it") }
                    }.joinToString("  →  ")
                    if (ipTrail.isNotBlank()) {
                        Text(
                            text = ipTrail,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiRegionPathDiagnosticCard(
    state: DiagnosticModuleState<MultiRegionPathResult>,
    partialProbes: List<RegionLatencyProbe>,
    onRun: () -> Unit
) {
    DiagnosticModuleShell(
        title = stringResource(R.string.diag_multi_region_title),
        icon = Icons.Rounded.Public,
        isRunning = state is DiagnosticModuleState.Running,
        onRun = onRun,
        runButtonTag = "run_multi_region_button",
        cardTag = "diag_multi_region_card"
    ) {
        when (state) {
            is DiagnosticModuleState.Idle -> {
                Text(
                    text = stringResource(R.string.diag_multi_region_idle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
            }
            is DiagnosticModuleState.Running -> {
                RunningStatusRow(state.statusText)
                if (partialProbes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    RegionBarsList(probes = partialProbes, fastestRegionCode = null)
                }
            }
            is DiagnosticModuleState.Error -> {
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalCoral
                )
            }
            is DiagnosticModuleState.Ready -> {
                val res = state.data
                if (res.fastestRegion != null && res.fastestRttMs != null) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SignalEmerald.copy(alpha = 0.14f))
                            .border(1.dp, SignalEmerald.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Fastest PoP: ${res.fastestRegion.displayName}",
                            style = MaterialTheme.typography.labelLarge,
                            color = SignalEmerald,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = String.format(Locale.US, "%.1f ms", res.fastestRttMs),
                            style = MaterialTheme.typography.labelLarge,
                            color = InkPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
                RegionBarsList(
                    probes = res.probes,
                    fastestRegionCode = res.fastestRegion?.code
                )
            }
        }
    }
}

@Composable
private fun RegionBarsList(
    probes: List<RegionLatencyProbe>,
    fastestRegionCode: String?
) {
    val maxRtt = probes.mapNotNull { it.rttMs }.maxOrNull()?.coerceAtLeast(50.0) ?: 100.0
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        probes.forEach { probe ->
            val isFastest = probe.region.code == fastestRegionCode
            val targetFrac = if (probe.reachable && probe.rttMs != null) {
                (probe.rttMs / maxRtt).toFloat().coerceIn(0.08f, 1f)
            } else {
                0f
            }
            val animatedFrac by animateFloatAsState(
                targetValue = targetFrac,
                animationSpec = spring(stiffness = Spring.StiffnessLow),
                label = "region_bar_${probe.region.code}"
            )
            val barColor = when {
                !probe.reachable -> SignalCoral
                isFastest -> SignalEmerald
                (probe.rttMs ?: 0.0) < 80.0 -> ElectricCyan
                (probe.rttMs ?: 0.0) < 160.0 -> AmberPulse
                else -> SignalCoral
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianBg)
                    .border(
                        width = if (isFastest) 1.5.dp else 1.dp,
                        color = if (isFastest) SignalEmerald.copy(alpha = 0.65f) else GraphiteBorder,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${probe.region.code} • ${probe.region.displayName}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isFastest) SignalEmerald else InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (probe.reachable && probe.rttMs != null) {
                            String.format(Locale.US, "%.1f ms", probe.rttMs)
                        } else {
                            "Timeout"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = barColor
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(CardSubtle)
                ) {
                    if (animatedFrac > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedFrac)
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(barColor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticModuleShell(
    title: String,
    icon: ImageVector,
    isRunning: Boolean,
    onRun: () -> Unit,
    runButtonTag: String,
    cardTag: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag(cardTag)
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
                    imageVector = icon,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onRun,
                enabled = !isRunning,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(runButtonTag)
            ) {
                Text(
                    text = stringResource(R.string.action_run_probe),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun RunningStatusRow(statusText: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = ElectricCyan
        )
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodyMedium,
            color = ElectricCyan
        )
    }
}

@Composable
private fun DiagMetricTile(
    label: String,
    value: String,
    sub: String?,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!sub.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
