package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Troubleshoot
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.example.domain.diagnostics.AppReadinessEvaluator
import com.example.domain.diagnostics.AppReadinessItem
import com.example.domain.diagnostics.ReadinessCategory
import com.example.domain.diagnostics.ReadinessTier
import com.example.domain.math.SpeedMath
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import java.util.Locale

/**
 * Layer-7 Application Readiness card translating a completed [SpeedTestRecord] into
 * 4K HDR Streaming, Cloud/Online Gaming, VoIP/Video Calls (with ITU-T G.107 MOS), and Web scores.
 */
@Composable
fun AppReadinessCard(
    record: SpeedTestRecord,
    modifier: Modifier = Modifier
) {
    val report = remember(record) { AppReadinessEvaluator.evaluate(record) }
    val mosColor = when {
        report.mosScore >= 4.2 -> SignalEmerald
        report.mosScore >= 3.8 -> ElectricCyan
        report.mosScore >= 3.3 -> AmberPulse
        else -> SignalCoral
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("app_readiness_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.readiness_card_title),
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(mosColor.copy(alpha = 0.16f))
                    .border(1.dp, mosColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
                    .testTag("mos_score_badge")
            ) {
                Text(
                    text = String.format(Locale.US, "MOS %.2f", report.mosScore),
                    style = MaterialTheme.typography.labelSmall,
                    color = mosColor
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val rows = report.items.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { pair ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    pair.forEach { item ->
                        ReadinessTile(
                            item = item,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadinessTile(
    item: AppReadinessItem,
    modifier: Modifier = Modifier
) {
    val (tierColor, icon) = tierVisuals(item.category, item.tier)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, tierColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(10.dp)
            .testTag("readiness_tile_${item.category.name.lowercase()}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = icon,
                contentDescription = item.category.title,
                tint = tierColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = item.tier.label.uppercase(Locale.US),
                style = MaterialTheme.typography.labelSmall,
                color = tierColor
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.category.title,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = item.headline,
            style = MaterialTheme.typography.labelLarge,
            color = InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = item.detail,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun tierVisuals(category: ReadinessCategory, tier: ReadinessTier): Pair<Color, ImageVector> {
    val color = when (tier) {
        ReadinessTier.OPTIMAL -> SignalEmerald
        ReadinessTier.GOOD -> ElectricCyan
        ReadinessTier.FAIR -> AmberPulse
        ReadinessTier.DEGRADED -> SignalCoral
    }
    val icon = when (category) {
        ReadinessCategory.STREAMING_4K -> Icons.Rounded.LiveTv
        ReadinessCategory.CLOUD_GAMING -> Icons.Rounded.SportsEsports
        ReadinessCategory.VIDEO_VOIP -> Icons.Rounded.PhoneInTalk
        ReadinessCategory.WEB_BROWSING -> Icons.Rounded.Language
    }
    return color to icon
}

/**
 * Surfaces engineering-grade measurement truth: Single-Stream vs. Multi-Stream scaling,
 * p50/p95/p99/Peak download percentiles, RFC 3550 jitter, packet loss %, negotiated HTTP
 * protocol, and a direct CTA into the Deep Network Diagnostics tab.
 */
@Composable
fun MeasurementTruthCard(
    record: SpeedTestRecord,
    unit: SpeedUnit,
    onOpenDiagnostics: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val unitStr = SpeedMath.unitShortLabel(unit)
    val dash = stringResource(R.string.placeholder_dash)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("measurement_truth_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoGraph,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.truth_card_title),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
            record.httpProtocol?.takeIf { it.isNotBlank() }?.let { proto ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(ElectricCyan.copy(alpha = 0.14f))
                        .border(1.dp, ElectricCyan.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .testTag("protocol_badge")
                ) {
                    Text(
                        text = proto.uppercase(Locale.US),
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan
                    )
                }
            }
        }

        // Single-Stream vs. Multi-Stream comparison bar (when measured)
        if (record.singleStreamDownloadMbps != null && record.downloadMbps > 0.0) {
            Spacer(modifier = Modifier.height(10.dp))
            val single = record.singleStreamDownloadMbps
            val multi = record.downloadMbps
            val ratioPct = ((single / multi) * 100.0).coerceIn(0.0, 100.0)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianBg)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(10.dp))
                    .padding(10.dp)
                    .testTag("single_vs_multi_section")
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.label_single_vs_multi),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                    Text(
                        text = String.format(Locale.US, "%.0f%% 1-flow efficiency", ratioPct),
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalEmerald
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "1 Stream: ${SpeedMath.formatSpeedForUnit(single, unit)} $unitStr",
                        style = MaterialTheme.typography.labelLarge,
                        color = ElectricCyan
                    )
                    Text(
                        text = "${record.parallelStreams} Streams: ${SpeedMath.formatSpeedForUnit(multi, unit)} $unitStr",
                        style = MaterialTheme.typography.labelLarge,
                        color = InkPrimary
                    )
                }
            }
        }

        // Percentiles row (p50 / p95 / Peak)
        if (record.p50DownloadMbps != null || record.p95DownloadMbps != null || record.peakDownloadMbps != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                MiniStatChip(
                    label = "p50 Median",
                    value = record.p50DownloadMbps?.let { "${SpeedMath.formatSpeedForUnit(it, unit)} $unitStr" } ?: dash,
                    accent = InkPrimary,
                    modifier = Modifier.weight(1f)
                )
                MiniStatChip(
                    label = "p95",
                    value = record.p95DownloadMbps?.let { "${SpeedMath.formatSpeedForUnit(it, unit)} $unitStr" } ?: dash,
                    accent = ElectricCyan,
                    modifier = Modifier.weight(1f)
                )
                MiniStatChip(
                    label = "Peak",
                    value = record.peakDownloadMbps?.let { "${SpeedMath.formatSpeedForUnit(it, unit)} $unitStr" } ?: dash,
                    accent = SignalEmerald,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // RFC 3550 Jitter & Packet Loss row
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            val rfcJitter = record.rfc3550JitterMs ?: record.jitterMs
            val loss = record.packetLossPercent ?: 0.0
            MiniStatChip(
                label = stringResource(R.string.label_rfc3550_jitter),
                value = String.format(Locale.US, "%.1f ms", rfcJitter),
                accent = AmberPulse,
                modifier = Modifier.weight(1f)
            )
            MiniStatChip(
                label = stringResource(R.string.label_packet_loss),
                value = String.format(Locale.US, "%.1f%%", loss),
                accent = if (loss <= 0.5) SignalEmerald else if (loss <= 2.0) AmberPulse else SignalCoral,
                modifier = Modifier.weight(1f)
            )
        }

        if (onOpenDiagnostics != null) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOpenDiagnostics,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("open_diagnostics_cta_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Troubleshoot,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_open_diagnostics),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun MiniStatChip(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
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
            style = MaterialTheme.typography.labelLarge,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
