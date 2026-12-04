package com.example.domain.subscription

/**
 * Subscription plan tiers offered by PulseNet.
 * Core speed testing, bufferbloat grading, and LAN/WAN gateway checks remain permanently free.
 */
enum class SubscriptionTier(
    val productId: String?,
    val displayName: String,
    val shortBadge: String,
    val fallbackPriceLabel: String,
    val billingCadenceLabel: String,
    val highlightBadge: String?,
    val isOneTime: Boolean
) {
    FREE(
        productId = null,
        displayName = "Free",
        shortBadge = "FREE",
        fallbackPriceLabel = "$0",
        billingCadenceLabel = "Forever free core",
        highlightBadge = null,
        isOneTime = false
    ),
    PRO_MONTHLY(
        productId = "pulsenet_pro_monthly",
        displayName = "Pro Monthly",
        shortBadge = "PRO",
        fallbackPriceLabel = "$3.99",
        billingCadenceLabel = "per month • cancel anytime",
        highlightBadge = null,
        isOneTime = false
    ),
    PRO_ANNUAL(
        productId = "pulsenet_pro_annual",
        displayName = "Pro Annual",
        shortBadge = "PRO",
        fallbackPriceLabel = "$29.99",
        billingCadenceLabel = "per year ($2.50/mo)",
        highlightBadge = "BEST VALUE • SAVE 37%",
        isOneTime = false
    ),
    LIFETIME_PASS(
        productId = "pulsenet_lifetime_pass",
        displayName = "Lifetime Pass",
        shortBadge = "LIFETIME",
        fallbackPriceLabel = "$59.99",
        billingCadenceLabel = "one-time purchase • no renewal",
        highlightBadge = "ONE-TIME UNLOCK",
        isOneTime = true
    );

    val isPaidTier: Boolean
        get() = this != FREE

    companion object {
        val paidTiers: List<SubscriptionTier> = listOf(PRO_ANNUAL, PRO_MONTHLY, LIFETIME_PASS)

        fun fromProductId(productId: String?): SubscriptionTier? =
            entries.firstOrNull { it.productId != null && it.productId == productId }
    }
}

/**
 * Deterministic subscription lifecycle state machine states.
 */
enum class SubscriptionStatus(
    val displayLabel: String,
    val grantsProEntitlement: Boolean
) {
    FREE("Free Tier", false),
    ACTIVE("Active", true),
    GRACE_PERIOD("Grace Period", true),
    PAST_DUE("Past Due", false),
    CANCELED("Canceled (Access Active)", true),
    EXPIRED("Expired", false)
}

enum class EntitlementSource(val displayLabel: String) {
    NONE("Standard Free"),
    GOOGLE_PLAY("Google Play Billing"),
    LOCAL_PREVIEW("Local Entitlement Preview")
}

/**
 * Capabilities gated behind PulseNet Pro.
 */
enum class ProFeature(val displayName: String) {
    SCHEDULED_MONITORING("Scheduled Background Monitoring"),
    UNLIMITED_HISTORY("Unlimited Test History"),
    CSV_EXPORT("CSV Data Export"),
    PDF_EVIDENCE_REPORT("ISP Proof PDF Reports"),
    SLA_ALERTS("ISP SLA Speed-Drop Alerts"),
    DEEP_DIAGNOSTICS_DUAL_STACK("IPv4/IPv6 Dual-Stack & CGNAT Probe"),
    DEEP_DIAGNOSTICS_MULTI_REGION("Multi-Region Path Latency Matrix")
}

/**
 * Current persisted subscription entitlement snapshot.
 */
data class EntitlementState(
    val tier: SubscriptionTier = SubscriptionTier.FREE,
    val status: SubscriptionStatus = SubscriptionStatus.FREE,
    val source: EntitlementSource = EntitlementSource.NONE,
    val expiresAtMillis: Long? = null,
    val lastEventIdempotencyKey: String? = null,
    val lastUpdatedMillis: Long = 0L
) {
    fun hasProAccess(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!tier.isPaidTier) return false
        return when (status) {
            SubscriptionStatus.ACTIVE -> true
            SubscriptionStatus.GRACE_PERIOD -> true
            SubscriptionStatus.CANCELED -> {
                if (tier.isOneTime) true
                else expiresAtMillis == null || expiresAtMillis > nowMillis
            }
            SubscriptionStatus.FREE,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.EXPIRED -> false
        }
    }

    fun canUse(feature: ProFeature, nowMillis: Long = System.currentTimeMillis()): Boolean =
        hasProAccess(nowMillis)

    val needsBillingAttention: Boolean
        get() = status == SubscriptionStatus.GRACE_PERIOD || status == SubscriptionStatus.PAST_DUE

    companion object {
        const val FREE_HISTORY_VISIBLE_LIMIT = 10
    }
}

/**
 * Catalog offer combining static fallback copy with live localized Google Play pricing when available.
 */
data class BillingCatalogOffer(
    val tier: SubscriptionTier,
    val formattedPrice: String = tier.fallbackPriceLabel,
    val isLivePlayPrice: Boolean = false,
    val offerToken: String? = null,
    val hasPlayProductDetails: Boolean = false
)

enum class BillingEventType {
    PURCHASE_ACTIVATED,
    RENEWED,
    ENTERED_GRACE_PERIOD,
    ENTERED_PAST_DUE,
    CANCELED_END_OF_PERIOD,
    EXPIRED,
    REVOKED_TO_FREE
}

data class BillingEvent(
    val idempotencyKey: String,
    val type: BillingEventType,
    val tier: SubscriptionTier,
    val source: EntitlementSource,
    val occurredAtMillis: Long = System.currentTimeMillis(),
    val expiresAtMillis: Long? = null,
    val purchaseToken: String? = null
)

sealed interface StateTransitionResult {
    data class Applied(val newState: EntitlementState) : StateTransitionResult
    data class DuplicateIgnored(val currentState: EntitlementState, val idempotencyKey: String) : StateTransitionResult
    data class InvalidTransition(
        val currentState: EntitlementState,
        val event: BillingEvent,
        val reason: String
    ) : StateTransitionResult
}

/**
 * Pure, deterministic subscription state machine enforcing valid lifecycle transitions
 * and idempotent event handling so duplicate callbacks or retries never double-grant or wrongly revoke access.
 */
object SubscriptionStateMachine {

    private val allowedTransitions: Map<SubscriptionStatus, Set<SubscriptionStatus>> = mapOf(
        SubscriptionStatus.FREE to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.ACTIVE to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.GRACE_PERIOD,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.CANCELED,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.GRACE_PERIOD to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.CANCELED,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.PAST_DUE to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.CANCELED to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.EXPIRED to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.FREE
        )
    )

    fun applyEvent(
        currentState: EntitlementState,
        processedIdempotencyKeys: Set<String>,
        event: BillingEvent
    ): StateTransitionResult {
        val cleanKey = event.idempotencyKey.trim()
        if (cleanKey.isBlank()) {
            return StateTransitionResult.InvalidTransition(
                currentState = currentState,
                event = event,
                reason = "Idempotency key cannot be blank"
            )
        }
        if (cleanKey in processedIdempotencyKeys) {
            return StateTransitionResult.DuplicateIgnored(
                currentState = currentState,
                idempotencyKey = cleanKey
            )
        }

        val targetStatus = when (event.type) {
            BillingEventType.PURCHASE_ACTIVATED,
            BillingEventType.RENEWED -> SubscriptionStatus.ACTIVE
            BillingEventType.ENTERED_GRACE_PERIOD -> SubscriptionStatus.GRACE_PERIOD
            BillingEventType.ENTERED_PAST_DUE -> SubscriptionStatus.PAST_DUE
            BillingEventType.CANCELED_END_OF_PERIOD -> SubscriptionStatus.CANCELED
            BillingEventType.EXPIRED -> SubscriptionStatus.EXPIRED
            BillingEventType.REVOKED_TO_FREE -> SubscriptionStatus.FREE
        }

        if (targetStatus == SubscriptionStatus.ACTIVE && !event.tier.isPaidTier) {
            return StateTransitionResult.InvalidTransition(
                currentState = currentState,
                event = event,
                reason = "Cannot activate a non-paid tier"
            )
        }

        val effectiveTier = when (targetStatus) {
            SubscriptionStatus.FREE -> SubscriptionTier.FREE
            SubscriptionStatus.ACTIVE -> event.tier
            else -> if (currentState.tier.isPaidTier) currentState.tier else event.tier
        }

        if (effectiveTier.isOneTime && (
                targetStatus == SubscriptionStatus.GRACE_PERIOD ||
                    targetStatus == SubscriptionStatus.PAST_DUE ||
                    targetStatus == SubscriptionStatus.EXPIRED
                )
        ) {
            return StateTransitionResult.InvalidTransition(
                currentState = currentState,
                event = event,
                reason = "One-time Lifetime Pass cannot enter recurring billing status ${targetStatus.name}"
            )
        }

        val allowedTargets = allowedTransitions[currentState.status].orEmpty()
        if (targetStatus !in allowedTargets) {
            return StateTransitionResult.InvalidTransition(
                currentState = currentState,
                event = event,
                reason = "Invalid subscription transition: ${currentState.status.name} -> ${targetStatus.name}"
            )
        }

        val nextState = EntitlementState(
            tier = effectiveTier,
            status = targetStatus,
            source = if (targetStatus == SubscriptionStatus.FREE) EntitlementSource.NONE else event.source,
            expiresAtMillis = when {
                targetStatus == SubscriptionStatus.FREE -> null
                effectiveTier.isOneTime -> null
                else -> event.expiresAtMillis ?: currentState.expiresAtMillis
            },
            lastEventIdempotencyKey = cleanKey,
            lastUpdatedMillis = event.occurredAtMillis
        )
        return StateTransitionResult.Applied(nextState)
    }
}
