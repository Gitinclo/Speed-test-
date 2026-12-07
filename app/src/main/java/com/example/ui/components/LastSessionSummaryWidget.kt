package com.example.ui.components

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.math.SpeedMath
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.HealthStatus
import com.example.domain.model.LastSessionSummary
import com.example.domain.model.LastSessionSummaryCalculator
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SurfaceBase
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LastSessionSummaryWidget(
    summary: LastSessionSummary,
    speedUnit: SpeedUnit,
    onOpenHistory: (() -> Unit)? = null,
    onRunHealthCheck: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val latest = summary.latestRecord
    val uptime = summary.uptime
    val unitStr = when (speedUnit) {
        SpeedUnit.MBPS -> stringResource(R.string.unit_mbps)
        SpeedUnit.MB_PER_SEC -> stringResource(R.string.unit_mb_per_sec)
        SpeedUnit.GBPS -> stringResource(R.string.unit_gbps)
    }

    val statusColor = healthStatusColor(uptime.latestHealthStatus)
    val statusLabel = when (uptime.latestHealthStatus) {
        HealthStatus.HEALTHY -> stringResource(R.string.last_session_uptime_status_healthy)
        HealthStatus.DEGRADED -> stringResource(R.string.last_session_uptime_status_degraded)
        HealthStatus.METERED_FALLBACK -> stringResource(R.string.last_session_uptime_status_metered)
        HealthStatus.OFFLINE -> stringResource(R.string.last_session_uptime_status_offline)
        null -> stringResource(R.string.last_session_uptime_status_untracked)
    }

    val timestampLabel = remember(latest?.timestampMillis) {
        latest?.timestampMillis?.let { ts ->
            SimpleDateFormat("MMM d • HH:mm", Locale.US).format(Date(ts))
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ElectricCyan.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.12f, 0f),
                        radius = size.width * 0.72f
                    )
                )
            }
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("last_session_summary_widget")
    ) {
        // Header row: title + timestamp/context + status pill / History link
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(SurfaceBase)
                        .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.last_session_title),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan
                    )
                    Text(
                        text = if (latest != null && timestampLabel != null) {
                            buildSessionMetaSubtitle(latest, timestampLabel)
                        } else {
                            stringResource(R.string.last_session_subtitle_empty)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("last_session_subtitle")
                    )
                }
            }

            if (onOpenHistory != null) {
                val historyCd = stringResource(R.string.cd_last_session_open_history)
                TextButton(
                    onClick = onOpenHistory,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = historyCd }
                        .testTag("last_session_history_button")
                ) {
                    Text(
                        text = stringResource(R.string.last_session_view_history),
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        // Most Recent Speed Test Metrics Section (from Room speed_test_records)
        if (latest != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                SessionMetricTile(
                    icon = Icons.Rounded.ArrowDownward,
                    label = stringResource(R.string.last_session_metric_down),
                    value = SpeedMath.formatSpeedForUnit(latest.downloadMbps, speedUnit),
                    unit = unitStr,
                    accent = ElectricCyan,
                    tag = "last_session_download_metric",
                    modifier = Modifier.weight(1f)
                )
                SessionMetricTile(
                    icon = Icons.Rounded.ArrowUpward,
                    label = stringResource(R.string.last_session_metric_up),
                    value = SpeedMath.formatSpeedForUnit(latest.uploadMbps, speedUnit),
                    unit = unitStr,
                    accent = SignalEmerald,
                    tag = "last_session_upload_metric",
                    modifier = Modifier.weight(1f)
                )
                SessionMetricTile(
                    icon = Icons.Rounded.Speed,
                    label = stringResource(R.string.last_session_metric_ping),
                    value = String.format(Locale.US, "%.0f", latest.pingMs),
                    unit = "ms",
                    subNote = stringResource(R.string.last_session_jitter_fmt, latest.jitterMs),
                    accent = AmberPulse,
                    badge = latest.bufferbloatGrade,
                    tag = "last_session_ping_metric",
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceBase)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("last_session_empty_speed_state")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = SlateMuted,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.last_session_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
            }
        }

        HorizontalDivider(color = GraphiteBorder.copy(alpha = 0.7f))

        // Network Uptime Section (from Room network_health_logs)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("last_session_uptime_section")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NetworkCheck,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(R.string.last_session_uptime_title),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = SlateMuted
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                        modifier = Modifier.testTag("last_session_uptime_status")
                    )
                }
            }

            val pct = uptime.uptimePercent
            if (pct != null && uptime.totalChecksCount > 0) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f%%", pct),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = uptimePercentColor(pct),
                            modifier = Modifier.testTag("last_session_uptime_percent")
                        )
                        Text(
                            text = stringResource(
                                R.string.last_session_uptime_checks_fmt,
                                uptime.onlineChecksCount,
                                uptime.totalChecksCount
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted,
                            modifier = Modifier
                                .padding(bottom = 3.dp)
                                .testTag("last_session_uptime_checks")
                        )
                    }

                    if (uptime.continuousUptimeMillis > 0L) {
                        val streakFormatted = LastSessionSummaryCalculator.formatDurationCompact(
                            uptime.continuousUptimeMillis
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(CardSubtle)
                                .border(1.dp, SignalEmerald.copy(alpha = 0.4f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("last_session_uptime_streak")
                        ) {
                            Text(
                                text = stringResource(R.string.last_session_uptime_streak_fmt, streakFormatted),
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalEmerald
                            )
                        }
                    }
                }

                UptimeSegmentedBar(
                    statuses = uptime.recentTimelineStatuses,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("last_session_uptime_empty_state")
                ) {
                    Text(
                        text = stringResource(R.string.last_session_uptime_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted,
                        modifier = Modifier.weight(1f)
                    )
                    if (onRunHealthCheck != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(
                            onClick = onRunHealthCheck,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("last_session_check_uptime_button")
                        ) {
                            Text(
                                text = stringResource(R.string.last_session_action_check_uptime),
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricCyan
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionMetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    unit: String,
    accent: Color,
    tag: String,
    subNote: String? = null,
    badge: BufferbloatGrade? = null,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceBase)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .testTag(tag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (badge != null) {
                Text(
                    text = badge.code,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = when (badge) {
                        BufferbloatGrade.A_PLUS, BufferbloatGrade.A -> SignalEmerald
                        BufferbloatGrade.B -> ElectricCyan
                        BufferbloatGrade.C -> AmberPulse
                        BufferbloatGrade.D, BufferbloatGrade.F -> SignalCoral
                    }
                )
            }
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = InkPrimary,
                maxLines = 1
            )
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                modifier = Modifier.padding(bottom = 1.dp)
            )
        }
        if (subNote != null) {
            Text(
                text = subNote,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun UptimeSegmentedBar(
    statuses: List<HealthStatus>,
    modifier: Modifier = Modifier
) {
    val barCd = stringResource(R.string.cd_last_session_uptime_bar)
    Canvas(
        modifier = modifier
            .semantics { contentDescription = barCd }
            .testTag("last_session_uptime_bar")
    ) {
        val count = statuses.size.coerceAtLeast(1)
        val gapPx = 3.dp.toPx()
        val totalGap = gapPx * (count - 1).coerceAtLeast(0)
        val segWidth = ((size.width - totalGap) / count).coerceAtLeast(2f)
        val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())

        statuses.forEachIndexed { index, status ->
            val left = index * (segWidth + gapPx)
            drawRoundRect(
                color = healthStatusColor(status),
                topLeft = Offset(left, 0f),
                size = Size(segWidth, size.height),
                cornerRadius = radius
            )
        }
    }
}

private fun buildSessionMetaSubtitle(record: SpeedTestRecord, timestampLabel: String): String {
    val transport = record.networkType
    val edge = record.edgeColo?.takeIf { it.isNotBlank() }
    return if (edge != null) {
        "$timestampLabel • $transport • $edge"
    } else {
        "$timestampLabel • $transport"
    }
}

private fun healthStatusColor(status: HealthStatus?): Color = when (status) {
    HealthStatus.HEALTHY -> SignalEmerald
    HealthStatus.DEGRADED, HealthStatus.METERED_FALLBACK -> AmberPulse
    HealthStatus.OFFLINE -> SignalCoral
    null -> SlateMuted
}

private fun uptimePercentColor(percent: Double): Color = when {
    percent >= 95.0 -> SignalEmerald
    percent >= 80.0 -> AmberPulse
    else -> SignalCoral
}
