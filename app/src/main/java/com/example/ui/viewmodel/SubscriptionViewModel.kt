package com.example.ui.viewmodel

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.subscription.BillingConnectionState
import com.example.data.subscription.BillingLaunchResult
import com.example.data.subscription.PlayBillingClientManager
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.subscription.BillingCatalogOffer
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.StateTransitionResult
import com.example.domain.subscription.SubscriptionStatus
import com.example.domain.subscription.SubscriptionTier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SubscriptionUiState(
    val entitlement: EntitlementState = EntitlementState(),
    val selectedTier: SubscriptionTier = SubscriptionTier.PRO_ANNUAL,
    val offers: List<BillingCatalogOffer> = PlayBillingClientManager.defaultFallbackOffers(),
    val billingState: BillingConnectionState = BillingConnectionState.IDLE,
    val statusMessage: String? = null,
    val isProcessing: Boolean = false
)

class SubscriptionViewModel(
    private val subscriptionRepository: SubscriptionRepository,
    private val playBillingClientManager: PlayBillingClientManager
) : ViewModel() {

    private val _selectedTier = MutableStateFlow(SubscriptionTier.PRO_ANNUAL)
    private val _localStatusMessage = MutableStateFlow<String?>(null)
    private val _isProcessing = MutableStateFlow(false)

    val uiState: StateFlow<SubscriptionUiState> = combine(
        subscriptionRepository.entitlementFlow,
        _selectedTier,
        playBillingClientManager.catalogOffers,
        playBillingClientManager.connectionState,
        combine(_localStatusMessage, playBillingClientManager.lastStatusMessage, _isProcessing) { localMsg, playMsg, busy ->
            Triple(localMsg ?: playMsg, busy, Unit)
        }
    ) { entitlement, selectedTier, offers, billingState, meta ->
        SubscriptionUiState(
            entitlement = entitlement,
            selectedTier = selectedTier,
            offers = offers,
            billingState = billingState,
            statusMessage = meta.first,
            isProcessing = meta.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SubscriptionUiState()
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
        if (activity == null) {
            activateLocalPreview(tier)
            return
        }
        when (val result = playBillingClientManager.launchPurchaseFlow(activity, tier)) {
            is BillingLaunchResult.LaunchedPlaySheet -> {
                _localStatusMessage.value = "Opening Google Play checkout for ${tier.displayName}…"
            }
            is BillingLaunchResult.FallbackToLocalPreview -> {
                // Play Store SKUs not provisioned for this test/emulator build — seamlessly activate Local Preview
                activateLocalPreview(tier, prefixNote = "Local Preview activated (${tier.displayName})")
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
                        _localStatusMessage.value = "Entitlement already active."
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
                    is StateTransitionResult.InvalidTransition -> {
                        _localStatusMessage.value = result.reason
                    }
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun clearStatusMessage() {
        _localStatusMessage.value = null
        playBillingClientManager.clearStatusMessage()
    }

    companion object {
        fun factory(
            subscriptionRepository: SubscriptionRepository,
            playBillingClientManager: PlayBillingClientManager
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SubscriptionViewModel(
                    subscriptionRepository = subscriptionRepository,
                    playBillingClientManager = playBillingClientManager
                ) as T
            }
        }
    }
}
