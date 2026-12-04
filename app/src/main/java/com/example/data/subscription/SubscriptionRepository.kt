package com.example.data.subscription

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.UUID

val Context.pulseNetSubscriptionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pulsenet_subscription"
)

/**
 * Durable local entitlement store backed by Preferences DataStore.
 * Persists the deterministic subscription state machine snapshot and processed idempotency keys
 * so duplicate billing callbacks or retries never double-grant or wrongly revoke Pro access.
 */
class SubscriptionRepository(private val dataStore: DataStore<Preferences>) {

    private object Keys {
        val TIER = stringPreferencesKey("sub_tier")
        val STATUS = stringPreferencesKey("sub_status")
        val SOURCE = stringPreferencesKey("sub_source")
        val EXPIRES_AT_MILLIS = longPreferencesKey("sub_expires_at_millis")
        val LAST_EVENT_KEY = stringPreferencesKey("sub_last_event_key")
        val LAST_UPDATED_MILLIS = longPreferencesKey("sub_last_updated_millis")
        val PROCESSED_KEYS = stringSetPreferencesKey("sub_processed_idempotency_keys")
    }

    val entitlementFlow: Flow<EntitlementState> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs -> prefs.toEntitlementState() }

    suspend fun getCurrentEntitlement(): EntitlementState = entitlementFlow.first()

    suspend fun applyBillingEvent(event: BillingEvent): StateTransitionResult {
        var outcome: StateTransitionResult = StateTransitionResult.InvalidTransition(
            currentState = EntitlementState(),
            event = event,
            reason = "Uninitialized"
        )
        dataStore.edit { prefs ->
            val current = prefs.toEntitlementState()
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

                // Retain bounded history of idempotency keys (last 100) to prevent unbounded growth
                val updatedKeys = (processedKeys + event.idempotencyKey.trim()).toList().takeLast(100).toSet()
                prefs[Keys.PROCESSED_KEYS] = updatedKeys
            }
        }
        return outcome
    }

    suspend fun activateLocalPreview(
        tier: SubscriptionTier,
        nowMillis: Long = System.currentTimeMillis()
    ): StateTransitionResult {
        if (tier == SubscriptionTier.FREE) {
            return resetToFree(source = EntitlementSource.LOCAL_PREVIEW, nowMillis = nowMillis)
        }
        val expiresAt = when (tier) {
            SubscriptionTier.PRO_MONTHLY -> nowMillis + THIRTY_DAYS_MS
            SubscriptionTier.PRO_ANNUAL -> nowMillis + ONE_YEAR_MS
            SubscriptionTier.LIFETIME_PASS -> null
            SubscriptionTier.FREE -> null
        }
        val event = BillingEvent(
            idempotencyKey = "local_activate:${tier.name}:${UUID.randomUUID()}",
            type = BillingEventType.PURCHASE_ACTIVATED,
            tier = tier,
            source = EntitlementSource.LOCAL_PREVIEW,
            occurredAtMillis = nowMillis,
            expiresAtMillis = expiresAt
        )
        return applyBillingEvent(event)
    }

    suspend fun simulateLocalStatus(
        targetStatus: SubscriptionStatus,
        nowMillis: Long = System.currentTimeMillis()
    ): StateTransitionResult {
        val current = getCurrentEntitlement()
        if (targetStatus == SubscriptionStatus.FREE) {
            return resetToFree(EntitlementSource.LOCAL_PREVIEW, nowMillis)
        }
        // Ensure we have a recurring tier when simulating recurring lifecycle states from FREE or LIFETIME_PASS
        val activeTier = when {
            current.tier == SubscriptionTier.PRO_MONTHLY || current.tier == SubscriptionTier.PRO_ANNUAL -> current.tier
            else -> SubscriptionTier.PRO_ANNUAL
        }

        // If currently FREE or EXPIRED and user simulates GRACE_PERIOD/PAST_DUE/CANCELED in preview,
        // first activate a preview recurring tier so state machine transitions remain strictly valid.
        if (current.status == SubscriptionStatus.FREE ||
            current.status == SubscriptionStatus.EXPIRED ||
            current.tier == SubscriptionTier.LIFETIME_PASS
        ) {
            if (targetStatus != SubscriptionStatus.ACTIVE) {
                activateLocalPreview(activeTier, nowMillis)
            }
        }

        val eventType = when (targetStatus) {
            SubscriptionStatus.ACTIVE -> BillingEventType.PURCHASE_ACTIVATED
            SubscriptionStatus.GRACE_PERIOD -> BillingEventType.ENTERED_GRACE_PERIOD
            SubscriptionStatus.PAST_DUE -> BillingEventType.ENTERED_PAST_DUE
            SubscriptionStatus.CANCELED -> BillingEventType.CANCELED_END_OF_PERIOD
            SubscriptionStatus.EXPIRED -> BillingEventType.EXPIRED
            SubscriptionStatus.FREE -> BillingEventType.REVOKED_TO_FREE
        }
        val expiresAt = when (targetStatus) {
            SubscriptionStatus.ACTIVE -> nowMillis + ONE_YEAR_MS
            SubscriptionStatus.GRACE_PERIOD -> nowMillis + THREE_DAYS_MS
            SubscriptionStatus.CANCELED -> nowMillis + FOURTEEN_DAYS_MS
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.EXPIRED,
            SubscriptionStatus.FREE -> nowMillis - 1_000L
        }
        val event = BillingEvent(
            idempotencyKey = "local_status:${activeTier.name}:${targetStatus.name}:${UUID.randomUUID()}",
            type = eventType,
            tier = activeTier,
            source = EntitlementSource.LOCAL_PREVIEW,
            occurredAtMillis = nowMillis,
            expiresAtMillis = expiresAt
        )
        return applyBillingEvent(event)
    }

    suspend fun resetToFree(
        source: EntitlementSource = EntitlementSource.LOCAL_PREVIEW,
        nowMillis: Long = System.currentTimeMillis()
    ): StateTransitionResult {
        val event = BillingEvent(
            idempotencyKey = "revoke_free:${source.name}:${UUID.randomUUID()}",
            type = BillingEventType.REVOKED_TO_FREE,
            tier = SubscriptionTier.FREE,
            source = source,
            occurredAtMillis = nowMillis,
            expiresAtMillis = null
        )
        return applyBillingEvent(event)
    }

    private fun Preferences.toEntitlementState(): EntitlementState {
        val tier = this[Keys.TIER]?.let {
            runCatching { SubscriptionTier.valueOf(it) }.getOrNull()
        } ?: SubscriptionTier.FREE
        val status = this[Keys.STATUS]?.let {
            runCatching { SubscriptionStatus.valueOf(it) }.getOrNull()
        } ?: SubscriptionStatus.FREE
        val source = this[Keys.SOURCE]?.let {
            runCatching { EntitlementSource.valueOf(it) }.getOrNull()
        } ?: EntitlementSource.NONE
        return EntitlementState(
            tier = tier,
            status = status,
            source = source,
            expiresAtMillis = this[Keys.EXPIRES_AT_MILLIS],
            lastEventIdempotencyKey = this[Keys.LAST_EVENT_KEY],
            lastUpdatedMillis = this[Keys.LAST_UPDATED_MILLIS] ?: 0L
        )
    }

    companion object {
        private const val THREE_DAYS_MS = 3L * 24L * 60L * 60L * 1000L
        private const val FOURTEEN_DAYS_MS = 14L * 24L * 60L * 60L * 1000L
        private const val THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L
        private const val ONE_YEAR_MS = 365L * 24L * 60L * 60L * 1000L
    }
}
