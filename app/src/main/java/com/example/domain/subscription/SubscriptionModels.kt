package com.example.domain.subscription

import java.util.UUID

/**
 * Subscription plan tiers offered by PulseNet.
 * Core speed testing, bufferbloat grading, and LAN/WAN gateway checks remain permanently free.
 */
enum class SubscriptionTier(
    val productId: String?,
    val displayName: String,
    val shortBadge: String,
    val fallbackPriceLabel: String,
    val defaultPriceMinor: Long,
    val defaultCurrencyCode: String,
    val billingPeriodDays: Int,
    val billingCadenceLabel: String,
    val highlightBadge: String?,
    val isOneTime: Boolean
) {
    FREE(
        productId = null,
        displayName = "Free",
        shortBadge = "FREE",
        fallbackPriceLabel = "$0",
        defaultPriceMinor = 0L,
        defaultCurrencyCode = MoneyMinorUnits.DEFAULT_CURRENCY,
        billingPeriodDays = 0,
        billingCadenceLabel = "Forever free core",
        highlightBadge = null,
        isOneTime = false
    ),
    PRO_MONTHLY(
        productId = "pulsenet_pro_monthly",
        displayName = "Pro Monthly",
        shortBadge = "PRO",
        fallbackPriceLabel = "$3.99",
        defaultPriceMinor = 399L,
        defaultCurrencyCode = MoneyMinorUnits.DEFAULT_CURRENCY,
        billingPeriodDays = 30,
        billingCadenceLabel = "per month • cancel anytime",
        highlightBadge = null,
        isOneTime = false
    ),
    PRO_ANNUAL(
        productId = "pulsenet_pro_annual",
        displayName = "Pro Annual",
        shortBadge = "PRO",
        fallbackPriceLabel = "$29.99",
        defaultPriceMinor = 2999L,
        defaultCurrencyCode = MoneyMinorUnits.DEFAULT_CURRENCY,
        billingPeriodDays = 365,
        billingCadenceLabel = "per year ($2.50/mo)",
        highlightBadge = "BEST VALUE • SAVE 37%",
        isOneTime = false
    ),
    LIFETIME_PASS(
        productId = "pulsenet_lifetime_pass",
        displayName = "Lifetime Pass",
        shortBadge = "LIFETIME",
        fallbackPriceLabel = "$59.99",
        defaultPriceMinor = 5999L,
        defaultCurrencyCode = MoneyMinorUnits.DEFAULT_CURRENCY,
        billingPeriodDays = 0,
        billingCadenceLabel = "one-time purchase • no renewal",
        highlightBadge = "ONE-TIME UNLOCK",
        isOneTime = true
    );

    val isPaidTier: Boolean
        get() = this != FREE

    val defaultPrice: MoneyMinorUnits
        get() = MoneyMinorUnits(defaultPriceMinor, defaultCurrencyCode)

    companion object {
        val paidTiers: List<SubscriptionTier> = listOf(PRO_ANNUAL, PRO_MONTHLY, LIFETIME_PASS)

        fun fromProductId(productId: String?): SubscriptionTier? =
            entries.firstOrNull { it.productId != null && it.productId == productId }
    }
}

/**
 * Deterministic 9-state subscription lifecycle state machine:
 * NONE (FREE), TRIALING, ACTIVE, GRACE_PERIOD, ON_HOLD (PAST_DUE), PAUSED, CANCELED, EXPIRED, REVOKED.
 */
enum class SubscriptionStatus(
    val canonicalName: String,
    val displayLabel: String,
    val grantsProEntitlement: Boolean
) {
    FREE("NONE", "Free (None)", false),
    TRIALING("TRIALING", "Trialing", true),
    ACTIVE("ACTIVE", "Active", true),
    GRACE_PERIOD("GRACE_PERIOD", "Grace Period", true),
    PAST_DUE("ON_HOLD", "On Hold (Past Due)", false),
    PAUSED("PAUSED", "Paused", false),
    CANCELED("CANCELED", "Canceled (Access Active)", true),
    EXPIRED("EXPIRED", "Expired", false),
    REVOKED("REVOKED", "Revoked", false);

    companion object {
        val NONE: SubscriptionStatus = FREE
        val ON_HOLD: SubscriptionStatus = PAST_DUE

        fun fromWireName(raw: String?): SubscriptionStatus {
            val clean = raw?.trim()?.uppercase().orEmpty()
            return when (clean) {
                "NONE", "FREE", "" -> FREE
                "ON_HOLD", "PAST_DUE" -> PAST_DUE
                else -> entries.firstOrNull { it.name == clean || it.canonicalName == clean } ?: FREE
            }
        }
    }
}

enum class EntitlementSource(val displayLabel: String) {
    NONE("Standard Free"),
    GOOGLE_PLAY("Google Play Billing"),
    LOCAL_PREVIEW("Local Entitlement Preview"),
    EXPIRATION_SWEEPER("Expiration Sweeper")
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
 * Current persisted subscription entitlement snapshot including plan versioning,
 * monotonic event clock, and bounded 72-hour offline grace window tracking.
 */
data class EntitlementState(
    val tier: SubscriptionTier = SubscriptionTier.FREE,
    val status: SubscriptionStatus = SubscriptionStatus.FREE,
    val source: EntitlementSource = EntitlementSource.NONE,
    val expiresAtMillis: Long? = null,
    val lastEventIdempotencyKey: String? = null,
    val lastUpdatedMillis: Long = 0L,
    val planVersion: String = DEFAULT_PLAN_VERSION,
    val lastVerifiedAtMillis: Long = 0L,
    val offlineGraceHours: Int = DEFAULT_OFFLINE_GRACE_HOURS,
    val revocationReason: String? = null
) {
    fun isOfflineGraceExpired(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!tier.isPaidTier || tier.isOneTime) return false
        if (lastVerifiedAtMillis <= 0L) return false
        val windowMillis = offlineGraceHours.coerceAtLeast(1) * ONE_HOUR_MILLIS
        return (nowMillis - lastVerifiedAtMillis) > windowMillis
    }

    fun offlineGraceRemainingMillis(nowMillis: Long = System.currentTimeMillis()): Long? {
        if (!tier.isPaidTier || tier.isOneTime || lastVerifiedAtMillis <= 0L) return null
        val windowMillis = offlineGraceHours.coerceAtLeast(1) * ONE_HOUR_MILLIS
        val elapsed = (nowMillis - lastVerifiedAtMillis).coerceAtLeast(0L)
        return (windowMillis - elapsed).coerceAtLeast(0L)
    }

    fun hasProAccess(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!tier.isPaidTier) return false
        if (isOfflineGraceExpired(nowMillis)) return false
        return when (status) {
            SubscriptionStatus.ACTIVE -> true
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.GRACE_PERIOD -> {
                expiresAtMillis == null || expiresAtMillis > nowMillis
            }
            SubscriptionStatus.CANCELED -> {
                if (tier.isOneTime) true
                else expiresAtMillis == null || expiresAtMillis > nowMillis
            }
            SubscriptionStatus.FREE,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.PAUSED,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.REVOKED -> false
        }
    }

    fun canUse(feature: ProFeature, nowMillis: Long = System.currentTimeMillis()): Boolean =
        hasProAccess(nowMillis)

    val needsBillingAttention: Boolean
        get() = status == SubscriptionStatus.GRACE_PERIOD ||
            status == SubscriptionStatus.PAST_DUE ||
            status == SubscriptionStatus.REVOKED

    companion object {
        const val FREE_HISTORY_VISIBLE_LIMIT = 10
        const val DEFAULT_PLAN_VERSION = "plan_v1"
        const val DEFAULT_OFFLINE_GRACE_HOURS = 72
        private const val ONE_HOUR_MILLIS = 60L * 60L * 1000L
    }
}

/**
 * Catalog offer combining static fallback minor-unit pricing with live localized Google Play pricing.
 */
data class BillingCatalogOffer(
    val tier: SubscriptionTier,
    val formattedPrice: String = tier.fallbackPriceLabel,
    val priceMinor: MoneyMinorUnits = tier.defaultPrice,
    val isLivePlayPrice: Boolean = false,
    val offerToken: String? = null,
    val hasPlayProductDetails: Boolean = false,
    val planVersion: String = EntitlementState.DEFAULT_PLAN_VERSION
)

enum class BillingEventType {
    TRIAL_STARTED,
    PURCHASE_ACTIVATED,
    RENEWED,
    ENTERED_GRACE_PERIOD,
    ENTERED_PAST_DUE,
    PAUSED_BY_USER,
    RESUMED_FROM_PAUSE,
    CANCELED_END_OF_PERIOD,
    EXPIRED,
    REVOKED_REFUND,
    REVOKED_TO_FREE
}

data class BillingEvent(
    val idempotencyKey: String,
    val type: BillingEventType,
    val tier: SubscriptionTier,
    val source: EntitlementSource,
    val occurredAtMillis: Long = System.currentTimeMillis(),
    val expiresAtMillis: Long? = null,
    val purchaseToken: String? = null,
    val correlationId: String = "corr_${UUID.randomUUID().toString().take(8)}",
    val amountMinor: Long = tier.defaultPriceMinor,
    val taxMinor: Long = 0L,
    val currencyCode: String = tier.defaultCurrencyCode,
    val planVersion: String = EntitlementState.DEFAULT_PLAN_VERSION,
    val note: String? = null
)

sealed interface StateTransitionResult {
    data class Applied(val newState: EntitlementState) : StateTransitionResult
    data class DuplicateIgnored(val currentState: EntitlementState, val idempotencyKey: String) : StateTransitionResult
    data class StaleIgnored(
        val currentState: EntitlementState,
        val event: BillingEvent,
        val reason: String
    ) : StateTransitionResult
    data class InvalidTransition(
        val currentState: EntitlementState,
        val event: BillingEvent,
        val reason: String
    ) : StateTransitionResult
}

sealed interface DoubleSubscriptionCheckResult {
    data object Allowed : DoubleSubscriptionCheckResult
    data class Blocked(val reason: String) : DoubleSubscriptionCheckResult
}

/**
 * Pure, deterministic 9-state subscription finite state machine enforcing:
 * - Explicit allowed transitions (rejecting invalid jumps)
 * - Idempotency key deduplication (exact-once application)
 * - Monotonic event ordering (rejecting out-of-order delayed events)
 * - Immediate revocation override on refunds/chargebacks
 * - Double-subscription prevention and expiration reconciliation
 */
object SubscriptionStateMachine {

    private val allowedTransitions: Map<SubscriptionStatus, Set<SubscriptionStatus>> = mapOf(
        SubscriptionStatus.FREE to setOf(
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.TRIALING to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.GRACE_PERIOD,
            SubscriptionStatus.CANCELED,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.REVOKED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.ACTIVE to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.GRACE_PERIOD,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.PAUSED,
            SubscriptionStatus.CANCELED,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.REVOKED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.GRACE_PERIOD to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.CANCELED,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.REVOKED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.PAST_DUE to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.REVOKED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.PAUSED to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.CANCELED,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.REVOKED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.CANCELED to setOf(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.REVOKED,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.EXPIRED to setOf(
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.FREE
        ),
        SubscriptionStatus.REVOKED to setOf(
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

        val isRevocationOverride = event.type == BillingEventType.REVOKED_REFUND ||
            event.type == BillingEventType.REVOKED_TO_FREE

        // Guardrail 2.2: Monotonic event ordering rejects stale out-of-order callbacks
        if (!isRevocationOverride &&
            currentState.lastUpdatedMillis > 0L &&
            event.occurredAtMillis < currentState.lastUpdatedMillis
        ) {
            return StateTransitionResult.StaleIgnored(
                currentState = currentState,
                event = event,
                reason = "Stale event rejected (${event.occurredAtMillis} < ${currentState.lastUpdatedMillis})"
            )
        }

        val targetStatus = when (event.type) {
            BillingEventType.TRIAL_STARTED -> SubscriptionStatus.TRIALING
            BillingEventType.PURCHASE_ACTIVATED,
            BillingEventType.RENEWED,
            BillingEventType.RESUMED_FROM_PAUSE -> SubscriptionStatus.ACTIVE
            BillingEventType.ENTERED_GRACE_PERIOD -> SubscriptionStatus.GRACE_PERIOD
            BillingEventType.ENTERED_PAST_DUE -> SubscriptionStatus.PAST_DUE
            BillingEventType.PAUSED_BY_USER -> SubscriptionStatus.PAUSED
            BillingEventType.CANCELED_END_OF_PERIOD -> SubscriptionStatus.CANCELED
            BillingEventType.EXPIRED -> SubscriptionStatus.EXPIRED
            BillingEventType.REVOKED_REFUND -> SubscriptionStatus.REVOKED
            BillingEventType.REVOKED_TO_FREE -> SubscriptionStatus.FREE
        }

        if ((targetStatus == SubscriptionStatus.ACTIVE || targetStatus == SubscriptionStatus.TRIALING) &&
            !event.tier.isPaidTier
        ) {
            return StateTransitionResult.InvalidTransition(
                currentState = currentState,
                event = event,
                reason = "Cannot activate a non-paid tier"
            )
        }

        val effectiveTier = when (targetStatus) {
            SubscriptionStatus.FREE -> SubscriptionTier.FREE
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.ACTIVE -> event.tier
            else -> if (currentState.tier.isPaidTier) currentState.tier else event.tier
        }

        if (effectiveTier.isOneTime && (
                targetStatus == SubscriptionStatus.TRIALING ||
                    targetStatus == SubscriptionStatus.GRACE_PERIOD ||
                    targetStatus == SubscriptionStatus.PAST_DUE ||
                    targetStatus == SubscriptionStatus.PAUSED ||
                    targetStatus == SubscriptionStatus.EXPIRED
                )
        ) {
            return StateTransitionResult.InvalidTransition(
                currentState = currentState,
                event = event,
                reason = "One-time Lifetime Pass cannot enter recurring billing status ${targetStatus.canonicalName}"
            )
        }

        val allowedTargets = allowedTransitions[currentState.status].orEmpty()
        if (targetStatus !in allowedTargets) {
            return StateTransitionResult.InvalidTransition(
                currentState = currentState,
                event = event,
                reason = "Invalid subscription transition: ${currentState.status.canonicalName} -> ${targetStatus.canonicalName}"
            )
        }

        val nextVerifiedAt = when (targetStatus) {
            SubscriptionStatus.FREE,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.REVOKED -> 0L
            else -> maxOf(currentState.lastVerifiedAtMillis, event.occurredAtMillis)
        }

        val nextState = EntitlementState(
            tier = effectiveTier,
            status = targetStatus,
            source = if (targetStatus == SubscriptionStatus.FREE) EntitlementSource.NONE else event.source,
            expiresAtMillis = when {
                targetStatus == SubscriptionStatus.FREE || targetStatus == SubscriptionStatus.REVOKED -> null
                effectiveTier.isOneTime -> null
                else -> event.expiresAtMillis ?: currentState.expiresAtMillis
            },
            lastEventIdempotencyKey = cleanKey,
            lastUpdatedMillis = maxOf(currentState.lastUpdatedMillis, event.occurredAtMillis),
            planVersion = event.planVersion.ifBlank { currentState.planVersion },
            lastVerifiedAtMillis = nextVerifiedAt,
            offlineGraceHours = currentState.offlineGraceHours,
            revocationReason = if (targetStatus == SubscriptionStatus.REVOKED) {
                event.note ?: "Refund or billing revocation"
            } else {
                null
            }
        )
        return StateTransitionResult.Applied(nextState)
    }

    /**
     * Guardrail 3.3: Prevents duplicate active purchases of the same tier or redundant recurring
     * subscriptions when the user already owns a Lifetime Pass.
     */
    fun checkDoubleSubscription(
        currentState: EntitlementState,
        requestedTier: SubscriptionTier,
        nowMillis: Long = System.currentTimeMillis()
    ): DoubleSubscriptionCheckResult {
        if (!requestedTier.isPaidTier) {
            return DoubleSubscriptionCheckResult.Blocked("Select a paid plan to subscribe.")
        }
        if (currentState.hasProAccess(nowMillis)) {
            if (currentState.tier == SubscriptionTier.LIFETIME_PASS) {
                return DoubleSubscriptionCheckResult.Blocked(
                    "Lifetime Pass is already active on this device—no additional purchase needed."
                )
            }
            if (currentState.tier == requestedTier &&
                (currentState.status == SubscriptionStatus.ACTIVE || currentState.status == SubscriptionStatus.TRIALING)
            ) {
                return DoubleSubscriptionCheckResult.Blocked(
                    "${requestedTier.displayName} is already active (double-subscription blocked)."
                )
            }
        }
        return DoubleSubscriptionCheckResult.Allowed
    }

    /**
     * Guardrail 2.5: Evaluates whether a time-bounded status (`TRIALING`, `GRACE_PERIOD`, `CANCELED`)
     * has crossed its expiration boundary and requires an automated `EXPIRED` reconciliation event.
     */
    fun evaluateExpirationSweep(
        currentState: EntitlementState,
        nowMillis: Long = System.currentTimeMillis()
    ): BillingEvent? {
        if (!currentState.tier.isPaidTier || currentState.tier.isOneTime) return null
        val expiresAt = currentState.expiresAtMillis ?: return null
        val expirable = currentState.status == SubscriptionStatus.TRIALING ||
            currentState.status == SubscriptionStatus.GRACE_PERIOD ||
            currentState.status == SubscriptionStatus.CANCELED
        if (!expirable || expiresAt > nowMillis) return null

        return BillingEvent(
            idempotencyKey = "sweeper:expire:${currentState.tier.name}:${currentState.status.canonicalName}:$expiresAt",
            type = BillingEventType.EXPIRED,
            tier = currentState.tier,
            source = EntitlementSource.EXPIRATION_SWEEPER,
            occurredAtMillis = maxOf(nowMillis, currentState.lastUpdatedMillis),
            expiresAtMillis = expiresAt,
            amountMinor = 0L,
            currencyCode = currentState.tier.defaultCurrencyCode,
            planVersion = currentState.planVersion,
            note = "Expiration sweeper reconciled expired ${currentState.status.canonicalName} window"
        )
    }
}
