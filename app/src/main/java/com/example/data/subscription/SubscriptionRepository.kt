package com.example.data.subscription

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.data.local.BillingAuditLedgerDao
import com.example.data.local.BillingAuditLedgerEntity
import com.example.domain.security.PiiRedactor
import com.example.domain.subscription.AuditVerdict
import com.example.domain.subscription.BillingAuditRecord
import com.example.domain.subscription.BillingEvent
import com.example.domain.subscription.BillingEventType
import com.example.domain.subscription.EntitlementSource
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.StateTransitionResult
import com.example.domain.subscription.SubscriptionStateMachine
import com.example.domain.subscription.SubscriptionStatus
import com.example.domain.subscription.SubscriptionTier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.UUID

val Context.pulseNetSubscriptionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pulsenet_subscription"
)

/**
 * Durable local entitlement store backed by Preferences DataStore + Room v5 immutable
 * append-only [BillingAuditLedgerDao].
 *
 * Enforces:
 * - Deterministic 9-state lifecycle transitions
 * - Exact-once idempotency key deduplication
 * - Monotonic event clock ordering (stale event rejection)
 * - Immediate revocation clawback callback for cancelling scheduled background jobs
 * - Debug-only isolation (`BuildConfig.DEBUG`) for local entitlement preview & QA simulations
 * - PII-redacted append-only audit trail for every transition or guardrail block
 */
class SubscriptionRepository(
    private val dataStore: DataStore<Preferences>,
    private val billingAuditDao: BillingAuditLedgerDao? = null,
    private val onProAccessLost: (() -> Unit)? = null,
    private val allowLocalPreview: Boolean = BuildConfig.DEBUG
) {

    val isLocalPreviewEnabled: Boolean
        get() = allowLocalPreview

    private object Keys {
        val TIER = stringPreferencesKey("sub_tier")
        val STATUS = stringPreferencesKey("sub_status")
        val SOURCE = stringPreferencesKey("sub_source")
        val EXPIRES_AT_MILLIS = longPreferencesKey("sub_expires_at_millis")
        val LAST_EVENT_KEY = stringPreferencesKey("sub_last_event_key")
        val LAST_UPDATED_MILLIS = longPreferencesKey("sub_last_updated_millis")
        val LAST_VERIFIED_AT_MILLIS = longPreferencesKey("sub_last_verified_at_millis")
        val PLAN_VERSION = stringPreferencesKey("sub_plan_version")
        val OFFLINE_GRACE_HOURS = intPreferencesKey("sub_offline_grace_hours")
        val REVOCATION_REASON = stringPreferencesKey("sub_revocation_reason")
        val PROCESSED_KEYS = stringSetPreferencesKey("sub_processed_idempotency_keys")
    }

    val entitlementFlow: Flow<EntitlementState> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs -> prefs.toEntitlementState() }

    fun observeAuditLedger(limit: Int = 40): Flow<List<BillingAuditRecord>> =
        billingAuditDao?.observeRecent(limit)?.map { list -> list.map { it.toDomain() } }
            ?: flowOf(emptyList())

    fun observeAuditCount(): Flow<Int> =
        billingAuditDao?.observeTotalCount() ?: flowOf(0)

    suspend fun getCurrentEntitlement(): EntitlementState = entitlementFlow.first()

    suspend fun applyBillingEvent(event: BillingEvent): StateTransitionResult {
        var beforeState = EntitlementState()
        var outcome: StateTransitionResult = StateTransitionResult.InvalidTransition(
            currentState = beforeState,
            event = event,
            reason = "Uninitialized"
        )
        dataStore.edit { prefs ->
            val current = prefs.toEntitlementState()
            beforeState = current
            val processedKeys = prefs[Keys.PROCESSED_KEYS].orEmpty()
            val result = SubscriptionStateMachine.applyEvent(
                currentState = current,
                processedIdempotencyKeys = processedKeys,
                event = event
            )
            outcome = result
            if (result is StateTransitionResult.Applied) {
                val next = result.newState
                prefs[Keys.TIER] = next.tier.name
                prefs[Keys.STATUS] = next.status.name
                prefs[Keys.SOURCE] = next.source.name
                if (next.expiresAtMillis != null) {
                    prefs[Keys.EXPIRES_AT_MILLIS] = next.expiresAtMillis
                } else {
                    prefs.remove(Keys.EXPIRES_AT_MILLIS)
                }
                next.lastEventIdempotencyKey?.let { prefs[Keys.LAST_EVENT_KEY] = it }
                prefs[Keys.LAST_UPDATED_MILLIS] = next.lastUpdatedMillis
                prefs[Keys.LAST_VERIFIED_AT_MILLIS] = next.lastVerifiedAtMillis
                prefs[Keys.PLAN_VERSION] = next.planVersion
                prefs[Keys.OFFLINE_GRACE_HOURS] = next.offlineGraceHours
                if (next.revocationReason != null) {
                    prefs[Keys.REVOCATION_REASON] = PiiRedactor.redactText(next.revocationReason)
                } else {
                    prefs.remove(Keys.REVOCATION_REASON)
                }

                // Retain bounded history of idempotency keys (last 150) to prevent unbounded growth
                val updatedKeys = (processedKeys + event.idempotencyKey.trim()).toList().takeLast(150).toSet()
                prefs[Keys.PROCESSED_KEYS] = updatedKeys
            }
        }

        // Write immutable PII-redacted ledger record for every attempted event
        appendTransitionAudit(beforeState = beforeState, event = event, result = outcome)

        // Immediate revocation / expiration clawback: cancel scheduled background jobs
        if (outcome is StateTransitionResult.Applied) {
            val next = (outcome as StateTransitionResult.Applied).newState
            if (next.status == SubscriptionStatus.REVOKED ||
                next.status == SubscriptionStatus.EXPIRED ||
                next.status == SubscriptionStatus.FREE ||
                next.status == SubscriptionStatus.PAUSED
            ) {
                runCatching { onProAccessLost?.invoke() }
            }
        }

        return outcome
    }

    /**
     * Reconciles expired TRIALING, GRACE_PERIOD, or CANCELED entitlements into EXPIRED
     * even if a billing callback was missed or delayed.
     */
    suspend fun runExpirationSweep(nowMillis: Long = System.currentTimeMillis()): StateTransitionResult? {
        val current = getCurrentEntitlement()
        val sweepEvent = SubscriptionStateMachine.evaluateExpirationSweep(current, nowMillis)
            ?: return null
        return applyBillingEvent(sweepEvent)
    }

    /**
     * Updates the offline verification heartbeat timestamp when Google Play or local sync
     * confirms active entitlement status.
     */
    suspend fun refreshOfflineVerification(nowMillis: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            val current = prefs.toEntitlementState()
            if (current.tier.isPaidTier && current.status.grantsProEntitlement) {
                prefs[Keys.LAST_VERIFIED_AT_MILLIS] = maxOf(current.lastVerifiedAtMillis, nowMillis)
            }
        }
    }

    /**
     * Appends a standalone guardrail enforcement record (e.g., double-sub blocked, quota blocked,
     * offline grace lock) into the immutable Room v5 audit ledger.
     */
    suspend fun recordGuardrailAuditEvent(
        verdict: AuditVerdict,
        eventType: String,
        note: String,
        tier: SubscriptionTier? = null,
        amountMinor: Long = 0L,
        currencyCode: String = "USD",
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val dao = billingAuditDao ?: return
        val current = getCurrentEntitlement()
        val effectiveTier = tier ?: current.tier
        runCatching {
            dao.append(
                BillingAuditLedgerEntity(
                    idempotencyKey = "guard:${verdict.name.lowercase()}:${UUID.randomUUID().toString().take(8)}",
                    correlationId = "corr_${UUID.randomUUID().toString().take(8)}",
                    eventType = eventType,
                    verdict = verdict.name,
                    fromStatus = current.status.canonicalName,
                    toStatus = current.status.canonicalName,
                    tier = effectiveTier.name,
                    planVersion = current.planVersion,
                    amountMinor = amountMinor,
                    taxMinor = 0L,
                    currencyCode = currencyCode,
                    source = current.source.name,
                    redactedTokenHash = "none",
                    redactedNote = PiiRedactor.redactText(note),
                    timestampMillis = nowMillis
                )
            )
        }
    }

    private suspend fun rejectLocalPreviewDisabled(
        eventType: BillingEventType,
        tier: SubscriptionTier,
        nowMillis: Long
    ): StateTransitionResult.InvalidTransition {
        val current = getCurrentEntitlement()
        val reason = "Local Entitlement Preview is disabled in release builds. Use Google Play Billing."
        recordGuardrailAuditEvent(
            verdict = AuditVerdict.ILLEGAL_TRANSITION,
            eventType = "LOCAL_PREVIEW_BLOCKED_RELEASE",
            note = reason,
            tier = tier,
            nowMillis = nowMillis
        )
        val rejectedEvent = BillingEvent(
            idempotencyKey = "blocked_local_preview:${UUID.randomUUID()}",
            type = eventType,
            tier = tier,
            source = EntitlementSource.LOCAL_PREVIEW,
            occurredAtMillis = nowMillis,
            note = reason
        )
        return StateTransitionResult.InvalidTransition(
            currentState = current,
            event = rejectedEvent,
            reason = reason
        )
    }

    suspend fun activateLocalPreview(
        tier: SubscriptionTier,
        nowMillis: Long = System.currentTimeMillis()
    ): StateTransitionResult {
        if (!allowLocalPreview) {
            return rejectLocalPreviewDisabled(BillingEventType.PURCHASE_ACTIVATED, tier, nowMillis)
        }
        if (tier == SubscriptionTier.FREE) {
            return resetToFree(source = EntitlementSource.LOCAL_PREVIEW, nowMillis = nowMillis)
        }
        val current = getCurrentEntitlement()
        val safeTimestamp = maxOf(nowMillis, current.lastUpdatedMillis + 1L)
        val expiresAt = when (tier) {
            SubscriptionTier.PRO_MONTHLY -> safeTimestamp + THIRTY_DAYS_MS
            SubscriptionTier.PRO_ANNUAL -> safeTimestamp + ONE_YEAR_MS
            SubscriptionTier.FREE -> null
        }
        val event = BillingEvent(
            idempotencyKey = "local_activate:${tier.name}:${UUID.randomUUID()}",
            type = BillingEventType.PURCHASE_ACTIVATED,
            tier = tier,
            source = EntitlementSource.LOCAL_PREVIEW,
            occurredAtMillis = safeTimestamp,
            expiresAtMillis = expiresAt,
            amountMinor = tier.defaultPriceMinor,
            currencyCode = tier.defaultCurrencyCode,
            note = "Local Preview activation (${tier.displayName})"
        )
        return applyBillingEvent(event)
    }

    suspend fun simulateLocalStatus(
        targetStatus: SubscriptionStatus,
        nowMillis: Long = System.currentTimeMillis()
    ): StateTransitionResult {
        if (!allowLocalPreview) {
            return rejectLocalPreviewDisabled(BillingEventType.PURCHASE_ACTIVATED, SubscriptionTier.PRO_ANNUAL, nowMillis)
        }
        val current = getCurrentEntitlement()
        val baseTs = maxOf(nowMillis, current.lastUpdatedMillis + 1L)
        if (targetStatus == SubscriptionStatus.FREE) {
            return resetToFree(EntitlementSource.LOCAL_PREVIEW, baseTs)
        }
        // Ensure we have a recurring tier when simulating recurring lifecycle states from FREE
        val activeTier = when {
            current.tier == SubscriptionTier.PRO_MONTHLY || current.tier == SubscriptionTier.PRO_ANNUAL -> current.tier
            else -> SubscriptionTier.PRO_ANNUAL
        }

        // If currently FREE, EXPIRED, or REVOKED and simulating a recurring-only status,
        // first activate a preview recurring tier so state machine transitions remain strictly valid.
        val needsPrerequisiteActive = (
            current.status == SubscriptionStatus.FREE ||
                current.status == SubscriptionStatus.EXPIRED ||
                current.status == SubscriptionStatus.REVOKED
            ) && targetStatus != SubscriptionStatus.ACTIVE && targetStatus != SubscriptionStatus.TRIALING

        var effectiveTs = baseTs
        if (needsPrerequisiteActive) {
            activateLocalPreview(activeTier, effectiveTs)
            effectiveTs += 1L
        }

        val eventType = when (targetStatus) {
            SubscriptionStatus.TRIALING -> BillingEventType.TRIAL_STARTED
            SubscriptionStatus.ACTIVE -> BillingEventType.PURCHASE_ACTIVATED
            SubscriptionStatus.GRACE_PERIOD -> BillingEventType.ENTERED_GRACE_PERIOD
            SubscriptionStatus.PAST_DUE -> BillingEventType.ENTERED_PAST_DUE
            SubscriptionStatus.PAUSED -> BillingEventType.PAUSED_BY_USER
            SubscriptionStatus.CANCELED -> BillingEventType.CANCELED_END_OF_PERIOD
            SubscriptionStatus.EXPIRED -> BillingEventType.EXPIRED
            SubscriptionStatus.REVOKED -> BillingEventType.REVOKED_REFUND
            SubscriptionStatus.FREE -> BillingEventType.REVOKED_TO_FREE
        }
        val expiresAt = when (targetStatus) {
            SubscriptionStatus.TRIALING -> effectiveTs + SEVEN_DAYS_MS
            SubscriptionStatus.ACTIVE -> effectiveTs + ONE_YEAR_MS
            SubscriptionStatus.GRACE_PERIOD -> effectiveTs + THREE_DAYS_MS
            SubscriptionStatus.CANCELED -> effectiveTs + FOURTEEN_DAYS_MS
            SubscriptionStatus.PAUSED -> effectiveTs + THIRTY_DAYS_MS
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.REVOKED,
            SubscriptionStatus.FREE -> effectiveTs - 1_000L
        }
        val event = BillingEvent(
            idempotencyKey = "local_status:${activeTier.name}:${targetStatus.canonicalName}:${UUID.randomUUID()}",
            type = eventType,
            tier = activeTier,
            source = EntitlementSource.LOCAL_PREVIEW,
            occurredAtMillis = effectiveTs,
            expiresAtMillis = expiresAt,
            amountMinor = if (targetStatus == SubscriptionStatus.ACTIVE) activeTier.defaultPriceMinor else 0L,
            currencyCode = activeTier.defaultCurrencyCode,
            note = "Simulated ${targetStatus.canonicalName} lifecycle transition"
        )
        return applyBillingEvent(event)
    }

    /**
     * Guardrail QA lab trigger: replays a delayed event with an older timestamp to prove
     * monotonic ordering blocks out-of-order state regressions.
     */
    suspend fun simulateStaleOutOfOrderEvent(): StateTransitionResult {
        if (!allowLocalPreview) {
            return rejectLocalPreviewDisabled(
                BillingEventType.ENTERED_PAST_DUE,
                SubscriptionTier.PRO_ANNUAL,
                System.currentTimeMillis()
            )
        }
        val current = getCurrentEntitlement()
        if (current.lastUpdatedMillis <= 0L) {
            activateLocalPreview(SubscriptionTier.PRO_ANNUAL)
        }
        val refreshed = getCurrentEntitlement()
        val event = BillingEvent(
            idempotencyKey = "lab_stale:${UUID.randomUUID()}",
            type = BillingEventType.ENTERED_PAST_DUE,
            tier = refreshed.tier.takeIf { it.isPaidTier } ?: SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.LOCAL_PREVIEW,
            occurredAtMillis = (refreshed.lastUpdatedMillis - 60_000L).coerceAtLeast(1L),
            amountMinor = 0L,
            purchaseToken = "raw_demo_token_user@example.com_192.168.1.45",
            note = "Delayed webhook from 192.168.1.45 for user@example.com"
        )
        return applyBillingEvent(event)
    }

    /**
     * Guardrail QA lab trigger: replays the most recent idempotency key to prove exact-once deduplication.
     */
    suspend fun simulateDuplicateIdempotencyReplay(): StateTransitionResult {
        if (!allowLocalPreview) {
            return rejectLocalPreviewDisabled(
                BillingEventType.RENEWED,
                SubscriptionTier.PRO_ANNUAL,
                System.currentTimeMillis()
            )
        }
        var current = getCurrentEntitlement()
        if (current.lastEventIdempotencyKey.isNullOrBlank()) {
            activateLocalPreview(SubscriptionTier.PRO_ANNUAL)
            current = getCurrentEntitlement()
        }
        val replayKey = current.lastEventIdempotencyKey ?: "lab_dup:${UUID.randomUUID()}"
        val event = BillingEvent(
            idempotencyKey = replayKey,
            type = BillingEventType.RENEWED,
            tier = current.tier.takeIf { it.isPaidTier } ?: SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.LOCAL_PREVIEW,
            occurredAtMillis = current.lastUpdatedMillis + 1_000L,
            amountMinor = current.tier.defaultPriceMinor,
            note = "Duplicate webhook replay test"
        )
        return applyBillingEvent(event)
    }

    suspend fun resetToFree(
        source: EntitlementSource = EntitlementSource.LOCAL_PREVIEW,
        nowMillis: Long = System.currentTimeMillis()
    ): StateTransitionResult {
        val current = getCurrentEntitlement()
        val safeTs = maxOf(nowMillis, current.lastUpdatedMillis + 1L)
        val event = BillingEvent(
            idempotencyKey = "revoke_free:${source.name}:${UUID.randomUUID()}",
            type = BillingEventType.REVOKED_TO_FREE,
            tier = SubscriptionTier.FREE,
            source = source,
            occurredAtMillis = safeTs,
            expiresAtMillis = null,
            amountMinor = 0L,
            note = "Reset entitlement to Free (NONE)"
        )
        return applyBillingEvent(event)
    }

    private suspend fun appendTransitionAudit(
        beforeState: EntitlementState,
        event: BillingEvent,
        result: StateTransitionResult
    ) {
        val dao = billingAuditDao ?: return
        val (verdict, toStatus, rawNote) = when (result) {
            is StateTransitionResult.Applied -> {
                val v = if (event.source == EntitlementSource.EXPIRATION_SWEEPER) {
                    AuditVerdict.SWEEPER_EXPIRED
                } else {
                    AuditVerdict.APPLIED
                }
                Triple(v, result.newState.status.canonicalName, event.note ?: "Transition applied")
            }
            is StateTransitionResult.DuplicateIgnored -> Triple(
                AuditVerdict.DUPLICATE_IGNORED,
                beforeState.status.canonicalName,
                "Idempotency key already processed"
            )
            is StateTransitionResult.StaleIgnored -> Triple(
                AuditVerdict.STALE_REJECTED,
                beforeState.status.canonicalName,
                result.reason
            )
            is StateTransitionResult.InvalidTransition -> Triple(
                AuditVerdict.ILLEGAL_TRANSITION,
                beforeState.status.canonicalName,
                result.reason
            )
        }
        runCatching {
            dao.append(
                BillingAuditLedgerEntity(
                    idempotencyKey = PiiRedactor.redactText(event.idempotencyKey.take(64)),
                    correlationId = event.correlationId,
                    eventType = event.type.name,
                    verdict = verdict.name,
                    fromStatus = beforeState.status.canonicalName,
                    toStatus = toStatus,
                    tier = event.tier.name,
                    planVersion = event.planVersion,
                    amountMinor = event.amountMinor,
                    taxMinor = event.taxMinor,
                    currencyCode = event.currencyCode,
                    source = event.source.name,
                    redactedTokenHash = PiiRedactor.hashToken(event.purchaseToken),
                    redactedNote = PiiRedactor.redactText(rawNote),
                    timestampMillis = event.occurredAtMillis
                )
            )
        }
    }

    private fun Preferences.toEntitlementState(): EntitlementState {
        val rawTier = this[Keys.TIER]
        val parsedTier = rawTier?.let {
            runCatching { SubscriptionTier.valueOf(it) }.getOrNull()
        }
        // Fail-closed: any legacy/unsupported persisted tier (e.g., LIFETIME_PASS / PRO_LIFETIME) resets cleanly to FREE.
        if (rawTier != null && parsedTier == null) {
            return EntitlementState(
                tier = SubscriptionTier.FREE,
                status = SubscriptionStatus.FREE,
                source = EntitlementSource.NONE,
                expiresAtMillis = null,
                lastEventIdempotencyKey = this[Keys.LAST_EVENT_KEY],
                lastUpdatedMillis = this[Keys.LAST_UPDATED_MILLIS] ?: 0L,
                planVersion = this[Keys.PLAN_VERSION] ?: EntitlementState.DEFAULT_PLAN_VERSION,
                lastVerifiedAtMillis = 0L,
                offlineGraceHours = this[Keys.OFFLINE_GRACE_HOURS] ?: EntitlementState.DEFAULT_OFFLINE_GRACE_HOURS,
                revocationReason = "Unsupported legacy tier removed"
            )
        }
        val tier = parsedTier ?: SubscriptionTier.FREE
        val status = SubscriptionStatus.fromWireName(this[Keys.STATUS])
        val source = this[Keys.SOURCE]?.let {
            runCatching { EntitlementSource.valueOf(it) }.getOrNull()
        } ?: EntitlementSource.NONE
        return EntitlementState(
            tier = tier,
            status = status,
            source = source,
            expiresAtMillis = this[Keys.EXPIRES_AT_MILLIS],
            lastEventIdempotencyKey = this[Keys.LAST_EVENT_KEY],
            lastUpdatedMillis = this[Keys.LAST_UPDATED_MILLIS] ?: 0L,
            planVersion = this[Keys.PLAN_VERSION] ?: EntitlementState.DEFAULT_PLAN_VERSION,
            lastVerifiedAtMillis = this[Keys.LAST_VERIFIED_AT_MILLIS] ?: 0L,
            offlineGraceHours = this[Keys.OFFLINE_GRACE_HOURS] ?: EntitlementState.DEFAULT_OFFLINE_GRACE_HOURS,
            revocationReason = this[Keys.REVOCATION_REASON]
        )
    }

    companion object {
        private const val THREE_DAYS_MS = 3L * 24L * 60L * 60L * 1000L
        private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L
        private const val FOURTEEN_DAYS_MS = 14L * 24L * 60L * 60L * 1000L
        private const val THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L
        private const val ONE_YEAR_MS = 365L * 24L * 60L * 60L * 1000L
    }
}
