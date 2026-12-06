package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.diagnostics.ConcurrencyBenchmarkResult
import com.example.domain.diagnostics.ConcurrencySweepPreset
import com.example.domain.diagnostics.ConcurrencyTierMetric
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.SocketArchitectureComparison
import com.example.domain.diagnostics.SocketArchitectureProfile
import com.example.domain.diagnostics.SocketEfficiencyCalculator
import com.example.domain.diagnostics.SocketLabReport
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
fun SocketEfficiencyLabCard(
    report: SocketLabReport,
    onSelectTargetConnections: (Long) -> Unit,
    onSelectRamBudget: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("socket_efficiency_lab_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Memory,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.diag_socket_lab_title),
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.diag_socket_lab_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.diag_socket_lab_target_label),
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            SocketEfficiencyCalculator.CONNECTION_PRESETS.forEach { presetCount ->
                val selected = report.config.targetConnections == presetCount
                FilterChip(
                    selected = selected,
                    onClick = { onSelectTargetConnections(presetCount) },
                    label = {
                        Text(
                            text = SocketEfficiencyCalculator.formatConnectionCount(presetCount),
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                        selectedLabelColor = ElectricCyan,
                        containerColor = ObsidianBg,
                        labelColor = SlateMuted
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("socket_lab_conn_$presetCount")
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.diag_socket_lab_ram_label),
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            SocketEfficiencyCalculator.RAM_BUDGET_PRESETS_GB.forEach { ramGb ->
                val selected = report.config.ramBudgetGb == ramGb
                FilterChip(
                    selected = selected,
                    onClick = { onSelectRamBudget(ramGb) },
                    label = {
                        Text(
                            text = "$ramGb GB",
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SignalEmerald.copy(alpha = 0.2f),
                        selectedLabelColor = SignalEmerald,
                        containerColor = ObsidianBg,
                        labelColor = SlateMuted
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("socket_lab_ram_$ramGb")
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ElectricCyan.copy(alpha = 0.1f))
                .border(1.dp, ElectricCyan.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                .padding(12.dp)
                .testTag("socket_lab_headline_banner")
        ) {
            Text(
                text = report.singleCoreHeadline,
                style = MaterialTheme.typography.bodyMedium,
                color = InkPrimary
            )
        }

        if (report.ipv4PortCeilingExceeded) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AmberPulse.copy(alpha = 0.12f))
                    .border(1.dp, AmberPulse.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(10.dp)
                    .testTag("socket_lab_ipv4_ceiling_banner")
            ) {
                Text(
                    text = stringResource(
                        R.string.diag_socket_lab_ipv4_ceiling_fmt,
                        SocketEfficiencyCalculator.formatConnectionCount(report.config.targetConnections),
                        report.ipv4IpsRequiredAt65kPorts
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberPulse
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            report.comparisons.forEach { entry ->
                SocketArchitectureComparisonRow(entry = entry)
            }
        }
    }
}

@Composable
private fun SocketArchitectureComparisonRow(
    entry: SocketArchitectureComparison
) {
    val animatedFrac by animateFloatAsState(
        targetValue = entry.ramUtilizationFraction,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "socket_bar_${entry.profile.name}"
    )
    val accentColor = when {
        !entry.fitsInRamBudget -> SignalCoral
        entry.profile == SocketArchitectureProfile.RUST_SMOLTCP_AF_XDP -> SignalEmerald
        entry.profile == SocketArchitectureProfile.NODE_SLAB_EVENT_LOOP -> ElectricCyan
        else -> AmberPulse
    }

    val perConnLabel = when {
        entry.profile.bytesPerConnection >= 1024L * 1024L ->
            "${entry.profile.bytesPerConnection / (1024L * 1024L)} MB/conn"
        entry.profile.bytesPerConnection >= 1024L ->
            String.format(Locale.US, "%.1f KB/conn", entry.profile.bytesPerConnection / 1024.0)
        else ->
            "${entry.profile.bytesPerConnection} B/conn (${entry.profile.guestStateBytes} B slot)"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg)
            .border(
                width = if (entry.profile == SocketArchitectureProfile.RUST_SMOLTCP_AF_XDP) 1.5.dp else 1.dp,
                color = if (entry.fitsInRamBudget) GraphiteBorder else SignalCoral.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = entry.profile.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (entry.fitsInRamBudget) {
                    "FITS • ${SocketEfficiencyCalculator.formatMemoryGb(entry.requiredRamGb)}"
                } else {
                    "OOM • ${SocketEfficiencyCalculator.formatMemoryGb(entry.requiredRamGb)}"
                },
                style = MaterialTheme.typography.labelLarge,
                color = accentColor
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = perConnLabel,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
            Text(
                text = "Max in budget: ${SocketEfficiencyCalculator.formatConnectionCount(entry.maxConnectionsInBudget)}",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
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
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFrac)
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accentColor)
            )
        }
    }
}

@Composable
fun ConcurrencyBenchmarkCard(
    selectedPreset: ConcurrencySweepPreset,
    state: DiagnosticModuleState<ConcurrencyBenchmarkResult>,
    partialTiers: List<ConcurrencyTierMetric>,
    onSelectPreset: (ConcurrencySweepPreset) -> Unit,
    onRun: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isRunning = state is DiagnosticModuleState.Running
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("diag_concurrency_card")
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
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.diag_concurrency_title),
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
                    .testTag("run_concurrency_benchmark_button")
            ) {
                Text(
                    text = stringResource(R.string.action_run_sweep),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            ConcurrencySweepPreset.entries.forEach { preset ->
                FilterChip(
                    selected = selectedPreset == preset,
                    enabled = !isRunning,
                    onClick = { onSelectPreset(preset) },
                    label = {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                        selectedLabelColor = ElectricCyan,
                        containerColor = ObsidianBg,
                        labelColor = SlateMuted
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("concurrency_preset_${preset.name}")
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        when (state) {
            is DiagnosticModuleState.Idle -> {
                Text(
                    text = stringResource(R.string.diag_concurrency_idle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
            }
            is DiagnosticModuleState.Running -> {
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
                        text = state.statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ElectricCyan
                    )
                }
                if (partialTiers.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    ConcurrencyTiersList(tiers = partialTiers, optimalConcurrency = null)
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
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SignalEmerald.copy(alpha = 0.14f))
                        .border(1.dp, SignalEmerald.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("concurrency_verdict_banner")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = res.verdictHeadline,
                            style = MaterialTheme.typography.titleMedium,
                            color = SignalEmerald
                        )
                        Text(
                            text = res.verdictDetail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = "Edge target: ${res.targetHost}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                ConcurrencyTiersList(
                    tiers = res.tiers,
                    optimalConcurrency = res.optimalConcurrency
                )
            }
        }
    }
}

@Composable
private fun ConcurrencyTiersList(
    tiers: List<ConcurrencyTierMetric>,
    optimalConcurrency: Int?
) {
    val peakRps = tiers.maxOfOrNull { it.requestsPerSecond }?.coerceAtLeast(1.0) ?: 1.0
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiers.forEach { tier ->
            val isOptimal = tier.concurrencyLevel == optimalConcurrency
            val targetFrac = (tier.requestsPerSecond / peakRps).toFloat().coerceIn(0.08f, 1f)
            val animatedFrac by animateFloatAsState(
                targetValue = targetFrac,
                animationSpec = spring(stiffness = Spring.StiffnessLow),
                label = "concurrency_tier_${tier.concurrencyLevel}"
            )
            val accent = when {
                tier.completedRequests == 0 -> SignalCoral
                isOptimal -> SignalEmerald
                else -> ElectricCyan
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianBg)
                    .border(
                        width = if (isOptimal) 1.5.dp else 1.dp,
                        color = if (isOptimal) SignalEmerald.copy(alpha = 0.65f) else GraphiteBorder,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${tier.concurrencyLevel} streams (${tier.completedRequests}/${tier.completedRequests + tier.failedRequests} ok)",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isOptimal) SignalEmerald else InkPrimary
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f req/s", tier.requestsPerSecond),
                        style = MaterialTheme.typography.labelLarge,
                        color = accent
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "P50 %.1f ms • P99 %.1f ms • Reuse %.0f%% • Heap +%d KB",
                        tier.p50Ms,
                        tier.p99Ms,
                        tier.reusedConnectionRatio * 100.0,
                        tier.heapDeltaKb
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(CardSubtle)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedFrac)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(accent)
                    )
                }
            }
        }
    }
}
