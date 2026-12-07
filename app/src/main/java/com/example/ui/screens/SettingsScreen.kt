package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.domain.math.SpeedMath
import com.example.domain.model.BackendMode
import com.example.domain.model.HardwareTuningProfile
import com.example.domain.model.HttpProtocolPreference
import com.example.domain.model.NetworkHealthLog
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.domain.model.UserSettings
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.EndpointValidationResult
import androidx.compose.material3.LinearProgressIndicator
import com.example.domain.cloud.IndiaTaxProfile
import com.example.domain.subscription.BillingAuditRecord
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.GuardrailHealthSnapshot
import com.example.domain.subscription.ProFeature
import com.example.ui.components.AppInfoAndLegalCard
import com.example.ui.components.CloudControlPlanePanel
import com.example.ui.components.GuardrailStatusPanel
import com.example.ui.components.PrivacyAndDataSafetyControls
import com.example.ui.components.QuickSettingsDialog
import com.example.ui.components.SettingsProStatusCard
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
import com.example.ui.viewmodel.DataDeletionRequest
import com.example.ui.viewmodel.DataDeletionUiState
import com.example.ui.viewmodel.IntegrationsUiState
import com.example.ui.viewmodel.VerificationBannerState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: UserSettings,
    verificationState: VerificationBannerState,
    latestHealthLog: NetworkHealthLog? = null,
    entitlement: EntitlementState = EntitlementState(),
    guardrailHealth: GuardrailHealthSnapshot = GuardrailHealthSnapshot(),
    auditLedger: List<BillingAuditRecord> = emptyList(),
    cloudSyncState: CloudSyncUiState = CloudSyncUiState(),
    onToggleCloudSync: (Boolean) -> Unit = {},
    onSaveControlPlaneUrl: (String) -> Unit = {},
    onCloudSyncNow: () -> Unit = {},
    onCloudVerifyEntitlement: () -> Unit = {},
    onSelectIndiaTaxProfile: (IndiaTaxProfile) -> Unit = {},
    onSetIntraStateGst: (Boolean) -> Unit = {},
    onSetEstimatedMonthlyGb: (Int) -> Unit = {},
    onSetPayloadEncryptionEnabled: (Boolean) -> Unit = {},
    onRotateDeviceKey: () -> Unit = {},
    onRunSweeperNow: () -> Unit = {},
    onTestStaleEvent: () -> Unit = {},
    onTestDuplicateReplay: () -> Unit = {},
    onOpenPaywall: () -> Unit = {},
    integrationsState: IntegrationsUiState = IntegrationsUiState(),
    onOpenIntegrations: () -> Unit = {},
    onSetBackendMode: (BackendMode) -> Unit,
    onSetCustomUrl: (String) -> Unit,
    onVerifyCustomServer: (String) -> Unit,
    onSetParallelStreams: (Int) -> Unit,
    onSetTestDuration: (Int) -> Unit,
    onSetSpeedUnit: (SpeedUnit) -> Unit,
    onSetMonitorIntervalHours: (Int) -> Unit,
    onSetMonitorIntervalMinutes: (Int) -> Unit = { mins -> onSetMonitorIntervalHours(mins / 60) },
    onSetWifiOnlyBackground: (Boolean) -> Unit,
    onSetRequireBatteryNotLow: (Boolean) -> Unit = {},
    onSetRequireChargingForBackground: (Boolean) -> Unit = {},
    onSetMonthlyBackgroundDataCapMb: (Int) -> Unit = {},
    onSetIspPromisedDownloadMbps: (Double) -> Unit = {},
    onSetSlaAlertThresholdPercent: (Int) -> Unit = {},
    onSetNotifyOnSlowSpeed: (Boolean) -> Unit,
    onRunHealthCheckNow: () -> Unit = {},
    onUpdateTestProfile: (ServerRegion, TestMode) -> Unit = { _, _ -> },
    onSetDataCapMb: (Int) -> Unit = {},
    onSetSaveHistoryEnabled: (Boolean) -> Unit = {},
    onSetRedactSensitiveExports: (Boolean) -> Unit = {},
    onSetHardwareTuningProfile: (HardwareTuningProfile) -> Unit = {},
    onSetHttpProtocolPreference: (HttpProtocolPreference) -> Unit = {},
    onSetSingleStreamComparisonEnabled: (Boolean) -> Unit = {},
    onUpdateExtendedProfile: ((ServerRegion, TestMode, Int, Boolean) -> Unit)? = null,
    onUpdateProProfile: ((ServerRegion, TestMode, Int, Boolean, HttpProtocolPreference, Boolean) -> Unit)? = null,
    signedInEmail: String? = null,
    dataDeletionState: DataDeletionUiState = DataDeletionUiState.Idle,
    onExecuteDataDeletion: (DataDeletionRequest) -> Unit = {},
    onClearDataDeletionState: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var urlDraft by remember(settings.customBaseUrl) { mutableStateOf(settings.customBaseUrl) }
    var showProfileDialog by remember { mutableStateOf(false) }
    val hasSchedulePro = entitlement.canUse(ProFeature.SCHEDULED_MONITORING)

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onSetNotifyOnSlowSpeed(granted)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineMedium,
                color = InkPrimary
            )

            // PulseNet Pro Subscription Status Card
            SettingsProStatusCard(
                entitlement = entitlement,
                onOpenPaywall = onOpenPaywall
            )

            // High-Security Integrations & Monetization Hub Entry Card
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardElevated)
                    .border(1.dp, ElectricCyan.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                    .padding(16.dp)
                    .testTag("settings_integrations_hub_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Integrations & API Hub",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = integrationsState.planTier.badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                }
                Text(
                    text = "Signed HTTPS webhooks, short-lived scoped API keys, encrypted secret vault, monthly metered quotas, and hash-chained compliance audit logs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Meter: ${integrationsState.monthlyUsage.totalMeteredEvents}/${integrationsState.monthlyUsage.allowance} events",
                        style = MaterialTheme.typography.labelMedium,
                        color = SignalEmerald
                    )
                    Text(
                        text = "${integrationsState.activeWebhookCount} webhooks • ${integrationsState.activeApiKeyCount} keys",
                        style = MaterialTheme.typography.labelMedium,
                        color = SlateMuted
                    )
                }
                Button(
                    onClick = onOpenIntegrations,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = CyanDeep
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("settings_open_integrations_button")
                ) {
                    Text("Open Integrations Console")
                }
            }

            // Guardrail Status & Immutable Audit Log Panel
            GuardrailStatusPanel(
                entitlement = entitlement,
                health = guardrailHealth,
                auditLedger = auditLedger,
                onRunSweeperNow = onRunSweeperNow,
                onTestStaleEvent = onTestStaleEvent,
                onTestDuplicateReplay = onTestDuplicateReplay,
                initiallyExpanded = true
            )

            // Cloud Control Plane, Egress Quotas & India GST Readiness Panel
            CloudControlPlanePanel(
                state = cloudSyncState,
                onToggleCloudSync = onToggleCloudSync,
                onSaveControlPlaneUrl = onSaveControlPlaneUrl,
                onSyncNow = onCloudSyncNow,
                onVerifyEntitlement = onCloudVerifyEntitlement,
                onSelectTaxProfile = onSelectIndiaTaxProfile,
                onSetIntraStateGst = onSetIntraStateGst,
                onSetEstimatedMonthlyGb = onSetEstimatedMonthlyGb,
                onSetPayloadEncryptionEnabled = onSetPayloadEncryptionEnabled,
                onRotateDeviceKey = onRotateDeviceKey,
                initiallyExpanded = true
            )

            // Test Mode & Server Region Card
            SettingsSectionCard(title = stringResource(R.string.settings_section_profile)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.dialog_section_test_mode),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                    Text(
                        text = "${settings.testMode.displayName} (${settings.parallelStreams}x • ${settings.testDurationSeconds}s)",
                        style = MaterialTheme.typography.labelLarge,
                        color = ElectricCyan
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.dialog_section_server_region),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                    Text(
                        text = settings.serverRegion.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = SignalEmerald
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { showProfileDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("settings_open_profile_dialog_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_configure_profile),
                        color = ElectricCyan
                    )
                }
            }

            // Backend Card
            SettingsSectionCard(title = stringResource(R.string.settings_section_backend)) {
                BackendOptionRow(
                    title = stringResource(R.string.backend_cloudflare),
                    description = stringResource(R.string.backend_cloudflare_desc),
                    selected = settings.backendMode == BackendMode.CLOUDFLARE,
                    onClick = { onSetBackendMode(BackendMode.CLOUDFLARE) },
                    modifier = Modifier.testTag("backend_cloudflare_option")
                )
                Spacer(modifier = Modifier.height(8.dp))
                BackendOptionRow(
                    title = stringResource(R.string.backend_custom),
                    description = stringResource(R.string.backend_custom_desc),
                    selected = settings.backendMode == BackendMode.CUSTOM,
                    onClick = { onSetBackendMode(BackendMode.CUSTOM) },
                    modifier = Modifier.testTag("backend_custom_option")
                )

                if (settings.backendMode == BackendMode.CUSTOM) {
                    Spacer(modifier = Modifier.height(12.dp))
                    val urlValidation = if (urlDraft.isBlank()) null else CustomEndpointValidator.validateUrl(urlDraft)
                    val rejectedReason = (urlValidation as? EndpointValidationResult.Rejected)?.reason
                    val isUrlValid = urlValidation == null || urlValidation is EndpointValidationResult.Allowed
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = {
                            urlDraft = it
                            onSetCustomUrl(it)
                        },
                        label = { Text(stringResource(R.string.label_custom_url)) },
                        placeholder = { Text(stringResource(R.string.hint_custom_url)) },
                        singleLine = true,
                        isError = !isUrlValid,
                        supportingText = if (rejectedReason != null) {
                            { Text(rejectedReason, color = SignalCoral) }
                        } else null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = GraphiteBorder,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_url_input")
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianBg)
                            .border(1.dp, AmberPulse.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("custom_server_privacy_warning")
                    ) {
                        Text(
                            text = stringResource(R.string.warning_custom_server_privacy),
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onVerifyCustomServer(urlDraft) },
                            enabled = urlValidation is EndpointValidationResult.Allowed &&
                                verificationState !is VerificationBannerState.Checking,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("verify_server_button")
                        ) {
                            if (verificationState is VerificationBannerState.Checking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = ElectricCyan
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.action_verifying))
                            } else {
                                Text(stringResource(R.string.action_verify_endpoints))
                            }
                        }

                        when (verificationState) {
                            is VerificationBannerState.Success -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = SignalEmerald,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "Reachable (%.1f ms)",
                                            verificationState.latencyMs
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = SignalEmerald
                                    )
                                }
                            }
                            is VerificationBannerState.Failure -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = SignalCoral,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = verificationState.reason,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SignalCoral
                                    )
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }

            // Engine Tuning Card
            SettingsSectionCard(title = stringResource(R.string.settings_section_engine)) {
                Text(
                    text = stringResource(R.string.label_parallel_streams, settings.parallelStreams),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Text(
                    text = stringResource(R.string.desc_parallel_streams),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
                Slider(
                    value = settings.parallelStreams.toFloat(),
                    onValueChange = { onSetParallelStreams(it.roundToInt()) },
                    valueRange = 4f..8f,
                    steps = 3,
                    colors = SliderDefaults.colors(
                        thumbColor = ElectricCyan,
                        activeTrackColor = ElectricCyan,
                        inactiveTrackColor = GraphiteBorder
                    ),
                    modifier = Modifier.testTag("parallel_streams_slider")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.label_test_duration, settings.testDurationSeconds),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Text(
                    text = stringResource(R.string.desc_test_duration),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
                Slider(
                    value = settings.testDurationSeconds.toFloat(),
                    onValueChange = { onSetTestDuration(it.roundToInt()) },
                    valueRange = 10f..15f,
                    steps = 4,
                    colors = SliderDefaults.colors(
                        thumbColor = ElectricCyan,
                        activeTrackColor = ElectricCyan,
                        inactiveTrackColor = GraphiteBorder
                    ),
                    modifier = Modifier.testTag("test_duration_slider")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.label_default_unit),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnitChoiceChip(
                        label = stringResource(R.string.unit_mbps),
                        selected = settings.speedUnit == SpeedUnit.MBPS,
                        onClick = { onSetSpeedUnit(SpeedUnit.MBPS) },
                        modifier = Modifier.weight(1f).testTag("unit_choice_mbps")
                    )
                    UnitChoiceChip(
                        label = stringResource(R.string.unit_mb_per_sec),
                        selected = settings.speedUnit == SpeedUnit.MB_PER_SEC,
                        onClick = { onSetSpeedUnit(SpeedUnit.MB_PER_SEC) },
                        modifier = Modifier.weight(1f).testTag("unit_choice_mbps_sec")
                    )
                    UnitChoiceChip(
                        label = stringResource(R.string.unit_gbps),
                        selected = settings.speedUnit == SpeedUnit.GBPS,
                        onClick = { onSetSpeedUnit(SpeedUnit.GBPS) },
                        modifier = Modifier.weight(1f).testTag("unit_choice_gbps")
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.label_http_protocol),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Text(
                    text = stringResource(R.string.desc_http_protocol),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HttpProtocolPreference.entries.forEach { pref ->
                        UnitChoiceChip(
                            label = pref.shortLabel,
                            selected = settings.httpProtocolPreference == pref,
                            onClick = { onSetHttpProtocolPreference(pref) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_protocol_${pref.name.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                SwitchSettingRow(
                    title = stringResource(R.string.label_single_stream_check),
                    description = stringResource(R.string.desc_single_stream_check),
                    checked = settings.singleStreamComparisonEnabled,
                    onCheckedChange = onSetSingleStreamComparisonEnabled,
                    switchTag = "single_stream_switch"
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.label_hardware_profile),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Text(
                    text = stringResource(R.string.desc_hardware_profile),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    HardwareTuningProfile.entries.forEach { profile ->
                        val selected = settings.hardwareTuningProfile == profile
                        FilterChip(
                            selected = selected,
                            onClick = { onSetHardwareTuningProfile(profile) },
                            label = { Text(profile.shortLabel) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ObsidianBg,
                                labelColor = SlateMuted,
                                selectedContainerColor = CardSubtle,
                                selectedLabelColor = ElectricCyan
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = GraphiteBorder,
                                selectedBorderColor = ElectricCyan.copy(alpha = 0.7f)
                            ),
                            modifier = Modifier.testTag("hardware_profile_${profile.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = settings.hardwareTuningProfile.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricCyan
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.label_data_cap),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Text(
                    text = stringResource(R.string.desc_data_cap),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
                Spacer(modifier = Modifier.height(6.dp))
                val capOptions = listOf(0, 50, 150, 300, 500)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    capOptions.forEach { capMb ->
                        val selected = settings.dataCapMb == capMb
                        val label = if (capMb == 0) {
                            stringResource(R.string.cap_unlimited)
                        } else {
                            "$capMb MB"
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { onSetDataCapMb(capMb) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ObsidianBg,
                                labelColor = SlateMuted,
                                selectedContainerColor = CardSubtle,
                                selectedLabelColor = ElectricCyan
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = GraphiteBorder,
                                selectedBorderColor = ElectricCyan.copy(alpha = 0.7f)
                            ),
                            modifier = Modifier.testTag("settings_data_cap_$capMb")
                        )
                    }
                }
            }

            // Privacy & Logging Transparency Card
            SettingsSectionCard(title = stringResource(R.string.settings_section_privacy)) {
                SwitchSettingRow(
                    title = stringResource(R.string.label_save_history),
                    description = stringResource(R.string.desc_save_history),
                    checked = settings.saveHistoryEnabled,
                    onCheckedChange = onSetSaveHistoryEnabled,
                    switchTag = "save_history_switch"
                )
                Spacer(modifier = Modifier.height(10.dp))
                SwitchSettingRow(
                    title = stringResource(R.string.label_redact_exports),
                    description = stringResource(R.string.desc_redact_exports),
                    checked = settings.redactSensitiveExports,
                    onCheckedChange = onSetRedactSensitiveExports,
                    switchTag = "redact_exports_switch"
                )
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBg)
                        .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("privacy_disclosure_box")
                ) {
                    Text(
                        text = stringResource(R.string.privacy_disclosure_local),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                    Text(
                        text = stringResource(R.string.privacy_disclosure_network),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                PrivacyAndDataSafetyControls(
                    signedInEmail = signedInEmail,
                    hasControlPlaneUrl = cloudSyncState.preferences.controlPlaneBaseUrl.isNotBlank(),
                    deletionState = dataDeletionState,
                    onExecuteDataDeletion = onExecuteDataDeletion,
                    onClearDeletionState = onClearDataDeletionState
                )
            }

            // 24/7 Background Monitor Card
            SettingsSectionCard(title = stringResource(R.string.settings_section_monitor)) {
                Text(
                    text = stringResource(R.string.desc_background_monitor),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.label_schedule_interval),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))

                val intervals = listOf(
                    0 to stringResource(R.string.interval_off),
                    15 to stringResource(R.string.interval_15m),
                    60 to stringResource(R.string.interval_1h),
                    360 to stringResource(R.string.interval_6h),
                    1440 to stringResource(R.string.interval_24h)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    intervals.forEach { (minutes, label) ->
                        val selected = settings.effectiveMonitorMinutes == minutes
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (minutes > 0 && !hasSchedulePro) {
                                    onOpenPaywall()
                                } else {
                                    onSetMonitorIntervalMinutes(minutes)
                                }
                            },
                            label = {
                                val displayLabel = if (minutes > 0 && !hasSchedulePro) "$label • PRO" else label
                                Text(displayLabel)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ObsidianBg,
                                labelColor = SlateMuted,
                                selectedContainerColor = CardSubtle,
                                selectedLabelColor = SignalEmerald
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = GraphiteBorder,
                                selectedBorderColor = SignalEmerald.copy(alpha = 0.7f)
                            ),
                            modifier = Modifier.testTag("monitor_interval_${minutes}m")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                SwitchSettingRow(
                    title = stringResource(R.string.label_wifi_safeguard),
                    description = stringResource(R.string.desc_wifi_safeguard),
                    checked = settings.wifiOnlyBackground,
                    onCheckedChange = onSetWifiOnlyBackground,
                    switchTag = "wifi_safeguard_switch"
                )

                Spacer(modifier = Modifier.height(10.dp))

                SwitchSettingRow(
                    title = stringResource(R.string.label_battery_guard),
                    description = stringResource(R.string.desc_battery_guard),
                    checked = settings.requireBatteryNotLow,
                    onCheckedChange = onSetRequireBatteryNotLow,
                    switchTag = "battery_guard_switch"
                )

                Spacer(modifier = Modifier.height(10.dp))

                SwitchSettingRow(
                    title = stringResource(R.string.label_charging_guard),
                    description = stringResource(R.string.desc_charging_guard),
                    checked = settings.requireChargingForBackground,
                    onCheckedChange = onSetRequireChargingForBackground,
                    switchTag = "charging_guard_switch"
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Monthly Background Data-Cap Guardrail
                val monthlyCap = settings.monthlyBackgroundDataCapMb
                val capLabel = if (monthlyCap == 0) stringResource(R.string.cap_unlimited) else "$monthlyCap MB / mo"
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.label_monthly_bg_cap),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = capLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = ElectricCyan
                    )
                }
                val usedFraction = if (monthlyCap > 0) {
                    (settings.monthlyBackgroundUsedMb / monthlyCap.toDouble()).toFloat().coerceIn(0f, 1f)
                } else 0f
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { usedFraction },
                    color = if (usedFraction > 0.85f) SignalCoral else ElectricCyan,
                    trackColor = ObsidianBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = String.format(Locale.US, "Used this month: %.1f MB", settings.monthlyBackgroundUsedMb),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                val monthlyCapChoices = listOf(250, 500, 1000, 2000, 0)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    monthlyCapChoices.forEach { capMb ->
                        val selected = settings.monthlyBackgroundDataCapMb == capMb
                        FilterChip(
                            selected = selected,
                            onClick = { onSetMonthlyBackgroundDataCapMb(capMb) },
                            label = { Text(if (capMb == 0) "No Cap" else "${capMb}MB") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ObsidianBg,
                                labelColor = SlateMuted,
                                selectedContainerColor = CardSubtle,
                                selectedLabelColor = ElectricCyan
                            ),
                            modifier = Modifier.testTag("monthly_bg_cap_$capMb")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // ISP Promised Plan Speed & SLA Alert Threshold
                Text(
                    text = stringResource(R.string.label_isp_promised_speed),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Plan: %.0f Mbps • Alert if below %d%% (%.0f Mbps)",
                        settings.ispPromisedDownloadMbps,
                        settings.slaAlertThresholdPercent,
                        settings.effectiveSlaThresholdMbps
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberPulse
                )
                val planSpeeds = listOf(50.0, 100.0, 300.0, 500.0, 1000.0)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    planSpeeds.forEach { planMbps ->
                        val selected = settings.ispPromisedDownloadMbps.roundToInt() == planMbps.roundToInt()
                        FilterChip(
                            selected = selected,
                            onClick = { onSetIspPromisedDownloadMbps(planMbps) },
                            label = { Text("${planMbps.toInt()} Mbps") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ObsidianBg,
                                labelColor = SlateMuted,
                                selectedContainerColor = CardSubtle,
                                selectedLabelColor = AmberPulse
                            ),
                            modifier = Modifier.testTag("isp_plan_${planMbps.toInt()}")
                        )
                    }
                }
                Slider(
                    value = settings.slaAlertThresholdPercent.toFloat(),
                    onValueChange = { onSetSlaAlertThresholdPercent(it.roundToInt()) },
                    valueRange = 50f..95f,
                    steps = 8,
                    colors = SliderDefaults.colors(
                        thumbColor = AmberPulse,
                        activeTrackColor = AmberPulse
                    ),
                    modifier = Modifier.testTag("sla_threshold_slider")
                )

                Spacer(modifier = Modifier.height(10.dp))

                SwitchSettingRow(
                    title = stringResource(R.string.label_slow_alerts),
                    description = stringResource(
                        R.string.desc_slow_alerts,
                        settings.effectiveSlaThresholdMbps.roundToInt()
                    ),
                    checked = settings.notifyOnSlowSpeed,
                    onCheckedChange = { wantEnabled ->
                        if (wantEnabled && !hasSchedulePro) {
                            onOpenPaywall()
                        } else if (wantEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                onSetNotifyOnSlowSpeed(true)
                            } else {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else {
                            onSetNotifyOnSlowSpeed(wantEnabled)
                        }
                    },
                    switchTag = "slow_alerts_switch"
                )

                Spacer(modifier = Modifier.height(10.dp))
                val lastBgText = if (settings.lastBackgroundRunMillis > 0L) {
                    val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                        .format(Date(settings.lastBackgroundRunMillis))
                    "${settings.lastBackgroundStatus} ($fmt)"
                } else {
                    settings.lastBackgroundStatus
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.label_last_bg_run),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                    Text(
                        text = lastBgText,
                        style = MaterialTheme.typography.labelLarge,
                        color = ElectricCyan
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                val healthSummaryText = if (latestHealthLog != null) {
                    val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                        .format(Date(latestHealthLog.timestampMillis))
                    "${latestHealthLog.healthStatus.name} • $fmt"
                } else {
                    "Pending first check"
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.label_last_health_check),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                    Text(
                        text = healthSummaryText,
                        style = MaterialTheme.typography.labelLarge,
                        color = SignalEmerald
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onRunHealthCheckNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("run_health_check_now_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_run_health_check),
                        color = ElectricCyan
                    )
                }
            }

            // App Info, Version & Legal Disclosures Card
            AppInfoAndLegalCard()

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showProfileDialog) {
        QuickSettingsDialog(
            initialRegion = settings.serverRegion,
            initialMode = settings.testMode,
            initialDataCapMb = settings.dataCapMb,
            initialSaveHistory = settings.saveHistoryEnabled,
            initialProtocolPreference = settings.httpProtocolPreference,
            initialSingleStreamEnabled = settings.singleStreamComparisonEnabled,
            onDismiss = { showProfileDialog = false },
            onApply = { region, mode ->
                showProfileDialog = false
                if (onUpdateProProfile == null && onUpdateExtendedProfile == null) {
                    onUpdateTestProfile(region, mode)
                }
            },
            onApplyProfile = if (onUpdateProProfile == null) {
                onUpdateExtendedProfile?.let { handler ->
                    { region, mode, capMb, saveHistory ->
                        showProfileDialog = false
                        handler(region, mode, capMb, saveHistory)
                    }
                }
            } else null,
            onApplyProProfile = onUpdateProProfile?.let { handler ->
                { region, mode, capMb, saveHistory, proto, singleStream ->
                    showProfileDialog = false
                    handler(region, mode, capMb, saveHistory, proto, singleStream)
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = InkPrimary
        )
        Spacer(modifier = Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun BackendOptionRow(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) CardSubtle else ObsidianBg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) ElectricCyan.copy(alpha = 0.7f) else GraphiteBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = if (selected) ElectricCyan else InkPrimary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )
    }
}

@Composable
private fun UnitChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) ElectricCyan else ObsidianBg,
            contentColor = if (selected) CyanDeep else SlateMuted
        ),
        modifier = modifier
            .height(48.dp)
            .minimumInteractiveComponentSize()
    ) {
        Text(text = label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = CyanDeep,
                checkedTrackColor = SignalEmerald,
                uncheckedThumbColor = SlateMuted,
                uncheckedTrackColor = ObsidianBg,
                uncheckedBorderColor = GraphiteBorder
            ),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag(switchTag)
        )
    }
}
