package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Webhook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.integrations.DataResidencyRegion
import com.example.domain.integrations.IntegrationAuditRecord
import com.example.domain.integrations.IntegrationAuditVerdict
import com.example.domain.integrations.IntegrationPlanTier
import com.example.domain.integrations.IntegrationScope
import com.example.domain.integrations.ScopedApiKeyRecord
import com.example.domain.integrations.WebhookEndpointRecord
import com.example.domain.integrations.WebhookEventType
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.EndpointValidationResult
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
import com.example.ui.viewmodel.IntegrationsTab
import com.example.ui.viewmodel.IntegrationsUiState
import com.example.ui.viewmodel.OneTimeSecretReveal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun IntegrationsConsoleScreen(
    uiState: IntegrationsUiState,
    onBack: () -> Unit,
    onOpenPaywall: () -> Unit,
    onSelectTab: (IntegrationsTab) -> Unit,
    onCreateWebhook: (name: String, url: String, events: Set<WebhookEventType>, redactPii: Boolean) -> Unit,
    onToggleWebhook: (webhookId: String, enabled: Boolean) -> Unit,
    onDeleteWebhook: (webhookId: String) -> Unit,
    onSendSignedTestWebhook: (webhookId: String, dispatchOverNetwork: Boolean) -> Unit,
    onTestReplayDefense: () -> Unit,
    onIssueScopedApiKey: (label: String, scopes: Set<IntegrationScope>, ttlHours: Int) -> Unit,
    onRevokeApiKey: (keyId: String) -> Unit,
    onUpdateComplianceSettings: (region: DataResidencyRegion, cmekKeyId: String, overageOptIn: Boolean) -> Unit,
    onSetAuditFilter: (IntegrationAuditVerdict?) -> Unit,
    onDismissOneTimeSecret: () -> Unit,
    onClearBanner: () -> Unit
) {
    BackHandler(onBack = onBack)

    var showCreateWebhookDialog by remember { mutableStateOf(false) }
    var showIssueKeyDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("integrations_console_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("integrations_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = InkPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Integrations & Monetization",
                        style = MaterialTheme.typography.titleLarge,
                        color = InkPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Tenant: ${uiState.tenantId} • ${uiState.planTier.badge}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = SlateMuted
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (uiState.auditChainVerified) SignalEmerald.copy(alpha = 0.14f) else SignalCoral.copy(alpha = 0.16f))
                        .border(
                            1.dp,
                            if (uiState.auditChainVerified) SignalEmerald.copy(alpha = 0.5f) else SignalCoral.copy(alpha = 0.6f),
                            RoundedCornerShape(10.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("integrations_chain_badge")
                ) {
                    Text(
                        text = if (uiState.auditChainVerified) "CHAIN OK" else "TAMPERED",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = if (uiState.auditChainVerified) SignalEmerald else SignalCoral
                    )
                }
            }

            // One-Time Secret Reveal Card
            AnimatedVisibility(visible = uiState.oneTimeSecret != null) {
                uiState.oneTimeSecret?.let { reveal ->
                    OneTimeSecretCard(
                        reveal = reveal,
                        onDismiss = onDismissOneTimeSecret
                    )
                }
            }

            // Status / Error Feedback Banner
            AnimatedVisibility(visible = !uiState.statusBanner.isNullOrBlank()) {
                val accent = if (uiState.isStatusError) SignalCoral else SignalEmerald
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.12f))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("integrations_status_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = uiState.statusBanner.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClearBanner) {
                        Text("OK", color = accent)
                    }
                }
            }

            // Segmented Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IntegrationsTab.entries.forEach { tab ->
                    val selected = uiState.selectedTab == tab
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectTab(tab) },
                        label = {
                            val badge = when (tab) {
                                IntegrationsTab.WEBHOOKS -> " (${uiState.activeWebhookCount})"
                                IntegrationsTab.API_KEYS -> " (${uiState.activeApiKeyCount})"
                                IntegrationsTab.AUDIT -> " (${uiState.auditLedger.size})"
                                IntegrationsTab.OVERVIEW -> ""
                            }
                            Text("${tab.label}$badge")
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                            selectedLabelColor = ElectricCyan,
                            containerColor = CardElevated,
                            labelColor = SlateMuted
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("integrations_tab_${tab.name.lowercase()}")
                    )
                }
            }

            // Active Tab Content
            when (uiState.selectedTab) {
                IntegrationsTab.OVERVIEW -> OverviewTabContent(
                    uiState = uiState,
                    onOpenPaywall = onOpenPaywall,
                    onUpdateComplianceSettings = onUpdateComplianceSettings
                )
                IntegrationsTab.WEBHOOKS -> WebhooksTabContent(
                    uiState = uiState,
                    onOpenCreateDialog = { showCreateWebhookDialog = true },
                    onToggleWebhook = onToggleWebhook,
                    onDeleteWebhook = onDeleteWebhook,
                    onSendSignedTest = onSendSignedTestWebhook,
                    onTestReplayDefense = onTestReplayDefense
                )
                IntegrationsTab.API_KEYS -> ApiKeysTabContent(
                    uiState = uiState,
                    onOpenIssueDialog = { showIssueKeyDialog = true },
                    onRevokeKey = onRevokeApiKey
                )
                IntegrationsTab.AUDIT -> AuditTabContent(
                    uiState = uiState,
                    onSetAuditFilter = onSetAuditFilter
                )
            }
        }
    }

    if (showCreateWebhookDialog) {
        CreateWebhookDialog(
            onDismiss = { showCreateWebhookDialog = false },
            onConfirm = { name, url, events, redact ->
                showCreateWebhookDialog = false
                onCreateWebhook(name, url, events, redact)
            }
        )
    }

    if (showIssueKeyDialog) {
        IssueScopedKeyDialog(
            planTier = uiState.planTier,
            onDismiss = { showIssueKeyDialog = false },
            onConfirm = { label, scopes, ttlHours ->
                showIssueKeyDialog = false
                onIssueScopedApiKey(label, scopes, ttlHours)
            }
        )
    }
}

@Composable
private fun OneTimeSecretCard(
    reveal: OneTimeSecretReveal,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AmberPulse.copy(alpha = 0.12f))
            .border(1.dp, AmberPulse.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .padding(12.dp)
            .testTag("integrations_secret_reveal_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = reveal.title,
                style = MaterialTheme.typography.labelLarge,
                color = AmberPulse,
                fontWeight = FontWeight.Bold
            )
            TextButton(onClick = onDismiss) {
                Text("Dismiss", color = InkPrimary)
            }
        }
        Text(
            text = reveal.secretValue,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = InkPrimary,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ObsidianBg)
                .padding(10.dp)
        )
        Text(
            text = reveal.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = SlateMuted
        )
        OutlinedButton(
            onClick = { clipboard.setText(AnnotatedString(reveal.secretValue)) },
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("integrations_copy_secret_button")
        ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy secret", modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text("Copy Secret to Clipboard")
        }
    }
}

@Composable
private fun OverviewTabContent(
    uiState: IntegrationsUiState,
    onOpenPaywall: () -> Unit,
    onUpdateComplianceSettings: (DataResidencyRegion, String, Boolean) -> Unit
) {
    val usage = uiState.monthlyUsage
    val animatedProgress by animateFloatAsState(
        targetValue = usage.usageRatio.coerceIn(0f, 1f),
        animationSpec = spring(),
        label = "quota_meter"
    )
    val meterColor = when {
        usage.isQuotaExceeded -> SignalCoral
        usage.isSoftWarning -> AmberPulse
        else -> ElectricCyan
    }

    var selectedRegion by remember(uiState.complianceSettings.dataResidencyRegion) {
        mutableStateOf(uiState.complianceSettings.dataResidencyRegion)
    }
    var cmekInput by remember(uiState.complianceSettings.cmekKeyId) {
        mutableStateOf(uiState.complianceSettings.cmekKeyId)
    }
    var overageEnabled by remember(uiState.complianceSettings.overageOptInEnabled) {
        mutableStateOf(uiState.complianceSettings.overageOptInEnabled)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            // Metered Monthly Quota Card
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardElevated)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
                    .padding(16.dp)
                    .testTag("integrations_quota_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "MONTHLY METERED QUOTA (${usage.monthKey})",
                            style = MaterialTheme.typography.labelMedium,
                            color = SlateMuted
                        )
                        Text(
                            text = "${usage.totalMeteredEvents} / ${usage.allowance} events",
                            style = MaterialTheme.typography.titleLarge,
                            fontFamily = FontFamily.Monospace,
                            color = InkPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(meterColor.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${usage.percentUsed}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = FontFamily.Monospace,
                            color = meterColor
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = meterColor,
                    trackColor = CardSubtle
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Webhooks: ${usage.webhookDeliveries}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = SlateMuted
                    )
                    Text(
                        text = "API Calls: ${usage.apiCalls}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = SlateMuted
                    )
                    Text(
                        text = "Overage: ${usage.estimatedOverageCost.formatDisplay()}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = if (usage.overageEvents > 0) AmberPulse else SignalEmerald
                    )
                }

                if (usage.isSoftWarning || usage.isQuotaExceeded) {
                    Text(
                        text = if (usage.isQuotaExceeded) {
                            "100% monthly allowance reached. Upgrade plan or enable metered overage to continue."
                        } else {
                            "80% soft threshold reached. Monitor webhook volume or upgrade tier."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = meterColor
                    )
                }

                Button(
                    onClick = onOpenPaywall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = CyanDeep
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("integrations_upgrade_button")
                ) {
                    Text("Manage Recurring Plan (${uiState.planTier.displayName})")
                }
            }
        }

        item {
            // Tier-Gated Entitlement Comparison Strip
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardElevated)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
                    .padding(16.dp)
                    .testTag("integrations_tier_matrix_card")
            ) {
                Text(
                    text = "TIER-GATED INTEGRATION ALLOWANCES",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
                IntegrationPlanTier.entries.forEach { tier ->
                    val isCurrent = tier == uiState.planTier
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isCurrent) ElectricCyan.copy(alpha = 0.10f) else CardSubtle)
                            .border(
                                1.dp,
                                if (isCurrent) ElectricCyan.copy(alpha = 0.55f) else GraphiteBorder,
                                RoundedCornerShape(12.dp)
                            )
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isCurrent) "${tier.displayName} • CURRENT" else tier.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isCurrent) ElectricCyan else InkPrimary
                            )
                            Text(
                                text = "${tier.maxWebhooks} webhooks • ${tier.maxApiKeys} keys (max ${tier.maxKeyTtlHours}h TTL) • ${tier.rateLimitPerMinute}/min",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        Text(
                            text = "${tier.monthlyEventAllowance}/mo",
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = FontFamily.Monospace,
                            color = SignalEmerald
                        )
                    }
                }
            }
        }

        item {
            // Enterprise Compliance, Residency & Metered Overage Card
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardElevated)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
                    .padding(16.dp)
                    .testTag("integrations_compliance_card")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = AmberPulse)
                    Text(
                        text = "RESIDENCY, CMEK & OVERAGE GUARDRAILS",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmberPulse
                    )
                }

                Text(
                    text = "Data Residency Region ${if (uiState.planTier.supportsCmekAndResidency) "(Enterprise Unlocked)" else "(Enterprise Required for Custom)"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DataResidencyRegion.entries.forEach { region ->
                        FilterChip(
                            selected = selectedRegion == region,
                            onClick = { selectedRegion = region },
                            label = { Text(region.regionCode) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }

                OutlinedTextField(
                    value = cmekInput,
                    onValueChange = { cmekInput = it },
                    label = { Text("Customer-Managed Encryption Key (CMEK) Reference") },
                    placeholder = { Text("projects/org/locations/asia-south1/keyRings/...") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = GraphiteBorder,
                        focusedTextColor = InkPrimary,
                        unfocusedTextColor = InkPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("integrations_cmek_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow Metered Overage Continuation",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = if (uiState.planTier.allowOverageBilling) {
                                "Continue deliveries past 100% quota with tracked minor-unit overage."
                            } else {
                                "Requires Pro or Enterprise recurring plan."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    }
                    Switch(
                        checked = overageEnabled,
                        onCheckedChange = { overageEnabled = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = ElectricCyan),
                        modifier = Modifier.testTag("integrations_overage_switch")
                    )
                }

                OutlinedButton(
                    onClick = { onUpdateComplianceSettings(selectedRegion, cmekInput, overageEnabled) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("integrations_save_compliance_button")
                ) {
                    Text("Save Compliance & Metering Policy")
                }
            }
        }
    }
}

@Composable
private fun WebhooksTabContent(
    uiState: IntegrationsUiState,
    onOpenCreateDialog: () -> Unit,
    onToggleWebhook: (String, Boolean) -> Unit,
    onDeleteWebhook: (String) -> Unit,
    onSendSignedTest: (String, Boolean) -> Unit,
    onTestReplayDefense: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "SIGNED OUTBOUND WEBHOOKS",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                    Text(
                        text = "${uiState.activeWebhookCount} / ${uiState.planTier.maxWebhooks} endpoints • AES-256-GCM Vault",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                }
                Button(
                    onClick = onOpenCreateDialog,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = CyanDeep),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("integrations_add_webhook_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add webhook", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Add")
                }
            }
        }

        if (uiState.lastSignedEnvelope != null) {
            item {
                OutlinedButton(
                    onClick = onTestReplayDefense,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("integrations_test_replay_button")
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = AmberPulse)
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Test Replay Attack Defense (Re-submit Last Nonce)")
                }
            }
        }

        if (uiState.webhooks.isEmpty()) {
            item {
                EmptyIntegrationCard(
                    icon = Icons.Rounded.Webhook,
                    title = "No Signed Webhooks Yet",
                    subtitle = "Create a public HTTPS webhook to receive HMAC-SHA256 signed speed test and SLA breach events with PII redaction enabled by default."
                )
            }
        } else {
            items(uiState.webhooks, key = { it.webhookId }) { webhook ->
                WebhookEndpointCard(
                    webhook = webhook,
                    onToggle = { onToggleWebhook(webhook.webhookId, it) },
                    onDelete = { onDeleteWebhook(webhook.webhookId) },
                    onSendSignedTest = { onSendSignedTest(webhook.webhookId, false) }
                )
            }
        }
    }
}

@Composable
private fun WebhookEndpointCard(
    webhook: WebhookEndpointRecord,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onSendSignedTest: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("webhook_card_${webhook.webhookId}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = webhook.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = InkPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = webhook.targetUrl,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = ElectricCyan
                )
            }
            Switch(
                checked = webhook.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedThumbColor = SignalEmerald)
            )
        }

        Text(
            text = "Events: ${webhook.events.joinToString(" • ") { it.wireName }}",
            style = MaterialTheme.typography.bodySmall,
            color = SlateMuted
        )
        Text(
            text = "Vault Seal: ${webhook.secretFingerprint} • PII Redaction: ${if (webhook.redactPii) "ON" else "OFF"} • ${webhook.lastDeliveryStatus}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = SignalEmerald
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSendSignedTest,
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("webhook_test_${webhook.webhookId}")
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("Send Signed Test")
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("webhook_delete_${webhook.webhookId}")
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete webhook", tint = SignalCoral)
            }
        }
    }
}

@Composable
private fun ApiKeysTabContent(
    uiState: IntegrationsUiState,
    onOpenIssueDialog: () -> Unit,
    onRevokeKey: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "SHORT-LIVED SCOPED API KEYS",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                    Text(
                        text = "${uiState.activeApiKeyCount} / ${uiState.planTier.maxApiKeys} active • Max TTL ${uiState.planTier.maxKeyTtlHours}h",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                }
                Button(
                    onClick = onOpenIssueDialog,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = CyanDeep),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("integrations_issue_key_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Issue key", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Issue")
                }
            }
        }

        if (uiState.apiKeys.isEmpty()) {
            item {
                EmptyIntegrationCard(
                    icon = Icons.Rounded.Key,
                    title = "No Scoped API Keys Issued",
                    subtitle = "Mint least-privilege, short-lived keys bound strictly to your tenant. Secrets are shown once and stored solely as SHA-256 hashes."
                )
            }
        } else {
            items(uiState.apiKeys, key = { it.keyId }) { key ->
                ScopedApiKeyCard(
                    record = key,
                    onRevoke = { onRevokeKey(key.keyId) }
                )
            }
        }
    }
}

@Composable
private fun ScopedApiKeyCard(
    record: ScopedApiKeyRecord,
    onRevoke: () -> Unit
) {
    val active = record.isActive()
    val statusColor = when {
        record.isRevoked -> SignalCoral
        record.isExpired() -> AmberPulse
        else -> SignalEmerald
    }
    val statusLabel = when {
        record.isRevoked -> "REVOKED"
        record.isExpired() -> "EXPIRED"
        else -> "ACTIVE"
    }
    val expiresText = remember(record.expiresAtMillis) {
        SimpleDateFormat("MMM dd, HH:mm 'UTC'", Locale.US).format(Date(record.expiresAtMillis))
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("apikey_card_${record.keyId}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = InkPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${record.keyPrefix}•••••••• • SHA-256 ${record.keyHashSha256.take(10)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = ElectricCyan
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(statusColor.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = statusColor
                )
            }
        }

        Text(
            text = "Scopes: ${record.scopes.joinToString(", ") { it.wireName }}",
            style = MaterialTheme.typography.bodySmall,
            color = SlateMuted
        )
        Text(
            text = "Expires: $expiresText • Tenant: ${record.tenantId}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = SlateMuted
        )

        if (active) {
            OutlinedButton(
                onClick = onRevoke,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("apikey_revoke_${record.keyId}")
            ) {
                Text("Revoke Immediately", color = SignalCoral)
            }
        }
    }
}

@Composable
private fun AuditTabContent(
    uiState: IntegrationsUiState,
    onSetAuditFilter: (IntegrationAuditVerdict?) -> Unit
) {
    val filters = remember {
        listOf(
            null to "All",
            IntegrationAuditVerdict.ALLOWED to "Allowed",
            IntegrationAuditVerdict.SIGNATURE_VERIFIED to "Verified",
            IntegrationAuditVerdict.QUOTA_BLOCKED to "Quota",
            IntegrationAuditVerdict.KEY_REVOKED to "Revoked",
            IntegrationAuditVerdict.SIGNATURE_REJECTED to "Rejected"
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { (verdict, label) ->
                    FilterChip(
                        selected = uiState.auditFilter == verdict,
                        onClick = { onSetAuditFilter(verdict) },
                        label = { Text(label) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }
            }
        }

        if (uiState.filteredAuditLedger.isEmpty()) {
            item {
                EmptyIntegrationCard(
                    icon = Icons.Rounded.Lock,
                    title = "No Audit Entries Yet",
                    subtitle = "Every API key issuance, revocation, webhook delivery, and quota check is appended here with a SHA-256 hash chain."
                )
            }
        } else {
            items(uiState.filteredAuditLedger, key = { it.id }) { entry ->
                AuditLedgerEntryCard(entry = entry)
            }
        }
    }
}

@Composable
private fun AuditLedgerEntryCard(entry: IntegrationAuditRecord) {
    val accent: Color = when (entry.verdict) {
        IntegrationAuditVerdict.ALLOWED,
        IntegrationAuditVerdict.SIGNATURE_VERIFIED -> SignalEmerald
        IntegrationAuditVerdict.QUOTA_BLOCKED,
        IntegrationAuditVerdict.SCOPE_DENIED -> AmberPulse
        IntegrationAuditVerdict.KEY_REVOKED,
        IntegrationAuditVerdict.SIGNATURE_REJECTED,
        IntegrationAuditVerdict.TENANT_DENIED -> SignalCoral
    }
    val timeLabel = remember(entry.timestampMillis) {
        SimpleDateFormat("MMM dd HH:mm:ss", Locale.US).format(Date(entry.timestampMillis))
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(14.dp))
            .padding(12.dp)
            .testTag("audit_entry_${entry.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = entry.action,
                style = MaterialTheme.typography.labelLarge,
                color = InkPrimary,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = entry.verdict.displayLabel,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontFamily = FontFamily.Monospace
            )
        }
        Text(
            text = entry.redactedDetail,
            style = MaterialTheme.typography.bodySmall,
            color = SlateMuted
        )
        Text(
            text = "$timeLabel • #${entry.entryHash.take(12)} ← ${entry.prevEntryHash.take(8)}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = ElectricCyan.copy(alpha = 0.8f)
        )
    }
}

@Composable
private fun EmptyIntegrationCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(24.dp)
    ) {
        Icon(icon, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(36.dp))
        Text(text = title, style = MaterialTheme.typography.titleMedium, color = InkPrimary)
        Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
    }
}

@Composable
private fun CreateWebhookDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, Set<WebhookEventType>, Boolean) -> Unit
) {
    var name by remember { mutableStateOf("Ops Alert Webhook") }
    var targetUrl by remember { mutableStateOf("https://hooks.example.com/pulsenet") }
    var selectedEvents by remember { mutableStateOf(setOf(WebhookEventType.SPEEDTEST_COMPLETED, WebhookEventType.SLA_BREACH_DETECTED)) }
    var redactPii by remember { mutableStateOf(true) }

    val urlCheck = remember(targetUrl) {
        val trimmed = targetUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) {
            EndpointValidationResult.Rejected("Must start with https://")
        } else {
            CustomEndpointValidator.validateUrl(trimmed)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardElevated,
        title = { Text("Create Signed Webhook", color = InkPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Webhook Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_webhook_name")
                )
                OutlinedTextField(
                    value = targetUrl,
                    onValueChange = { targetUrl = it },
                    label = { Text("Public HTTPS Endpoint URL") },
                    singleLine = true,
                    isError = urlCheck is EndpointValidationResult.Rejected,
                    supportingText = {
                        val msg = when (urlCheck) {
                            is EndpointValidationResult.Allowed -> "Public HTTPS endpoint validated."
                            is EndpointValidationResult.Rejected -> urlCheck.reason
                        }
                        Text(msg, color = if (urlCheck is EndpointValidationResult.Allowed) SignalEmerald else SignalCoral)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_webhook_url")
                )
                Text("Subscribed Events", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WebhookEventType.entries.forEach { ev ->
                        val picked = ev in selectedEvents
                        FilterChip(
                            selected = picked,
                            onClick = {
                                selectedEvents = if (picked && selectedEvents.size > 1) {
                                    selectedEvents - ev
                                } else {
                                    selectedEvents + ev
                                }
                            },
                            label = { Text(ev.displayLabel) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Scrub SSIDs & IPs (Default On)", style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                    Switch(checked = redactPii, onCheckedChange = { redactPii = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, targetUrl, selectedEvents, redactPii) },
                enabled = name.isNotBlank() && urlCheck is EndpointValidationResult.Allowed,
                modifier = Modifier.testTag("dialog_webhook_confirm")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun IssueScopedKeyDialog(
    planTier: IntegrationPlanTier,
    onDismiss: () -> Unit,
    onConfirm: (String, Set<IntegrationScope>, Int) -> Unit
) {
    var label by remember { mutableStateOf("CI Telemetry Collector") }
    var selectedScopes by remember { mutableStateOf(setOf(IntegrationScope.TELEMETRY_READ)) }
    val ttlOptions = remember(planTier) {
        listOf(1, 24, 168, 720, 2160).filter { it <= planTier.maxKeyTtlHours }
    }
    var selectedTtlHours by remember(ttlOptions) { mutableIntStateOf(ttlOptions.lastOrNull() ?: 24) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardElevated,
        title = { Text("Issue Short-Lived Scoped Key", color = InkPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Key Label") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_apikey_label")
                )
                Text(
                    text = "Least-Privilege Scopes (${planTier.displayName})",
                    style = MaterialTheme.typography.labelMedium,
                    color = SlateMuted
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    IntegrationScope.entries.forEach { scope ->
                        val allowed = scope in planTier.allowedScopes
                        val checked = scope in selectedScopes
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (checked) ElectricCyan.copy(alpha = 0.14f) else CardSubtle)
                                .clickable(enabled = allowed) {
                                    selectedScopes = if (checked && selectedScopes.size > 1) {
                                        selectedScopes - scope
                                    } else {
                                        selectedScopes + scope
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${scope.displayLabel} (${scope.wireName})",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (allowed) InkPrimary else SlateMuted
                            )
                            Text(
                                text = when {
                                    !allowed -> "PRO+"
                                    checked -> "ON"
                                    else -> "OFF"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = if (!allowed) AmberPulse else if (checked) ElectricCyan else SlateMuted
                            )
                        }
                    }
                }
                Text("Key Expiry TTL", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ttlOptions.forEach { hours ->
                        val ttlLabel = if (hours < 24) "${hours}h" else "${hours / 24}d"
                        FilterChip(
                            selected = selectedTtlHours == hours,
                            onClick = { selectedTtlHours = hours },
                            label = { Text(ttlLabel) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(label, selectedScopes, selectedTtlHours) },
                enabled = label.isNotBlank() && selectedScopes.isNotEmpty(),
                modifier = Modifier.testTag("dialog_apikey_confirm")
            ) {
                Text("Issue Key")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
