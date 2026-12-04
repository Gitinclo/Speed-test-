package com.example.data.subscription

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.example.domain.subscription.AuditVerdict
import com.example.domain.subscription.BillingCatalogOffer
import com.example.domain.subscription.BillingEvent
import com.example.domain.subscription.BillingEventType
import com.example.domain.subscription.DoubleSubscriptionCheckResult
import com.example.domain.subscription.EntitlementSource
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.MoneyMinorUnits
import com.example.domain.subscription.SubscriptionStateMachine
import com.example.domain.subscription.SubscriptionTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class BillingConnectionState(val label: String) {
    IDLE("Connecting to Google Play…"),
    CONNECTED_LIVE("Google Play Billing Ready"),
    CONNECTED_NO_PRODUCTS("Play Store Connected • Local Preview Active"),
    UNAVAILABLE("Play Billing Unavailable • Local Preview Active")
}

sealed interface BillingLaunchResult {
    data object LaunchedPlaySheet : BillingLaunchResult
    data class DoubleSubscriptionBlocked(val reason: String) : BillingLaunchResult
    data class FallbackToLocalPreview(val reason: String) : BillingLaunchResult
    data class Error(val message: String) : BillingLaunchResult
}

/**
 * Manages real Google Play Billing Library v7+ (`SUBS` + `INAPP`) connections,
 * exact integer minor-unit pricing extraction (`priceAmountMicros`), double-subscription
 * prevention, purchase acknowledgements, and offline verification heartbeat refreshes.
 */
class PlayBillingClientManager(
    context: Context,
    private val subscriptionRepository: SubscriptionRepository
) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionState = MutableStateFlow(BillingConnectionState.IDLE)
    val connectionState: StateFlow<BillingConnectionState> = _connectionState.asStateFlow()

    private val _catalogOffers = MutableStateFlow(defaultFallbackOffers())
    val catalogOffers: StateFlow<List<BillingCatalogOffer>> = _catalogOffers.asStateFlow()

    private val _lastStatusMessage = MutableStateFlow<String?>(null)
    val lastStatusMessage: StateFlow<String?> = _lastStatusMessage.asStateFlow()

    private val productDetailsByTier = mutableMapOf<SubscriptionTier, ProductDetails>()

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .build()

    fun connectAndRefresh() {
        if (billingClient.isReady) {
            scope.launch {
                queryCatalogProducts()
                restorePurchasesInternal(silent = true)
            }
            return
        }
        runCatching {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        scope.launch {
                            queryCatalogProducts()
                            restorePurchasesInternal(silent = true)
                        }
                    } else {
                        _connectionState.value = BillingConnectionState.UNAVAILABLE
                    }
                }

                override fun onBillingServiceDisconnected() {
                    _connectionState.value = BillingConnectionState.UNAVAILABLE
                }
            })
        }.onFailure {
            _connectionState.value = BillingConnectionState.UNAVAILABLE
        }
    }

    private suspend fun queryCatalogProducts() {
        val subsProducts = listOf(
            SubscriptionTier.PRO_MONTHLY,
            SubscriptionTier.PRO_ANNUAL
        ).mapNotNull { tier ->
            tier.productId?.let { id ->
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(id)
                    .setProductType(BillingClient.ProductType.SUBS)
                    .build()
            }
        }
        val inAppProducts = listOf(SubscriptionTier.LIFETIME_PASS).mapNotNull { tier ->
            tier.productId?.let { id ->
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(id)
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
            }
        }

        val foundDetails = mutableMapOf<SubscriptionTier, ProductDetails>()

        if (subsProducts.isNotEmpty()) {
            val params = QueryProductDetailsParams.newBuilder()
                .setProductList(subsProducts)
                .build()
            val result = billingClient.queryProductDetails(params)
            if (result.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                result.productDetailsList.orEmpty().forEach { details ->
                    SubscriptionTier.fromProductId(details.productId)?.let { tier ->
                        foundDetails[tier] = details
                    }
                }
            }
        }

        if (inAppProducts.isNotEmpty()) {
            val params = QueryProductDetailsParams.newBuilder()
                .setProductList(inAppProducts)
                .build()
            val result = billingClient.queryProductDetails(params)
            if (result.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                result.productDetailsList.orEmpty().forEach { details ->
                    SubscriptionTier.fromProductId(details.productId)?.let { tier ->
                        foundDetails[tier] = details
                    }
                }
            }
        }

        synchronized(productDetailsByTier) {
            productDetailsByTier.clear()
            productDetailsByTier.putAll(foundDetails)
        }

        val mergedOffers = SubscriptionTier.paidTiers.map { tier ->
            val details = foundDetails[tier]
            if (details == null) {
                BillingCatalogOffer(tier = tier)
            } else if (tier.isOneTime) {
                val offer = details.oneTimePurchaseOfferDetails
                val price = offer?.formattedPrice ?: tier.fallbackPriceLabel
                val minor = if (offer != null && offer.priceAmountMicros > 0L) {
                    MoneyMinorUnits.fromMicros(offer.priceAmountMicros, offer.priceCurrencyCode)
                } else {
                    tier.defaultPrice
                }
                BillingCatalogOffer(
                    tier = tier,
                    formattedPrice = price,
                    priceMinor = minor,
                    isLivePlayPrice = true,
                    offerToken = null,
                    hasPlayProductDetails = true
                )
            } else {
                val subOffer = details.subscriptionOfferDetails?.firstOrNull()
                val lastPhase = subOffer?.pricingPhases?.pricingPhaseList?.lastOrNull()
                val phasePrice = lastPhase?.formattedPrice ?: tier.fallbackPriceLabel
                val minor = if (lastPhase != null && lastPhase.priceAmountMicros > 0L) {
                    MoneyMinorUnits.fromMicros(lastPhase.priceAmountMicros, lastPhase.priceCurrencyCode)
                } else {
                    tier.defaultPrice
                }
                BillingCatalogOffer(
                    tier = tier,
                    formattedPrice = phasePrice,
                    priceMinor = minor,
                    isLivePlayPrice = true,
                    offerToken = subOffer?.offerToken,
                    hasPlayProductDetails = subOffer != null
                )
            }
        }

        _catalogOffers.value = mergedOffers
        _connectionState.value = if (foundDetails.isNotEmpty()) {
            BillingConnectionState.CONNECTED_LIVE
        } else {
            BillingConnectionState.CONNECTED_NO_PRODUCTS
        }
    }

    fun launchPurchaseFlow(
        activity: Activity,
        tier: SubscriptionTier,
        currentEntitlement: EntitlementState? = null
    ): BillingLaunchResult {
        if (!tier.isPaidTier) {
            return BillingLaunchResult.Error("Select a paid plan to subscribe.")
        }

        // Guardrail 3.3: Prevent duplicate subscription purchases on already-active tier or Lifetime Pass
        if (currentEntitlement != null) {
            when (val guard = SubscriptionStateMachine.checkDoubleSubscription(currentEntitlement, tier)) {
                is DoubleSubscriptionCheckResult.Blocked -> {
                    scope.launch {
                        subscriptionRepository.recordGuardrailAuditEvent(
                            verdict = AuditVerdict.DOUBLE_SUB_BLOCKED,
                            eventType = "CHECKOUT_DOUBLE_SUB_GUARD",
                            note = guard.reason,
                            tier = tier
                        )
                    }
                    return BillingLaunchResult.DoubleSubscriptionBlocked(guard.reason)
                }
                is DoubleSubscriptionCheckResult.Allowed -> Unit
            }
        }

        val details = synchronized(productDetailsByTier) { productDetailsByTier[tier] }
        if (!billingClient.isReady || details == null) {
            return BillingLaunchResult.FallbackToLocalPreview(
                "Google Play SKUs are not published for this build; activate via Local Entitlement Preview."
            )
        }

        val productParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)

        if (!tier.isOneTime) {
            val offerToken = details.subscriptionOfferDetails?.firstOrNull()?.offerToken
                ?: return BillingLaunchResult.FallbackToLocalPreview("Subscription offer token unavailable.")
            productParamsBuilder.setOfferToken(offerToken)
        }

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParamsBuilder.build()))
            .build()

        val result = billingClient.launchBillingFlow(activity, flowParams)
        return if (result.responseCode == BillingClient.BillingResponseCode.OK) {
            BillingLaunchResult.LaunchedPlaySheet
        } else {
            BillingLaunchResult.Error("Google Play Billing returned: ${result.debugMessage.ifBlank { "code ${result.responseCode}" }}")
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (!purchases.isNullOrEmpty()) {
                    scope.launch {
                        purchases.forEach { processPurchase(it) }
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _lastStatusMessage.value = "Purchase canceled."
            }
            else -> {
                _lastStatusMessage.value = "Billing error (${billingResult.responseCode})."
            }
        }
    }

    suspend fun restorePurchases(): String {
        if (!billingClient.isReady) {
            val current = subscriptionRepository.getCurrentEntitlement()
            return if (current.hasProAccess()) {
                subscriptionRepository.refreshOfflineVerification()
                "Active ${current.tier.displayName} entitlement verified (${current.source.displayLabel})."
            } else {
                "Google Play Billing unavailable on this device. No purchases found."
            }
        }
        return restorePurchasesInternal(silent = false)
    }

    private suspend fun restorePurchasesInternal(silent: Boolean): String {
        val subsResult = billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        )
        val inAppResult = billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        )
        val allPurchases = buildList {
            if (subsResult.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                addAll(subsResult.purchasesList)
            }
            if (inAppResult.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                addAll(inAppResult.purchasesList)
            }
        }

        var restoredCount = 0
        allPurchases.forEach { purchase ->
            if (processPurchase(purchase)) {
                restoredCount++
            }
        }

        val message = if (restoredCount > 0) {
            subscriptionRepository.refreshOfflineVerification()
            "Restored $restoredCount PulseNet Pro purchase(s) from Google Play."
        } else {
            val current = subscriptionRepository.getCurrentEntitlement()
            if (current.hasProAccess() && current.source == EntitlementSource.LOCAL_PREVIEW) {
                subscriptionRepository.refreshOfflineVerification()
                "No Play Store purchases found. Local Preview (${current.tier.displayName}) remains active."
            } else {
                "No active Google Play purchases found for this account."
            }
        }
        if (!silent) {
            _lastStatusMessage.value = message
        }
        return message
    }

    private suspend fun processPurchase(purchase: Purchase): Boolean {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) {
            return false
        }
        val matchedTier = purchase.products
            .mapNotNull { SubscriptionTier.fromProductId(it) }
            .firstOrNull() ?: return false

        if (!purchase.isAcknowledged) {
            val ackParams = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            val ackResult = billingClient.acknowledgePurchase(ackParams)
            if (ackResult.responseCode != BillingClient.BillingResponseCode.OK) {
                return false
            }
        }

        val offerPrice = _catalogOffers.value.firstOrNull { it.tier == matchedTier }?.priceMinor
            ?: matchedTier.defaultPrice

        val event = BillingEvent(
            idempotencyKey = "play:${purchase.purchaseToken}:${purchase.purchaseState}:${matchedTier.name}",
            type = BillingEventType.PURCHASE_ACTIVATED,
            tier = matchedTier,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = purchase.purchaseTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
            expiresAtMillis = null,
            purchaseToken = purchase.purchaseToken,
            amountMinor = offerPrice.amountMinor,
            currencyCode = offerPrice.normalizedCurrency,
            note = "Verified Google Play Billing purchase"
        )
        subscriptionRepository.applyBillingEvent(event)
        subscriptionRepository.refreshOfflineVerification()
        _lastStatusMessage.value = "${matchedTier.displayName} activated via Google Play."
        return true
    }

    fun clearStatusMessage() {
        _lastStatusMessage.value = null
    }

    companion object {
        fun defaultFallbackOffers(): List<BillingCatalogOffer> =
            SubscriptionTier.paidTiers.map { BillingCatalogOffer(tier = it) }
    }
}
