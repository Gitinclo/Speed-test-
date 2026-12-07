package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.domain.subscription.BillingCatalogOffer
import com.example.domain.subscription.SubscriptionStatus
import com.example.domain.subscription.SubscriptionTier
import com.example.ui.components.GuardrailStatusPanel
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
import kotlinx.coroutines.launch
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.viewmodel.SubscriptionUiState

private data class FeatureComparisonRow(
    val feature: String,
    val freeLabel: String,
    val proLabel: String,
    val freeIncluded: Boolean
)

private val comparisonMatrix = listOf(
    FeatureComparisonRow("Speed, Ping, Jitter & Bufferbloat", "Unlimited", "Unlimited", true),
    FeatureComparisonRow("Layer-7 App Readiness & MOS", "Included", "Included", true),
    FeatureComparisonRow("LAN vs. WAN Gateway Check", "Included", "Included", true),
    FeatureComparisonRow("Scheduled Background Checks (15m–24h)", "—", "Included", false),
    FeatureComparisonRow("ISP SLA Drop Alerts & PDF Proof", "—", "Included", false),
    FeatureComparisonRow("On-Device History & CSV Export", "Last 10", "Unlimited + CSV", false),
    FeatureComparisonRow("IPv4/IPv6 Dual-Stack & CGNAT Probe", "—", "Included", false),
    FeatureComparisonRow("Multi-Region Edge Latency Matrix", "—", "Included", false)
)

@Composable
fun SubscriptionPaywallScreen(
    uiState: SubscriptionUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSelectTier: (SubscriptionTier) -> Unit,
    onSubscribeClick: (Activity?) -> Unit,
    onRestoreClick: () -> Unit,
    onActivateLocalPreviewTier: (SubscriptionTier) -> Unit,
    onSimulateLocalStatus: (SubscriptionStatus) -> Unit,
    onClearStatusMessage: () -> Unit,
    onRunSweeperNow: () -> Unit = {},
    onTestStaleEvent: () -> Unit = {},
    onTestDuplicateReplay: () -> Unit = {},
    isLocalPreviewEnabled: Boolean = BuildConfig.DEBUG,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var showLocalTester by remember { mutableStateOf(true) }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            onClearStatusMessage()
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("subscription_paywall_screen")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
        ) {
            // Top bar with Back arrow + Active Tier badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("paywall_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back_from_paywall),
                            tint = InkPrimary
                        )
                    }
                    Text(
                        text = stringResource(R.string.pro_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = InkPrimary
                    )
                }

                val isPro = uiState.entitlement.hasProAccess()
                val statusColor = when {
                    uiState.entitlement.isOfflineGraceExpired() ||
                        uiState.entitlement.status == SubscriptionStatus.PAST_DUE ||
                        uiState.entitlement.status == SubscriptionStatus.EXPIRED ||
                        uiState.entitlement.status == SubscriptionStatus.REVOKED -> SignalCoral
                    uiState.entitlement.status == SubscriptionStatus.GRACE_PERIOD ||
                        uiState.entitlement.status == SubscriptionStatus.PAUSED -> AmberPulse
                    isPro -> SignalEmerald
                    else -> SlateMuted
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusColor.copy(alpha = 0.16f))
                        .border(1.dp, statusColor.copy(alpha = 0.6f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("paywall_current_status_badge")
                ) {
                    Icon(
                        imageVector = if (isPro) Icons.Rounded.Verified else Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "${uiState.entitlement.tier.displayName} • ${uiState.entitlement.status.displayLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
            }

            // Hero Header Card
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(CardElevated, CardSubtle, AmberDeep.copy(alpha = 0.35f))
                        )
                    )
                    .border(1.dp, ElectricCyan.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                    .padding(18.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = AmberPulse,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = uiState.billingState.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                }
                Text(
                    text = stringResource(R.string.pro_headline),
                    style = MaterialTheme.typography.headlineMedium,
                    color = InkPrimary
                )
                Text(
                    text = stringResource(R.string.pro_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
            }

            // Lifecycle notice banner for GRACE_PERIOD, ON_HOLD (PAST_DUE), PAUSED, EXPIRED, REVOKED, or Offline Grace Lock
            val isOfflineExpired = uiState.entitlement.isOfflineGraceExpired()
            if (isOfflineExpired ||
                uiState.entitlement.status == SubscriptionStatus.GRACE_PERIOD ||
                uiState.entitlement.status == SubscriptionStatus.PAST_DUE ||
                uiState.entitlement.status == SubscriptionStatus.PAUSED ||
                uiState.entitlement.status == SubscriptionStatus.EXPIRED ||
                uiState.entitlement.status == SubscriptionStatus.REVOKED
            ) {
                val noticeColor = when {
                    isOfflineExpired ||
                        uiState.entitlement.status == SubscriptionStatus.PAST_DUE ||
                        uiState.entitlement.status == SubscriptionStatus.EXPIRED ||
                        uiState.entitlement.status == SubscriptionStatus.REVOKED -> SignalCoral
                    else -> AmberPulse
                }
                val noticeText = when {
                    isOfflineExpired -> stringResource(R.string.pro_offline_grace_notice)
                    uiState.entitlement.status == SubscriptionStatus.GRACE_PERIOD -> stringResource(R.string.pro_grace_notice)
                    uiState.entitlement.status == SubscriptionStatus.PAST_DUE -> stringResource(R.string.pro_past_due_notice)
                    uiState.entitlement.status == SubscriptionStatus.PAUSED -> stringResource(R.string.pro_paused_notice)
                    uiState.entitlement.status == SubscriptionStatus.REVOKED -> stringResource(R.string.pro_revoked_notice)
                    else -> stringResource(R.string.pro_expired_notice)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(noticeColor.copy(alpha = 0.14f))
                        .border(1.dp, noticeColor.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                        .testTag("paywall_billing_notice")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = noticeColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = noticeText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkPrimary
                    )
                }
            }

            // Plan Selector Cards
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                uiState.offers.forEach { offer ->
                    PlanOfferCard(
                        offer = offer,
                        selected = uiState.selectedTier == offer.tier,
                        isCurrentActive = uiState.entitlement.hasProAccess() &&
                            uiState.entitlement.tier == offer.tier,
                        onClick = { onSelectTier(offer.tier) }
                    )
                }
            }

            // Exact Minor-Unit Upgrade Proration Preview (when upgrading Monthly -> Annual)
            uiState.upgradeProrationQuote?.let { quote ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SignalEmerald.copy(alpha = 0.12f))
                        .border(1.dp, SignalEmerald.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                        .testTag("paywall_proration_banner")
                ) {
                    Text(
                        text = stringResource(R.string.pro_proration_banner_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = SignalEmerald
                    )
                    Text(
                        text = "Unused ${quote.remainingDays}/${quote.totalPeriodDays}d credit: -${quote.unusedCredit.formatDisplay()} • Net due: ${quote.netDueNow.formatDisplay()} ${quote.netDueNow.normalizedCurrency}",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkPrimary
                    )
                }
            }

            // Primary Subscribe CTA & Restore Purchases
            val selectedOffer = uiState.offers.firstOrNull { it.tier == uiState.selectedTier }
                ?: BillingCatalogOffer(uiState.selectedTier)

            Button(
                onClick = { onSubscribeClick(activity) },
                enabled = !uiState.isProcessing,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = CyanDeep
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("paywall_subscribe_button")
            ) {
                if (uiState.isProcessing) {
                    CircularProgressIndicator(
                        color = CyanDeep,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = stringResource(
                            R.string.pro_action_subscribe,
                            "${selectedOffer.tier.displayName} • ${selectedOffer.formattedPrice}"
                        ),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            OutlinedButton(
                onClick = onRestoreClick,
                enabled = !uiState.isProcessing,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("paywall_restore_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.pro_action_restore),
                    color = ElectricCyan
                )
            }

            // Free vs. Pro Feature Matrix Card
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardElevated)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp)
                    .testTag("paywall_feature_matrix")
            ) {
                Text(
                    text = stringResource(R.string.pro_feature_matrix_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricCyan
                )
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Capability",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted,
                        modifier = Modifier.weight(1.7f)
                    )
                    Text(
                        text = "Free",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted,
                        modifier = Modifier.weight(0.75f)
                    )
                    Text(
                        text = "Pro",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberPulse,
                        modifier = Modifier.weight(0.9f)
                    )
                }
                comparisonMatrix.forEach { row ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianBg)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = row.feature,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkPrimary,
                            modifier = Modifier.weight(1.7f)
                        )
                        Text(
                            text = row.freeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (row.freeIncluded) SignalEmerald else SlateMuted,
                            modifier = Modifier.weight(0.75f)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(0.9f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = SignalEmerald,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = row.proLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalEmerald,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Local Entitlement Testing Studio (debug-only via BuildConfig.DEBUG)
            if (isLocalPreviewEnabled) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(CardElevated)
                        .border(1.dp, AmberPulse.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                        .padding(14.dp)
                        .testTag("local_entitlement_tester_card")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { showLocalTester = !showLocalTester }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Science,
                                contentDescription = null,
                                tint = AmberPulse,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.pro_local_preview_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = InkPrimary
                                )
                                Text(
                                    text = stringResource(R.string.pro_local_preview_subtitle),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMuted
                                )
                            }
                        }
                        Icon(
                            imageVector = if (showLocalTester) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = SlateMuted
                        )
                    }

                    AnimatedVisibility(visible = showLocalTester) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Switch Active Tier",
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricCyan
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                SubscriptionTier.entries.forEach { tier ->
                                    val active = uiState.entitlement.tier == tier &&
                                        (tier == SubscriptionTier.FREE || uiState.entitlement.hasProAccess())
                                    FilterChip(
                                        selected = active,
                                        onClick = { onActivateLocalPreviewTier(tier) },
                                        label = { Text(tier.displayName) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = ObsidianBg,
                                            labelColor = SlateMuted,
                                            selectedContainerColor = CardSubtle,
                                            selectedLabelColor = SignalEmerald
                                        ),
                                        modifier = Modifier.testTag("local_tier_${tier.name.lowercase()}")
                                    )
                                }
                            }

                            Text(
                                text = "Simulate Lifecycle State Machine",
                                style = MaterialTheme.typography.labelMedium,
                                color = AmberPulse
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                SubscriptionStatus.entries.forEach { status ->
                                    val selected = uiState.entitlement.status == status
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSimulateLocalStatus(status) },
                                        label = { Text(status.canonicalName) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = ObsidianBg,
                                            labelColor = SlateMuted,
                                            selectedContainerColor = CardSubtle,
                                            selectedLabelColor = AmberPulse
                                        ),
                                        modifier = Modifier.testTag("local_status_${status.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Google Play Recurring Subscription Terms & Management Deep Link
            val playManageContext = LocalContext.current
            val managePlayFallback = stringResource(R.string.pro_manage_play_fallback)
            val paywallScope = androidx.compose.runtime.rememberCoroutineScope()
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CardElevated)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp)
                    .testTag("paywall_billing_terms_card")
            ) {
                Text(
                    text = stringResource(R.string.pro_billing_terms_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = InkPrimary
                )
                Text(
                    text = stringResource(R.string.pro_billing_terms_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                OutlinedButton(
                    onClick = {
                        val opened = runCatching {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://play.google.com/store/account/subscriptions")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            playManageContext.startActivity(intent)
                        }.isSuccess
                        if (!opened) {
                            paywallScope.launch {
                                snackbarHostState.showSnackbar(managePlayFallback)
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("paywall_manage_play_button")
                ) {
                    Text(
                        text = stringResource(R.string.pro_action_manage_google_play),
                        color = ElectricCyan,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // Dedicated Guardrail Status & Immutable Audit Log Panel (Debug / Local Preview builds only)
            if (isLocalPreviewEnabled) {
                GuardrailStatusPanel(
                    entitlement = uiState.entitlement,
                    health = uiState.guardrailHealth,
                    auditLedger = uiState.auditLedger,
                    onRunSweeperNow = onRunSweeperNow,
                    onTestStaleEvent = onTestStaleEvent,
                    onTestDuplicateReplay = onTestDuplicateReplay,
                    showDebugSimulationControls = isLocalPreviewEnabled
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PlanOfferCard(
    offer: BillingCatalogOffer,
    selected: Boolean,
    isCurrentActive: Boolean,
    onClick: () -> Unit
) {
    val accent = when (offer.tier) {
        SubscriptionTier.PRO_ANNUAL -> ElectricCyan
        SubscriptionTier.ENTERPRISE_MONTHLY -> AmberPulse
        else -> SignalEmerald
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) CardSubtle else CardElevated)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) accent else GraphiteBorder,
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
            .padding(16.dp)
            .testTag("plan_card_${offer.tier.name.lowercase()}")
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
                Text(
                    text = offer.tier.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    color = InkPrimary
                )
                if (isCurrentActive) {
                    Text(
                        text = "ACTIVE",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalEmerald,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(SignalEmerald.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = offer.formattedPrice,
                style = MaterialTheme.typography.headlineSmall,
                color = accent
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = offer.tier.billingCadenceLabel,
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
            offer.tier.highlightBadge?.let { badge ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(accent.copy(alpha = 0.18f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
