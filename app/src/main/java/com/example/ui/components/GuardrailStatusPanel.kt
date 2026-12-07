package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.domain.subscription.AuditVerdict
import com.example.domain.subscription.BillingAuditRecord
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.GuardrailHealthSnapshot
import com.example.domain.subscription.SubscriptionStatus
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shared Guardrail Status & Immutable Audit Log Panel rendered in both
 * [com.example.ui.screens.SubscriptionPaywallScreen] and [com.example.ui.screens.SettingsScreen].
 */
@Composable
fun GuardrailStatusPanel(
    entitlement: EntitlementState,
    health: GuardrailHealthSnapshot,
    auditLedger: List<BillingAuditRecord>,
    onRunSweeperNow: () -> Unit = {},
    onTestStaleEvent: () -> Unit = {},
    onTestDuplicateReplay: () -> Unit = {},
    initiallyExpanded: Boolean = true,
    showDebugSimulationControls: Boolean = BuildConfig.DEBUG,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    val nowMillis = System.currentTimeMillis()
    val isOfflineLocked = entitlement.isOfflineGraceExpired(nowMillis)
    val statusBadgeColor = when {
        isOfflineLocked || entitlement.status == SubscriptionStatus.REVOKED ||
            entitlement.status == SubscriptionStatus.PAST_DUE ||
            entitlement.status == SubscriptionStatus.EXPIRED -> SignalCoral
        entitlement.status == SubscriptionStatus.GRACE_PERIOD ||
            entitlement.status == SubscriptionStatus.PAUSED -> AmberPulse
        entitlement.hasProAccess(nowMillis) -> SignalEmerald
        else -> ElectricCyan
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, ElectricCyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("guardrail_status_panel")
    ) {
        // Header row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { expanded = !expanded }
                .testTag("guardrail_panel_toggle")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = stringResource(R.string.guardrail_panel_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = stringResource(R.string.guardrail_panel_subtitle),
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
                    text = entitlement.status.canonicalName,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusBadgeColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusBadgeColor.copy(alpha = 0.16f))
                        .border(1.dp, statusBadgeColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("guardrail_state_chip")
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
                // Row 1: 9-State Lifecycle & 72h Offline Grace Window
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val monoClockLabel = if (entitlement.lastUpdatedMillis > 0L) {
                        SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
                            .format(Date(entitlement.lastUpdatedMillis))
                    } else {
                        "Initial"
                    }
                    GuardrailMetricTile(
                        title = "9-STATE & PLAN",
                        value = "${entitlement.status.canonicalName} • ${entitlement.planVersion}",
                        detail = "Clock: $monoClockLabel",
                        accent = statusBadgeColor,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("guardrail_tile_lifecycle")
                    )

                    val graceRemaining = entitlement.offlineGraceRemainingMillis(nowMillis)
                    val graceValue = when {
                        isOfflineLocked -> "Expired (Locked)"
                        graceRemaining != null -> {
                            val hrs = graceRemaining / (60L * 60L * 1000L)
                            val mins = (graceRemaining % (60L * 60L * 1000L)) / (60L * 1000L)
                            "${hrs}h ${mins}m left"
                        }
                        else -> "${entitlement.offlineGraceHours}h Window Ready"
                    }
                    GuardrailMetricTile(
                        title = "OFFLINE GRACE",
                        value = graceValue,
                        detail = "Window: ${entitlement.offlineGraceHours}h recurring",
                        accent = if (isOfflineLocked) SignalCoral else SignalEmerald,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("guardrail_tile_offline_grace")
                    )
                }

                // Row 2: Daily BG Runs Cap & Hourly Export Rate Limit
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GuardrailQuotaTile(
                        title = "DAILY BG CAP (UTC)",
                        used = health.dailyBackgroundRunsUsed,
                        limit = health.dailyBackgroundRunsLimit,
                        unitLabel = "runs",
                        modifier = Modifier
                            .weight(1f)
                            .testTag("guardrail_tile_daily_quota")
                    )
                    GuardrailQuotaTile(
                        title = "EXPORT RATE LIMIT",
                        used = health.exportsUsedLastHour,
                        limit = health.exportsLimitPerHour,
                        unitLabel = if (health.exportCooldownSeconds > 0) {
                            "wait ${health.exportCooldownSeconds}s"
                        } else {
                            "/ hour"
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("guardrail_tile_export_quota")
                    )
                }

                // Privacy, Cryptographic Signing & Expiration Sweeper strip
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBg)
                        .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                        .testTag("guardrail_security_strip")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(SignalEmerald)
                        )
                        Text(
                            text = "PII Redaction Active • Emails, IPs & Play tokens hashed",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkPrimary
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        val keyLabel = health.signingKeyFingerprint.ifBlank { "provisioned" }
                        Text(
                            text = "SLA Proof Seal: HMAC-SHA256 • Key ID $keyLabel",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = ElectricCyan
                        )
                    }
                    val sweeperLabel = if (health.lastSweeperRunMillis > 0L) {
                        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(health.lastSweeperRunMillis))
                        "${health.lastSweeperResult} ($fmt)"
                    } else {
                        health.lastSweeperResult
                    }
                    Text(
                        text = "Expiration Sweeper: $sweeperLabel • Ledger rows: ${health.totalAuditEntries}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }

                // Guardrail Verification Action Row (Debug builds only)
                if (showDebugSimulationControls) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onRunSweeperNow,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("guardrail_run_sweeper_button")
                        ) {
                            Text(
                                text = stringResource(R.string.guardrail_action_sweep),
                                color = ElectricCyan,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onTestStaleEvent,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("guardrail_test_stale_button")
                        ) {
                            Text(
                                text = stringResource(R.string.guardrail_action_test_stale),
                                color = AmberPulse,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onTestDuplicateReplay,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("guardrail_test_duplicate_button")
                        ) {
                            Text(
                                text = stringResource(R.string.guardrail_action_test_dup),
                                color = SignalEmerald,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Immutable Append-Only Audit Ledger Feed
                Text(
                    text = stringResource(R.string.guardrail_ledger_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricCyan
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("guardrail_audit_ledger_list")
                ) {
                    if (auditLedger.isEmpty()) {
                        Text(
                            text = stringResource(R.string.guardrail_ledger_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianBg)
                                .padding(10.dp)
                        )
                    } else {
                        auditLedger.take(8).forEach { entry ->
                            AuditLedgerEntryRow(entry = entry)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuardrailMetricTile(
    title: String,
    value: String,
    detail: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = accent
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
            color = InkPrimary,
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

@Composable
private fun GuardrailQuotaTile(
    title: String,
    used: Int,
    limit: Int,
    unitLabel: String,
    modifier: Modifier = Modifier
) {
    val fraction = if (limit > 0) (used.toFloat() / limit.toFloat()).coerceIn(0f, 1f) else 0f
    val barColor = when {
        fraction >= 0.9f -> SignalCoral
        fraction >= 0.7f -> AmberPulse
        else -> ElectricCyan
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
            text = "$used / $limit $unitLabel",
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
    }
}

@Composable
private fun AuditLedgerEntryRow(entry: BillingAuditRecord) {
    val verdictColor = when (entry.verdict) {
        AuditVerdict.APPLIED -> SignalEmerald
        AuditVerdict.DUPLICATE_IGNORED -> ElectricCyan
        AuditVerdict.STALE_REJECTED,
        AuditVerdict.SWEEPER_EXPIRED,
        AuditVerdict.DOUBLE_SUB_BLOCKED -> AmberPulse
        AuditVerdict.ILLEGAL_TRANSITION,
        AuditVerdict.QUOTA_BLOCKED,
        AuditVerdict.OFFLINE_GRACE_LOCKED -> SignalCoral
    }
    val timeText = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(entry.timestampMillis))
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg)
            .border(1.dp, verdictColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(10.dp)
            .testTag("audit_ledger_row_${entry.verdict.name.lowercase()}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = entry.verdict.label.uppercase(Locale.US),
                style = MaterialTheme.typography.labelSmall,
                color = verdictColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(verdictColor.copy(alpha = 0.16f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
            Text(
                text = "${entry.fromStatus} → ${entry.toStatus} • $timeText",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = SlateMuted
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "${entry.eventType} (${entry.tier})",
                style = MaterialTheme.typography.labelMedium,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (entry.amountMinor > 0L) {
                Text(
                    text = "${entry.money.formatDisplay()} ${entry.currencyCode}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = ElectricCyan
                )
            }
        }
        if (entry.redactedNote.isNotBlank()) {
            Text(
                text = entry.redactedNote,
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = "ID: ${entry.correlationId} • Token: ${entry.redactedTokenHash} • ${entry.planVersion}",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = SlateMuted.copy(alpha = 0.8f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
