package com.example.ui.viewmodel

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.subscription.BillingConnectionState
import com.example.data.subscription.BillingLaunchResult
import com.example.data.subscription.GuardrailQuotaRepository
import com.example.data.subscription.PlayBillingClientManager
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.security.TelemetryIntegritySigner
import com.example.domain.subscription.AuditVerdict
import com.example.domain.subscription.BillingAuditRecord
import com.example.domain.subscription.BillingCatalogOffer
import com.example.domain.subscription.BillingFinancialMath
import com.example.domain.subscription.DoubleSubscriptionCheckResult
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.GuardrailHealthSnapshot
import com.example.domain.subscription.ProrationQuote
import com.example.domain.subscription.StateTransitionResult
import com.example.domain.subscription.SubscriptionStateMachine
import com.example.domain.subscription.SubscriptionStatus
import com.example.domain.subscription.SubscriptionTier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SubscriptionUiState(
    val entitlement: EntitlementState = EntitlementState(),
    val selectedTier: SubscriptionTier = SubscriptionTier.PRO_ANNUAL,
    val offers: List<BillingCatalogOffer> = PlayBillingClientManager.defaultFallbackOffers(),
    val billingState: BillingConnectionState = BillingConnectionState.IDLE,
    val statusMessage: String? = null,
    val isProcessing: Boolean = false,
    val guardrailHealth: GuardrailHealthSnapshot = GuardrailHealthSnapshot(),
    val auditLedger: List<BillingAuditRecord> = emptyList(),
    val upgradeProrationQuote: ProrationQuote? = null
)

class SubscriptionViewModel(
    private val subscriptionRepository: SubscriptionRepository,
    private val playBillingClientManager: PlayBillingClientManager,
    private val guardrailQuotaRepository: GuardrailQuotaRepository? = null,
    private val telemetryIntegritySigner: TelemetryIntegritySigner? = null
) : ViewModel() {

    private val _selectedTier = MutableStateFlow(SubscriptionTier.PRO_ANNUAL)
    private val _localStatusMessage = MutableStateFlow<String?>(null)
    private val _isProcessing = MutableStateFlow(false)

    private val keyFingerprint: String = runCatching {
        telemetryIntegritySigner?.keyFingerprint().orEmpty()
    }.getOrDefault("")

    private val guardrailHealthFlow = combine(
        guardrailQuotaRepository?.observeSnapshot(signingKeyFingerprint = keyFingerprint)
            ?: flowOf(GuardrailHealthSnapshot(signingKeyFingerprint = keyFingerprint)),
        subscriptionRepository.observeAuditCount()
    ) { snapshot, totalEntries ->
        snapshot.copy(totalAuditEntries = totalEntries)
    }

    val guardrailHealth: StateFlow<GuardrailHealthSnapshot> = guardrailHealthFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = GuardrailHealthSnapshot(signingKeyFingerprint = keyFingerprint)
    )

    val auditLedger: StateFlow<List<BillingAuditRecord>> = subscriptionRepository
        .observeAuditLedger(limit = 40)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val coreSubscriptionFlow = combine(
        subscriptionRepository.entitlementFlow,
        _selectedTier,
        playBillingClientManager.catalogOffers,
        playBillingClientManager.connectionState,
        combine(_localStatusMessage, playBillingClientManager.lastStatusMessage, _isProcessing) { localMsg, playMsg, busy ->
            Pair(localMsg ?: playMsg, busy)
        }
    ) { entitlement, selectedTier, offers, billingState, meta ->
        val proration = computeProrationQuote(entitlement, selectedTier, offers)
        SubscriptionUiState(
            entitlement = entitlement,
            selectedTier = selectedTier,
            offers = offers,
            billingState = billingState,
            statusMessage = meta.first,
            isProcessing = meta.second,
            upgradeProrationQuote = proration
        )
    }

    val uiState: StateFlow<SubscriptionUiState> = combine(
        coreSubscriptionFlow,
        guardrailHealthFlow,
        subscriptionRepository.observeAuditLedger(limit = 40)
    ) { base, health, ledger ->
        base.copy(
            guardrailHealth = health,
            auditLedger = ledger
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SubscriptionUiState(
            guardrailHealth = GuardrailHealthSnapshot(signingKeyFingerprint = keyFingerprint)
        )
    )

    val entitlement: StateFlow<EntitlementState> = subscriptionRepository.entitlementFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = EntitlementState()
    )

    fun selectTier(tier: SubscriptionTier) {
        if (tier.isPaidTier) {
            _selectedTier.value = tier
        }
    }

    fun refreshBillingCatalog() {
        playBillingClientManager.connectAndRefresh()
    }

    fun purchaseSelectedPlan(activity: Activity?) {
        val tier = _selectedTier.value
        val current = entitlement.value

        // Guardrail 3.3: Prevent duplicate subscription purchase before launching checkout
        when (val guard = SubscriptionStateMachine.checkDoubleSubscription(current, tier)) {
            is DoubleSubscriptionCheckResult.Blocked -> {
                viewModelScope.launch {
                    subscriptionRepository.recordGuardrailAuditEvent(
                        verdict = AuditVerdict.DOUBLE_SUB_BLOCKED,
                        eventType = "DOUBLE_SUB_GUARD",
                        note = guard.reason,
                        tier = tier
                    )
                }
                _localStatusMessage.value = guard.reason
                return
            }
            is DoubleSubscriptionCheckResult.Allowed -> Unit
        }

        if (activity == null) {
            if (subscriptionRepository.isLocalPreviewEnabled) {
                activateLocalPreview(tier)
            } else {
                _localStatusMessage.value = "Google Play Billing requires an active foreground screen."
            }
            return
        }
        when (val result = playBillingClientManager.launchPurchaseFlow(activity, tier, current)) {
            is BillingLaunchResult.LaunchedPlaySheet -> {
                _localStatusMessage.value = "Opening Google Play checkout for ${tier.displayName}…"
            }
            is BillingLaunchResult.DoubleSubscriptionBlocked -> {
                _localStatusMessage.value = result.reason
            }
            is BillingLaunchResult.FallbackToLocalPreview -> {
                if (subscriptionRepository.isLocalPreviewEnabled) {
                    // Debug build without Play Console SKUs — allow Local Preview testing
                    activateLocalPreview(tier, prefixNote = "Local Preview activated (${tier.displayName})")
                } else {
                    _localStatusMessage.value = "Google Play Billing is unavailable on this device. Please verify Play Store sign-in and try again."
                }
            }
            is BillingLaunchResult.Error -> {
                _localStatusMessage.value = result.message
            }
        }
    }

    fun restorePurchases() {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                val msg = playBillingClientManager.restorePurchases()
                _localStatusMessage.value = msg
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun activateLocalPreview(tier: SubscriptionTier, prefixNote: String? = null) {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                when (val result = subscriptionRepository.activateLocalPreview(tier)) {
                    is StateTransitionResult.Applied -> {
                        _localStatusMessage.value = prefixNote
                            ?: if (tier == SubscriptionTier.FREE) {
                                "Switched to Free tier."
                            } else {
                                "${tier.displayName} unlocked via Local Entitlement Preview."
                            }
                    }
                    is StateTransitionResult.DuplicateIgnored -> {
                        _localStatusMessage.value = "Duplicate event ignored (idempotency guard)."
                    }
                    is StateTransitionResult.StaleIgnored -> {
                        _localStatusMessage.value = result.reason
                    }
                    is StateTransitionResult.InvalidTransition -> {
                        _localStatusMessage.value = result.reason
                    }
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun simulateLocalStatus(status: SubscriptionStatus) {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                when (val result = subscriptionRepository.simulateLocalStatus(status)) {
                    is StateTransitionResult.Applied -> {
                        _localStatusMessage.value = "Simulated state: ${status.displayLabel}."
                    }
                    is StateTransitionResult.DuplicateIgnored -> {
                        _localStatusMessage.value = "State already applied."
                    }
                    is StateTransitionResult.StaleIgnored -> {
                        _localStatusMessage.value = result.reason
                    }
                    is StateTransitionResult.InvalidTransition -> {
                        _localStatusMessage.value = result.reason
                    }
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun runExpirationSweeperNow() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val result = subscriptionRepository.runExpirationSweep(nowMillis = now)
            val summary = when (result) {
                is StateTransitionResult.Applied -> "Expired ${result.newState.tier.displayName} window"
                is StateTransitionResult.DuplicateIgnored -> "Already reconciled"
                is StateTransitionResult.StaleIgnored -> "Stale window ignored"
                is StateTransitionResult.InvalidTransition -> result.reason
                null -> "Clean (all windows valid)"
            }
            guardrailQuotaRepository?.recordSweeperRun(now, summary)
            _localStatusMessage.value = "Expiration Sweeper: $summary"
        }
    }

    fun testStaleEventGuard() {
        viewModelScope.launch {
            when (val res = subscriptionRepository.simulateStaleOutOfOrderEvent()) {
                is StateTransitionResult.StaleIgnored -> {
                    _localStatusMessage.value = "Monotonic clock guard blocked stale event & logged PII-redacted entry."
                }
                else -> {
                    _localStatusMessage.value = "Guardrail test recorded in audit ledger."
                }
            }
        }
    }

    fun testDuplicateReplayGuard() {
        viewModelScope.launch {
            when (subscriptionRepository.simulateDuplicateIdempotencyReplay()) {
                is StateTransitionResult.DuplicateIgnored -> {
                    _localStatusMessage.value = "Idempotency guard blocked duplicate replay & logged audit entry."
                }
                else -> {
                    _localStatusMessage.value = "Replay test recorded in audit ledger."
                }
            }
        }
    }

    fun clearStatusMessage() {
        _localStatusMessage.value = null
        playBillingClientManager.clearStatusMessage()
    }

    private fun computeProrationQuote(
        entitlement: EntitlementState,
        selectedTier: SubscriptionTier,
        offers: List<BillingCatalogOffer>
    ): ProrationQuote? {
        if (!entitlement.hasProAccess()) return null
        if (entitlement.tier != SubscriptionTier.PRO_MONTHLY) return null
        if (selectedTier != SubscriptionTier.PRO_ANNUAL && selectedTier != SubscriptionTier.ENTERPRISE_MONTHLY) return null
        val fromOffer = offers.firstOrNull { it.tier == SubscriptionTier.PRO_MONTHLY }
        val toOffer = offers.firstOrNull { it.tier == selectedTier }
        val fromPrice = fromOffer?.priceMinor ?: SubscriptionTier.PRO_MONTHLY.defaultPrice
        val toPrice = toOffer?.priceMinor ?: selectedTier.defaultPrice
        if (fromPrice.normalizedCurrency != toPrice.normalizedCurrency) return null

        val expiresAt = entitlement.expiresAtMillis
        val now = System.currentTimeMillis()
        val remainingDays = if (expiresAt != null && expiresAt > now) {
            ((expiresAt - now) / (24L * 60L * 60L * 1000L)).toInt().coerceIn(1, 30)
        } else {
            15
        }
        return BillingFinancialMath.calculateUpgradeProration(
            fromTier = SubscriptionTier.PRO_MONTHLY,
            toTier = selectedTier,
            fromPrice = fromPrice,
            toPrice = toPrice,
            remainingDays = remainingDays,
            totalPeriodDays = SubscriptionTier.PRO_MONTHLY.billingPeriodDays
        )
    }

    companion object {
        fun factory(
            subscriptionRepository: SubscriptionRepository,
            playBillingClientManager: PlayBillingClientManager,
            guardrailQuotaRepository: GuardrailQuotaRepository? = null,
            telemetryIntegritySigner: TelemetryIntegritySigner? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SubscriptionViewModel(
                    subscriptionRepository = subscriptionRepository,
                    playBillingClientManager = playBillingClientManager,
                    guardrailQuotaRepository = guardrailQuotaRepository,
                    telemetryIntegritySigner = telemetryIntegritySigner
                ) as T
            }
        }
    }
}
