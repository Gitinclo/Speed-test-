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
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsEthernet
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
    val label = if (speedUnit == SpeedUnit.MBPS) {
        stringResource(R.string.unit_mbps)
    } else {
        stringResource(R.string.unit_mb_per_sec)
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

    val vpnSuffix = if (networkEnv.isVpn) " • ${stringResource(R.string.network_vpn_suffix)}" else ""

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
                        text = "$transportTitle$vpnSuffix",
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
    val speedUnitStr = if (unit == SpeedUnit.MBPS) {
        stringResource(R.string.unit_mbps)
    } else {
        stringResource(R.string.unit_mb_per_sec)
    }
    val dash = stringResource(R.string.placeholder_dash)

    val pingText = pingMs?.let { String.format(Locale.US, "%.1f", it) } ?: dash
    val jitterSub = jitterMs?.let {
        stringResource(R.string.label_jitter_fmt, String.format(Locale.US, "%.1f", it))
    } ?: stringResource(R.string.unit_ms)

    val downText = downloadMbps?.let {
        String.format(Locale.US, "%.1f", SpeedMath.convertMbpsForUnit(it, unit))
    } ?: dash

    val upText = uploadMbps?.let {
        String.format(Locale.US, "%.1f", SpeedMath.convertMbpsForUnit(it, unit))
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
