package com.example.ui.components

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.math.SpeedMath
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.EdgeMetadata
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.domain.model.SpeedUnit
import com.example.ui.theme.AmberDeep
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.CoralDeep
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import java.util.Locale

@Composable
fun UnitTogglePill(
    speedUnit: SpeedUnit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = when (speedUnit) {
        SpeedUnit.MBPS -> stringResource(R.string.unit_mbps)
        SpeedUnit.MB_PER_SEC -> stringResource(R.string.unit_mb_per_sec)
        SpeedUnit.GBPS -> stringResource(R.string.unit_gbps)
    }
    val cd = stringResource(R.string.cd_toggle_speed_unit)
    Surface(
        shape = RoundedCornerShape(50),
        color = CardElevated,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50))
            .border(1.dp, GraphiteBorder, RoundedCornerShape(50))
            .clickable(onClick = onToggle)
            .testTag("unit_toggle_pill")
            .semantics { contentDescription = cd }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(ElectricCyan)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = InkPrimary
            )
        }
    }
}

/**
 * Compact 5-stage test lifecycle indicator: Edge -> Ping -> Download -> Upload -> Summary.
 * [currentStep]: -1 = Idle/Error, 0 = Resolving Edge, 1 = Ping, 2 = Download, 3 = Upload, 4 = Completed.
 */
@Composable
fun TestLifecycleBar(
    currentStep: Int,
    modifier: Modifier = Modifier
) {
    val steps = listOf(
        stringResource(R.string.lifecycle_edge),
        stringResource(R.string.lifecycle_ping),
        stringResource(R.string.lifecycle_download),
        stringResource(R.string.lifecycle_upload),
        stringResource(R.string.lifecycle_summary)
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("test_lifecycle_bar")
    ) {
        steps.forEachIndexed { index, label ->
            val isCompleted = currentStep > index || (currentStep == 4 && index == 4)
            val isActive = currentStep == index && currentStep != 4
            val accentColor = when {
                isCompleted -> SignalEmerald
                isActive && index == 3 -> SignalEmerald
                isActive -> ElectricCyan
                else -> SlateMuted
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            when {
                                isCompleted -> SignalEmerald
                                isActive -> accentColor
                                else -> GraphiteBorder
                            }
                        )
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = SignalEmerald,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive || isCompleted) accentColor else SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun NetworkContextCard(
    networkEnv: NetworkEnvironment,
    edgeMetadata: EdgeMetadata,
    serverHost: String,
    onRequestWifiName: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (icon, transportTitle, statusColor) = when (networkEnv.transport) {
        NetworkTransport.WIFI -> Triple(
            Icons.Rounded.Wifi,
            networkEnv.wifiSsid ?: stringResource(R.string.network_wifi),
            SignalEmerald
        )
        NetworkTransport.CELLULAR -> Triple(
            Icons.Rounded.SignalCellularAlt,
            stringResource(R.string.network_cellular),
            AmberPulse
        )
        NetworkTransport.ETHERNET -> Triple(
            Icons.Rounded.SettingsEthernet,
            stringResource(R.string.network_ethernet),
            SignalEmerald
        )
        NetworkTransport.OFFLINE -> Triple(
            Icons.Rounded.WifiOff,
            stringResource(R.string.network_offline),
            SignalCoral
        )
        NetworkTransport.UNKNOWN -> Triple(
            Icons.Rounded.Public,
            stringResource(R.string.network_unknown),
            ElectricCyan
        )
    }

    val radioSummary = buildList {
        networkEnv.wifiRssiDbm?.let { add("$it dBm") }
        networkEnv.wifiFrequencyMhz?.let { freq ->
            add(if (freq >= 5925) "6 GHz" else if (freq >= 4900) "5 GHz" else "2.4 GHz")
        }
        networkEnv.wifiLinkSpeedMbps?.let { add("$it Mbps PHY") }
    }.joinToString(" • ")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("network_context_card")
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
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(statusColor.copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = transportTitle,
                        tint = statusColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = transportTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(edgeMetadata.ispName)
                            edgeMetadata.formattedEdge?.let { append(" • $it") }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (networkEnv.isVpn) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CardSubtle)
                            .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("vpn_active_badge")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = stringResource(R.string.badge_vpn_active),
                            tint = ElectricCyan,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.badge_vpn_active),
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                }
                if (networkEnv.isMetered && networkEnv.isConnected) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(AmberDeep)
                            .border(1.dp, AmberPulse.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.network_metered_tag),
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberPulse
                        )
                    }
                }
            }
        }

        if (radioSummary.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = radioSummary,
                style = MaterialTheme.typography.labelSmall,
                color = SignalEmerald,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("wifi_signal_metrics")
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "${stringResource(R.string.label_server_prefix)}: $serverHost",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (networkEnv.transport == NetworkTransport.WIFI &&
                !networkEnv.hasLocationPermission &&
                networkEnv.wifiSsid == null
            ) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = CardSubtle,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, ElectricCyan.copy(alpha = 0.4f), RoundedCornerShape(50))
                        .clickable(onClick = onRequestWifiName)
                        .testTag("reveal_wifi_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WifiFind,
                            contentDescription = stringResource(R.string.action_reveal_wifi),
                            tint = ElectricCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_reveal_wifi),
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MetricTriadRow(
    pingMs: Double?,
    jitterMs: Double?,
    downloadMbps: Double?,
    uploadMbps: Double?,
    unit: SpeedUnit,
    activePhase: Int, // 0=none, 1=ping, 2=down, 3=up
    modifier: Modifier = Modifier
) {
    val speedUnitStr = when (unit) {
        SpeedUnit.MBPS -> stringResource(R.string.unit_mbps)
        SpeedUnit.MB_PER_SEC -> stringResource(R.string.unit_mb_per_sec)
        SpeedUnit.GBPS -> stringResource(R.string.unit_gbps)
    }
    val dash = stringResource(R.string.placeholder_dash)

    val pingText = pingMs?.let { String.format(Locale.US, "%.1f", it) } ?: dash
    val jitterSub = jitterMs?.let {
        stringResource(R.string.label_jitter_fmt, String.format(Locale.US, "%.1f", it))
    } ?: stringResource(R.string.unit_ms)

    val downText = downloadMbps?.let {
        SpeedMath.formatSpeedForUnit(it, unit)
    } ?: dash

    val upText = uploadMbps?.let {
        SpeedMath.formatSpeedForUnit(it, unit)
    } ?: dash

    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        TelemetryStatCard(
            title = stringResource(R.string.metric_ping),
            value = pingText,
            subtitle = jitterSub,
            icon = Icons.Rounded.Speed,
            accent = ElectricCyan,
            highlighted = activePhase == 1,
            modifier = Modifier.weight(1f).testTag("metric_card_ping")
        )
        TelemetryStatCard(
            title = stringResource(R.string.metric_download),
            value = downText,
            subtitle = speedUnitStr,
            icon = Icons.Rounded.ArrowDownward,
            accent = ElectricCyan,
            highlighted = activePhase == 2,
            modifier = Modifier.weight(1f).testTag("metric_card_download")
        )
        TelemetryStatCard(
            title = stringResource(R.string.metric_upload),
            value = upText,
            subtitle = speedUnitStr,
            icon = Icons.Rounded.ArrowUpward,
            accent = SignalEmerald,
            highlighted = activePhase == 3,
            modifier = Modifier.weight(1f).testTag("metric_card_upload")
        )
    }
}

/**
 * Displays Idle vs. Loaded Download & Upload Latency ("Bufferbloat") with Waveform-calibrated
 * Grade (A+ through F) and real-time impact insights for gaming & video calls.
 */
@Composable
fun BufferbloatCard(
    idlePingMs: Double?,
    loadedDownloadPingMs: Double?,
    loadedUploadPingMs: Double?,
    grade: BufferbloatGrade?,
    isMeasuringLoaded: Boolean,
    modifier: Modifier = Modifier
) {
    val dash = stringResource(R.string.placeholder_dash)
    val gradeColor = when (grade) {
        BufferbloatGrade.A_PLUS, BufferbloatGrade.A -> SignalEmerald
        BufferbloatGrade.B -> ElectricCyan
        BufferbloatGrade.C -> AmberPulse
        BufferbloatGrade.D, BufferbloatGrade.F -> SignalCoral
        null -> SlateMuted
    }

    val deltaMs = if (idlePingMs != null) {
        SpeedMath.computeBufferbloatDeltaMs(idlePingMs, loadedDownloadPingMs, loadedUploadPingMs)
    } else {
        null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardElevated)
            .border(
                width = 1.dp,
                color = if (grade != null) gradeColor.copy(alpha = 0.45f) else GraphiteBorder,
                shape = RoundedCornerShape(16.dp)
            )
            .padding(14.dp)
            .testTag("bufferbloat_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.NetworkPing,
                    contentDescription = null,
                    tint = if (grade != null) gradeColor else ElectricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.bufferbloat_title),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }

            if (grade != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(gradeColor.copy(alpha = 0.16f))
                        .border(1.dp, gradeColor.copy(alpha = 0.65f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                        .testTag("bufferbloat_grade_badge")
                ) {
                    Text(
                        text = "Grade ${grade.code} • ${grade.title}",
                        style = MaterialTheme.typography.labelSmall,
                        color = gradeColor
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            LatencyPill(
                label = stringResource(R.string.bufferbloat_idle_label),
                value = idlePingMs?.let { String.format(Locale.US, "%.0f ms", it) } ?: dash,
                accent = InkPrimary,
                modifier = Modifier.weight(1f)
            )
            LatencyPill(
                label = stringResource(R.string.bufferbloat_down_label),
                value = loadedDownloadPingMs?.let { String.format(Locale.US, "%.0f ms", it) } ?: dash,
                accent = ElectricCyan,
                modifier = Modifier.weight(1f)
            )
            LatencyPill(
                label = stringResource(R.string.bufferbloat_up_label),
                value = loadedUploadPingMs?.let { String.format(Locale.US, "%.0f ms", it) } ?: dash,
                accent = SignalEmerald,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        val footnote = when {
            grade != null && deltaMs != null ->
                String.format(Locale.US, "+%.0f ms peak bloat • %s", deltaMs, grade.impactNote)
            isMeasuringLoaded -> stringResource(R.string.bufferbloat_live_hint)
            else -> stringResource(R.string.bufferbloat_idle_hint)
        }
        Text(
            text = footnote,
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )
    }
}

@Composable
private fun LatencyPill(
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
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = accent,
            maxLines = 1
        )
    }
}

@Composable
private fun TelemetryStatCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    highlighted: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(CardElevated)
            .border(
                width = if (highlighted) 1.5.dp else 1.dp,
                color = if (highlighted) accent.copy(alpha = 0.75f) else GraphiteBorder,
                shape = RoundedCornerShape(16.dp)
            )
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.displaySmall,
            color = InkPrimary,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1
        )
    }
}

@Composable
fun NetworkSwitchAlertCard(
    title: String,
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CoralDeep)
            .border(1.dp, SignalCoral.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("network_alert_card")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = title,
                tint = SignalCoral,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onRetry,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = InkPrimary),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("retry_network_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.action_retry_network))
        }
    }
}
