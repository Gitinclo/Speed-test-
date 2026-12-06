package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.cloud.CloudSyncStatus
import com.example.domain.cloud.IndiaCloudCostEstimator
import com.example.domain.cloud.IndiaTaxProfile
import com.example.domain.cloud.RbiMandateBand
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
import com.example.ui.viewmodel.CloudSyncUiState
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Expandable telemetry panel surfacing PulseNet's Google Cloud India (asia-south1)
 * control-plane sync status, Cloudflare Edge zero-egress routing badge, per-device
 * quota meters, and interactive 3-profile India GST / RBI 2026 e-mandate readiness estimator.
 */
@Composable
fun CloudControlPlanePanel(
    state: CloudSyncUiState,
    onToggleCloudSync: (Boolean) -> Unit,
    onSaveControlPlaneUrl: (String) -> Unit,
    onSyncNow: () -> Unit,
    onVerifyEntitlement: () -> Unit,
    onSelectTaxProfile: (IndiaTaxProfile) -> Unit,
    onSetIntraStateGst: (Boolean) -> Unit,
    onSetEstimatedMonthlyGb: (Int) -> Unit,
    onSetPayloadEncryptionEnabled: (Boolean) -> Unit = {},
    onRotateDeviceKey: () -> Unit = {},
    initiallyExpanded: Boolean = true,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    var showRotateConfirmDialog by remember { mutableStateOf(false) }
    var urlDraft by remember(state.preferences.controlPlaneBaseUrl) {
        mutableStateOf(state.preferences.controlPlaneBaseUrl)
    }

    val statusColor = when (state.status) {
        CloudSyncStatus.SYNCED -> SignalEmerald
        CloudSyncStatus.SYNCING, CloudSyncStatus.READY -> ElectricCyan
        CloudSyncStatus.RATE_LIMITED -> AmberPulse
        CloudSyncStatus.ERROR -> SignalCoral
        CloudSyncStatus.LOCAL_ONLY -> SlateMuted
    }
    val statusIcon = when (state.status) {
        CloudSyncStatus.SYNCED -> Icons.Rounded.CloudDone
        CloudSyncStatus.LOCAL_ONLY -> Icons.Rounded.CloudOff
        else -> Icons.Rounded.CloudSync
    }
    val inrFormat = remember { NumberFormat.getIntegerInstance(Locale.forLanguageTag("en-IN")) }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, SignalEmerald.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("cloud_control_plane_panel")
    ) {
        // Header Row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { expanded = !expanded }
                .testTag("cloud_panel_toggle")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = stringResource(R.string.cloud_panel_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = stringResource(R.string.cloud_panel_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = state.status.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusColor.copy(alpha = 0.16f))
                        .border(1.dp, statusColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("cloud_status_badge")
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = SlateMuted
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Edge Routing & Region Strip
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBg)
                        .border(1.dp, SignalEmerald.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("cloud_edge_routing_strip")
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(SignalEmerald)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.cloud_edge_routing_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald
                        )
                        Text(
                            text = "Control Plane: ${state.preferences.lastServerRegion} • Key ID ${state.deviceKeyFingerprint.ifBlank { "provisioned" }}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Cloud Sync Toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = stringResource(R.string.cloud_toggle_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = stringResource(R.string.cloud_toggle_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    Switch(
                        checked = state.preferences.cloudSyncEnabled,
                        onCheckedChange = onToggleCloudSync,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CyanDeep,
                            checkedTrackColor = ElectricCyan,
                            uncheckedThumbColor = SlateMuted,
                            uncheckedTrackColor = CardSubtle
                        ),
                        modifier = Modifier.testTag("cloud_sync_enable_switch")
                    )
                }

                // HTTPS Control Plane URL Input + Action Buttons
                if (state.preferences.cloudSyncEnabled) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = urlDraft,
                            onValueChange = { urlDraft = it },
                            singleLine = true,
                            label = { Text(stringResource(R.string.cloud_url_label)) },
                            placeholder = { Text(stringResource(R.string.cloud_url_hint)) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ElectricCyan,
                                unfocusedBorderColor = GraphiteBorder,
                                focusedTextColor = InkPrimary,
                                unfocusedTextColor = InkPrimary,
                                focusedLabelColor = ElectricCyan,
                                unfocusedLabelColor = SlateMuted
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("cloud_control_plane_url_input")
                        )
                        Button(
                            onClick = { onSaveControlPlaneUrl(urlDraft) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCyan,
                                contentColor = CyanDeep
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("cloud_save_url_button")
                        ) {
                            Text(
                                text = stringResource(R.string.cloud_action_save_url),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onSyncNow,
                            enabled = !state.isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("cloud_sync_now_button")
                        ) {
                            if (state.isBusy) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = ElectricCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.cloud_action_sync_now),
                                    color = ElectricCyan,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onVerifyEntitlement,
                            enabled = !state.isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("cloud_verify_billing_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = SignalEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.cloud_action_verify_billing),
                                color = SignalEmerald,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                // Hardware Key Vault & AES-256-GCM Payload Encryption Section
                val vaultMeta = state.keyVaultMetadata
                val vaultBadgeColor = if (vaultMeta.protectionTier.isHardwareBacked) SignalEmerald else AmberPulse
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianBg)
                        .border(1.dp, vaultBadgeColor.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                        .testTag("cloud_key_vault_card")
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
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = vaultBadgeColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.cloud_vault_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = vaultBadgeColor
                            )
                        }
                        Text(
                            text = "${vaultMeta.protectionTier.label} • E${vaultMeta.keyEpoch}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = vaultBadgeColor,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(vaultBadgeColor.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .testTag("cloud_vault_tier_badge")
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = stringResource(R.string.cloud_payload_encrypt_label),
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkPrimary
                            )
                            Text(
                                text = stringResource(R.string.cloud_payload_encrypt_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                        Switch(
                            checked = state.preferences.payloadEncryptionEnabled,
                            onCheckedChange = onSetPayloadEncryptionEnabled,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = CyanDeep,
                                checkedTrackColor = SignalEmerald,
                                uncheckedThumbColor = SlateMuted,
                                uncheckedTrackColor = CardSubtle
                            ),
                            modifier = Modifier.testTag("cloud_payload_encryption_switch")
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Key ID: ${state.deviceKeyFingerprint.ifBlank { "pending" }}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = SlateMuted,
                            modifier = Modifier.testTag("cloud_vault_key_fingerprint")
                        )
                        OutlinedButton(
                            onClick = { showRotateConfirmDialog = true },
                            enabled = !state.isBusy,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("cloud_rotate_key_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.cloud_action_rotate_key),
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricCyan
                            )
                        }
                    }
                }

                // Inline Status / Error Feedback Banner
                if (!state.statusBanner.isNullOrBlank()) {
                    val bannerColor = if (state.isBannerError) SignalCoral else ElectricCyan
                    Text(
                        text = state.statusBanner,
                        style = MaterialTheme.typography.labelSmall,
                        color = bannerColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(bannerColor.copy(alpha = 0.12f))
                            .border(1.dp, bannerColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("cloud_status_banner")
                    )
                }

                // Dual Egress & Rate-Limit Quota Tiles
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val kbTransferred = state.preferences.totalControlPlaneBytes / 1024.0
                    val egressLabel = if (kbTransferred >= 1024.0) {
                        String.format(Locale.US, "%.2f MB / 200 GiB", kbTransferred / 1024.0)
                    } else {
                        String.format(Locale.US, "%.1f KB / 200 GiB", kbTransferred)
                    }
                    CloudQuotaMeterTile(
                        title = "GCP FREE EGRESS",
                        value = egressLabel,
                        fraction = state.preferences.controlPlaneEgressFractionOfFreeTier,
                        detail = "Synced: ${state.preferences.totalRecordsSynced} records",
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cloud_tile_egress_quota")
                    )

                    val callFraction = if (state.preferences.dailySyncCallsLimit > 0) {
                        (state.preferences.dailySyncCallsUsed.toFloat() / state.preferences.dailySyncCallsLimit.toFloat())
                            .coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val lastSyncLabel = if (state.preferences.lastSyncMillis > 0L) {
                        "Last: " + SimpleDateFormat("HH:mm", Locale.US)
                            .format(Date(state.preferences.lastSyncMillis))
                    } else {
                        state.preferences.lastVerificationSummary
                    }
                    CloudQuotaMeterTile(
                        title = "DAILY API QUOTA",
                        value = "${state.preferences.dailySyncCallsUsed} / ${state.preferences.dailySyncCallsLimit} calls",
                        fraction = callFraction,
                        detail = lastSyncLabel,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cloud_tile_daily_api_quota")
                    )
                }

                // India Cloud Billing & 3-Profile GST / RBI 2026 Readiness Estimator
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianBg)
                        .border(1.dp, GraphiteBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                        .testTag("cloud_india_gst_card")
                ) {
                    Text(
                        text = stringResource(R.string.cloud_india_gst_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = ElectricCyan
                    )

                    // 3 Tax Profile Chips (B2C Individual / B2B GST ITC / SEZ 0%)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        IndiaTaxProfile.entries.forEach { profile ->
                            val selected = state.preferences.selectedTaxProfile == profile
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectTaxProfile(profile) },
                                label = { Text(profile.shortLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                                    selectedLabelColor = ElectricCyan,
                                    containerColor = CardSubtle,
                                    labelColor = SlateMuted
                                ),
                                modifier = Modifier.testTag("india_tax_chip_${profile.name.lowercase()}")
                            )
                        }
                    }

                    Text(
                        text = state.preferences.selectedTaxProfile.complianceHeadline,
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )

                    if (state.preferences.selectedTaxProfile != IndiaTaxProfile.SEZ_ZERO_RATED) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (state.preferences.intraStateGst) {
                                    stringResource(R.string.cloud_intra_state_label)
                                } else {
                                    stringResource(R.string.cloud_inter_state_label)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = InkPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = state.preferences.intraStateGst,
                                onCheckedChange = onSetIntraStateGst,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = CyanDeep,
                                    checkedTrackColor = ElectricCyan,
                                    uncheckedThumbColor = SlateMuted,
                                    uncheckedTrackColor = CardSubtle
                                ),
                                modifier = Modifier.testTag("india_gst_intrastate_switch")
                            )
                        }
                    }

                    // Monthly Speed-Test Egress Volume Slider (shows Cloudflare Edge savings vs GCP Premium)
                    val sliderVal = state.preferences.estimatedMonthlySpeedTestGb.toFloat()
                    Text(
                        text = stringResource(
                            R.string.cloud_slider_egress_fmt,
                            state.preferences.estimatedMonthlySpeedTestGb
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = InkPrimary
                    )
                    Slider(
                        value = sliderVal,
                        onValueChange = { onSetEstimatedMonthlyGb((it / 50f).roundToInt() * 50) },
                        valueRange = 50f..5000f,
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan,
                            inactiveTrackColor = CardSubtle
                        ),
                        modifier = Modifier.testTag("cloud_egress_volume_slider")
                    )

                    // Cost & Tax Breakdown Readout
                    val est = state.costEstimate
                    val gstLine = when {
                        est.taxProfile == IndiaTaxProfile.SEZ_ZERO_RATED -> "GST: ₹0 (0% SEZ Zero-Rated)"
                        est.intraStateGst -> "GST (18%): ₹${inrFormat.format(est.cgstInr)} CGST + ₹${inrFormat.format(est.sgstInr)} SGST"
                        else -> "GST (18%): ₹${inrFormat.format(est.igstInr)} IGST"
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "GCP Invoice (INR)",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        Text(
                            text = "₹${inrFormat.format(est.totalInvoiceInr)} / mo",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                            color = InkPrimary,
                            modifier = Modifier.testTag("india_gst_invoice_total")
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = gstLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        Text(
                            text = if (est.taxProfile.itcRecoverable) {
                                "Net after ITC: ₹${inrFormat.format(est.effectiveNetCostInr)}"
                            } else {
                                "Effective: ₹${inrFormat.format(est.effectiveNetCostInr)}"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = SignalEmerald
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Cloudflare Edge Egress Saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        Text(
                            text = "₹${inrFormat.format(est.cloudflareEdgeSavingsInr)} / mo saved",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = ElectricCyan,
                            modifier = Modifier.testTag("cloud_edge_savings_value")
                        )
                    }

                    // RBI 2026 ₹15,000 E-Mandate Threshold Pill
                    val rbiColor = if (est.rbiMandateBand == RbiMandateBand.AUTO_PAY_ELIGIBLE) {
                        SignalEmerald
                    } else {
                        AmberPulse
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(rbiColor.copy(alpha = 0.12f))
                            .border(1.dp, rbiColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(8.dp)
                            .testTag("rbi_mandate_status_card")
                    ) {
                        Text(
                            text = "RBI 2026 E-Mandate: ${est.rbiMandateBand.badgeText}",
                            style = MaterialTheme.typography.labelSmall,
                            color = rbiColor
                        )
                        Text(
                            text = "${est.rbiMandateBand.guidance} (Ceiling: ₹${inrFormat.format(IndiaCloudCostEstimator.RBI_E_MANDATE_AFA_FREE_CEILING_INR)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
            }
        }
    }

    if (showRotateConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRotateConfirmDialog = false },
            containerColor = CardElevated,
            titleContentColor = InkPrimary,
            textContentColor = SlateMuted,
            title = { Text(stringResource(R.string.cloud_rotate_dialog_title)) },
            text = { Text(stringResource(R.string.cloud_rotate_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRotateConfirmDialog = false
                        onRotateDeviceKey()
                    },
                    modifier = Modifier.testTag("cloud_rotate_confirm_button")
                ) {
                    Text(stringResource(R.string.cloud_rotate_confirm), color = ElectricCyan)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRotateConfirmDialog = false },
                    modifier = Modifier.testTag("cloud_rotate_cancel_button")
                ) {
                    Text(stringResource(R.string.cloud_rotate_cancel), color = SlateMuted)
                }
            }
        )
    }
}

@Composable
private fun CloudQuotaMeterTile(
    title: String,
    value: String,
    fraction: Float,
    detail: String,
    modifier: Modifier = Modifier
) {
    val barColor = when {
        fraction >= 0.9f -> SignalCoral
        fraction >= 0.7f -> AmberPulse
        else -> SignalEmerald
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
            color = InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        LinearProgressIndicator(
            progress = { fraction },
            color = barColor,
            trackColor = CardSubtle,
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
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
