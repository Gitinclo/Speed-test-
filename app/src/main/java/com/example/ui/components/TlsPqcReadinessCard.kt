package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GppGood
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.PqcScanTarget
import com.example.domain.diagnostics.QuantumReadinessGrade
import com.example.domain.diagnostics.TlsPqcAuditResult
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
import java.util.Locale

/**
 * Diagnostics Module 6: Live TLS 1.3 & Post-Quantum Cryptography (PQC) Readiness Scanner.
 * Evaluates real HTTPS handshakes, X.509 certificates, and hybrid ML-KEM-768 key exchange
 * against Harvest-Now-Decrypt-Later (HNDL) threats.
 */
@Composable
fun TlsPqcReadinessCard(
    selectedTarget: PqcScanTarget,
    state: DiagnosticModuleState<TlsPqcAuditResult>,
    onSelectTarget: (PqcScanTarget) -> Unit,
    onRunScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showRecommendations by remember { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardElevated)
            .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .padding(16.dp)
            .testTag("diag_tls_pqc_card")
    ) {
        // Header Row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ElectricCyan.copy(alpha = 0.14f))
                        .border(1.dp, ElectricCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = stringResource(R.string.diag_pqc_icon_cd),
                        tint = ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.diag_pqc_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = stringResource(R.string.diag_pqc_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }
            }
            Button(
                onClick = onRunScan,
                enabled = state !is DiagnosticModuleState.Running,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = CyanDeep
                ),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("diag_pqc_scan_button")
            ) {
                if (state is DiagnosticModuleState.Running) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = CyanDeep,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.action_scan_pqc),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Endpoint Target Selector Chips
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            PqcScanTarget.entries.forEach { target ->
                val selected = target == selectedTarget
                FilterChip(
                    selected = selected,
                    onClick = { onSelectTarget(target) },
                    label = { Text(target.label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                        selectedLabelColor = ElectricCyan,
                        containerColor = CardSubtle,
                        labelColor = SlateMuted
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("pqc_target_chip_${target.name.lowercase(Locale.US)}")
                )
            }
        }

        when (state) {
            is DiagnosticModuleState.Idle -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBg)
                        .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("diag_pqc_idle_box")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.diag_pqc_idle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                }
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
                        .testTag("diag_pqc_running_box")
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
                        .testTag("diag_pqc_error_box")
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SignalCoral
                    )
                    OutlinedButton(
                        onClick = onRunScan,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("diag_pqc_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_retry_scan),
                            color = ElectricCyan,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            is DiagnosticModuleState.Ready -> {
                val result = state.data
                val gradeColor = when (result.grade) {
                    QuantumReadinessGrade.QUANTUM_READY -> SignalEmerald
                    QuantumReadinessGrade.HYBRID_TRANSITION -> AmberPulse
                    QuantumReadinessGrade.LEGACY_AT_RISK -> SignalCoral
                }
                val gradeIcon = when (result.grade) {
                    QuantumReadinessGrade.QUANTUM_READY -> Icons.Rounded.GppGood
                    QuantumReadinessGrade.HYBRID_TRANSITION -> Icons.Rounded.Security
                    QuantumReadinessGrade.LEGACY_AT_RISK -> Icons.Rounded.GppMaybe
                }

                // Animated Readiness Gauge + Grade Summary
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianBg)
                        .border(1.dp, gradeColor.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                        .testTag("diag_pqc_verdict_banner")
                ) {
                    QuantumScoreArc(
                        score = result.readinessScore,
                        accentColor = gradeColor,
                        modifier = Modifier.size(66.dp)
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = gradeIcon,
                                contentDescription = result.grade.badge,
                                tint = gradeColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = result.grade.badge,
                                style = MaterialTheme.typography.labelLarge,
                                color = gradeColor,
                                modifier = Modifier.testTag("diag_pqc_grade_badge")
                            )
                        }
                        Text(
                            text = "${result.targetHost} • ${String.format(Locale.US, "%.0f ms", result.handshakeLatencyMs)} TLS",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = result.hndlExposureSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkPrimary
                        )
                    }
                }

                // 2x2 Cryptographic Telemetry Grid
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PqcMetricTile(
                        label = "TLS PROTOCOL",
                        value = result.tlsProtocol,
                        detail = if (result.tlsProtocol.contains("1.3")) "Modern 1-RTT" else "Upgrade to 1.3",
                        accent = if (result.tlsProtocol.contains("1.3")) SignalEmerald else SignalCoral,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("diag_pqc_tile_tls")
                    )
                    PqcMetricTile(
                        label = "KEY EXCHANGE",
                        value = result.keyExchangeGroup,
                        detail = result.kexEvidenceSource,
                        accent = if (result.isHybridPqcKeyExchange) SignalEmerald else AmberPulse,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("diag_pqc_tile_kex")
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PqcMetricTile(
                        label = "POST-GROVER SYMMETRIC",
                        value = "${result.symmetricEffectiveQuantumBits}-bit PQ",
                        detail = result.cipherSuite,
                        accent = if (result.symmetricEffectiveQuantumBits >= 128) SignalEmerald else AmberPulse,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("diag_pqc_tile_cipher")
                    )
                    PqcMetricTile(
                        label = "LEAF CERTIFICATE",
                        value = result.certificateKeyAlgorithm,
                        detail = if (result.certificateDaysRemaining >= 0) {
                            "Valid ${result.certificateDaysRemaining}d • AEAD Sync ${if (result.payloadEnvelopeEncryptionActive) "ON" else "OFF"}"
                        } else {
                            "Expiry unavailable"
                        },
                        accent = if (result.certificateDaysRemaining >= 14) ElectricCyan else AmberPulse,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("diag_pqc_tile_cert")
                    )
                }

                // Expandable Hardening Recommendations
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBg)
                        .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { showRecommendations = !showRecommendations }
                            .testTag("diag_pqc_recommendations_toggle")
                    ) {
                        Text(
                            text = stringResource(R.string.diag_pqc_recommendations_title, result.recommendations.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricCyan
                        )
                        Icon(
                            imageVector = if (showRecommendations) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = SlateMuted
                        )
                    }
                    AnimatedVisibility(visible = showRecommendations) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
                        ) {
                            result.recommendations.forEach { tip ->
                                Text(
                                    text = "• $tip",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuantumScoreArc(
    score: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val animatedFraction by animateFloatAsState(
        targetValue = (score.coerceIn(0, 100) / 100f),
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "pqc_score_arc"
    )
    Box(contentAlignment = Alignment.Center, modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val strokePx = 6.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            drawArc(
                color = CardSubtle,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                color = accentColor,
                startAngle = 135f,
                sweepAngle = 270f * animatedFraction,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = score.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary,
                modifier = Modifier.testTag("diag_pqc_score_value")
            )
            Text(
                text = "/100",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
    }
}

@Composable
private fun PqcMetricTile(
    label: String,
    value: String,
    detail: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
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
        Text(
            text = detail,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
