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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.IspSlaReport
import com.example.domain.subscription.SubscriptionStatus
import com.example.ui.theme.AmberDeep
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

@Composable
fun ProBadgePill(
    entitlement: EntitlementState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPro = entitlement.hasProAccess()
    val accent = when {
        entitlement.needsBillingAttention -> AmberPulse
        isPro -> SignalEmerald
        else -> AmberPulse
    }
    val label = if (isPro) entitlement.tier.shortBadge else stringResource(R.string.pro_upgrade_pill)
    val icon = if (isPro) Icons.Rounded.Verified else Icons.Rounded.AutoAwesome

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("pro_badge_pill")
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ContextualUpgradeBanner(
    title: String,
    body: String,
    ctaLabel: String = stringResource(R.string.pro_action_unlock),
    onUpgradeClick: () -> Unit,
    onDismiss: (() -> Unit)? = null,
    tag: String = "contextual_upgrade_banner",
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(CardElevated, AmberDeep.copy(alpha = 0.45f))
                )
            )
            .border(1.dp, AmberPulse.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag(tag)
    ) {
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
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = AmberPulse,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_dismiss_upgrade_banner),
                        tint = SlateMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )
        Button(
            onClick = onUpgradeClick,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = AmberPulse,
                contentColor = AmberDeep
            ),
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("${tag}_cta")
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = ctaLabel, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun ProFeatureLockOverlay(
    featureTitle: String,
    featureDescription: String,
    onUnlockClick: () -> Unit,
    tag: String = "pro_lock_overlay",
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianBg.copy(alpha = 0.92f))
            .border(1.dp, AmberPulse.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag(tag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = AmberPulse,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = featureTitle,
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = stringResource(R.string.pro_badge_short),
                style = MaterialTheme.typography.labelSmall,
                color = AmberPulse,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AmberPulse.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        Text(
            text = featureDescription,
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )
        OutlinedButton(
            onClick = onUnlockClick,
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("${tag}_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = AmberPulse,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.pro_action_unlock),
                color = AmberPulse
            )
        }
    }
}

@Composable
fun IspSlaComplianceCard(
    slaReport: IspSlaReport,
    hasProAccess: Boolean,
    onExportPdf: () -> Unit,
    onUnlockPro: () -> Unit,
    modifier: Modifier = Modifier
) {
    val complianceColor = when {
        slaReport.compliancePercent >= 90.0 -> SignalEmerald
        slaReport.compliancePercent >= 70.0 -> AmberPulse
        else -> SignalCoral
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("isp_sla_compliance_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ISP SLA PROOF & TIME-OF-DAY",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
                Text(
                    text = "Target ≥ ${String.format(Locale.US, "%.0f", slaReport.thresholdMbps)} Mbps (${slaReport.thresholdPercent}% of ${String.format(Locale.US, "%.0f", slaReport.promisedDownloadMbps)} Mbps plan)",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
            OutlinedButton(
                onClick = if (hasProAccess) onExportPdf else onUnlockPro,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("history_export_pdf_button")
            ) {
                Icon(
                    imageVector = if (hasProAccess) Icons.Rounded.PictureAsPdf else Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = if (hasProAccess) ElectricCyan else AmberPulse,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_export_isp_pdf),
                    color = if (hasProAccess) ElectricCyan else AmberPulse
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SlaMiniStat(
                label = "Compliance",
                value = String.format(Locale.US, "%.0f%%", slaReport.compliancePercent),
                accent = complianceColor,
                modifier = Modifier.weight(1f)
            )
            SlaMiniStat(
                label = "Breaches",
                value = "${slaReport.breachCount}/${slaReport.totalTests}",
                accent = if (slaReport.breachCount > 0) SignalCoral else SignalEmerald,
                modifier = Modifier.weight(1f)
            )
            SlaMiniStat(
                label = "Min Down",
                value = "${String.format(Locale.US, "%.0f", slaReport.minDownloadMbps)} Mbps",
                accent = ElectricCyan,
                modifier = Modifier.weight(1f)
            )
        }

        if (hasProAccess) {
            val maxBucketSpeed = slaReport.timeOfDayBreakdown
                .maxOfOrNull { it.avgDownloadMbps }
                ?.coerceAtLeast(slaReport.thresholdMbps)
                ?: 100.0
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                slaReport.timeOfDayBreakdown.forEach { bucket ->
                    val ratio = if (bucket.sampleCount == 0) 0f
                    else (bucket.avgDownloadMbps / maxBucketSpeed).toFloat().coerceIn(0.05f, 1f)
                    val barColor = when {
                        bucket.sampleCount == 0 -> SlateMuted
                        bucket.breachCount > 0 -> SignalCoral
                        else -> SignalEmerald
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${bucket.window.label} (${bucket.sampleCount})",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkPrimary
                            )
                            Text(
                                text = if (bucket.sampleCount > 0) {
                                    "${String.format(Locale.US, "%.1f", bucket.avgDownloadMbps)} Mbps"
                                } else {
                                    "No samples"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = barColor
                            )
                        }
                        LinearProgressIndicator(
                            progress = { ratio },
                            color = barColor,
                            trackColor = ObsidianBg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlaMiniStat(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SettingsProStatusCard(
    entitlement: EntitlementState,
    onOpenPaywall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPro = entitlement.hasProAccess()
    val accent = when {
        entitlement.status == SubscriptionStatus.PAST_DUE || entitlement.status == SubscriptionStatus.EXPIRED -> SignalCoral
        entitlement.status == SubscriptionStatus.GRACE_PERIOD -> AmberPulse
        isPro -> SignalEmerald
        else -> ElectricCyan
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(CardElevated, CardSubtle)
                )
            )
            .border(1.5.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("settings_pro_status_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (entitlement.needsBillingAttention) {
                        Icons.Rounded.WarningAmber
                    } else if (isPro) {
                        Icons.Rounded.Verified
                    } else {
                        Icons.Rounded.AutoAwesome
                    },
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = if (isPro) "PulseNet ${entitlement.tier.displayName}" else stringResource(R.string.pro_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = InkPrimary
                    )
                    Text(
                        text = "${entitlement.status.displayLabel} • ${entitlement.source.displayLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = entitlement.tier.shortBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent
                )
            }
        }

        val detailText = when (entitlement.status) {
            SubscriptionStatus.GRACE_PERIOD -> stringResource(R.string.pro_grace_notice)
            SubscriptionStatus.PAST_DUE -> stringResource(R.string.pro_past_due_notice)
            SubscriptionStatus.EXPIRED -> stringResource(R.string.pro_expired_notice)
            else -> if (isPro) {
                "Scheduled 15m–24h monitoring, ISP SLA alerts, PDF/CSV evidence reports, unlimited history & deep diagnostics unlocked."
            } else {
                stringResource(R.string.pro_subtitle)
            }
        }
        Text(
            text = detailText,
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )

        Button(
            onClick = onOpenPaywall,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isPro) CardSubtle else ElectricCyan,
                contentColor = if (isPro) ElectricCyan else CyanDeep
            ),
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("settings_open_paywall_button")
        ) {
            Text(
                text = if (isPro) stringResource(R.string.pro_action_manage) else stringResource(R.string.pro_action_unlock),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}
