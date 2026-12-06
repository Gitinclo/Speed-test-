package com.example.data.integrations

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.IntegrationAuditLedgerDao
import com.example.data.local.IntegrationAuditLedgerEntity
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.integrations.CreatedWebhookBundle
import com.example.domain.integrations.DataResidencyRegion
import com.example.domain.integrations.IntegrationActionResult
import com.example.domain.integrations.IntegrationAuditRecord
import com.example.domain.integrations.IntegrationAuditVerdict
import com.example.domain.integrations.IntegrationComplianceSettings
import com.example.domain.integrations.IntegrationPlanTier
import com.example.domain.integrations.IntegrationScope
import com.example.domain.integrations.IntegrationSecurityCodec
import com.example.domain.integrations.IssuedApiKeyBundle
import com.example.domain.integrations.MonthlyMeteredUsage
import com.example.domain.integrations.ScopedApiKeyRecord
import com.example.domain.integrations.SignedWebhookEnvelope
import com.example.domain.integrations.WebhookDeliveryOutcome
import com.example.domain.integrations.WebhookEndpointRecord
import com.example.domain.integrations.WebhookEventType
import com.example.domain.integrations.WebhookVerificationResult
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.EndpointValidationResult
import com.example.domain.security.PiiRedactor
import com.example.domain.security.TelemetryIntegritySigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

val Context.pulseNetIntegrationsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pulsenet_integrations_vault"
)

/**
 * High-security, tenant-isolated repository for PulseNet's Integrations & Monetization Engine.
 * - Encrypts webhook signing secrets at rest via AES-256-GCM HKDF bound to tenant identity.
 * - Stores scoped API keys exclusively as SHA-256 hashes + short prefixes (never plaintext).
 * - Enforces tier-gated resource caps, least-privilege scopes, and monthly metered event quotas.
 * - Appends every mutation, delivery, and block into a SHA-256 hash-chained Room v7 audit ledger.
 */
class IntegrationsRepository(
    private val dataStore: DataStore<Preferences>,
    private val auditLedgerDao: IntegrationAuditLedgerDao,
    private val subscriptionRepository: SubscriptionRepository,
    private val integritySigner: TelemetryIntegritySigner,
    private val okHttpClient: OkHttpClient? = null
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutationMutex = Mutex()
    private val seenWebhookIdempotencyKeys = LinkedHashSet<String>()

    private object Keys {
        val WEBHOOKS_JSON = stringPreferencesKey("integrations_webhooks_v1")
        val API_KEYS_JSON = stringPreferencesKey("integrations_api_keys_v1")
        val USAGE_MONTH_KEY = stringPreferencesKey("integrations_usage_month_v1")
        val USAGE_WEBHOOKS = intPreferencesKey("integrations_usage_webhooks_v1")
        val USAGE_API_CALLS = intPreferencesKey("integrations_usage_api_calls_v1")
        val USAGE_SYNCED_RECORDS = intPreferencesKey("integrations_usage_synced_records_v1")
        val RESIDENCY_REGION = stringPreferencesKey("integrations_residency_region_v1")
        val CMEK_KEY_ID = stringPreferencesKey("integrations_cmek_key_id_v1")
        val OVERAGE_OPT_IN = booleanPreferencesKey("integrations_overage_opt_in_v1")
    }

    val tenantId: String
        get() = "tenant_${integritySigner.keyFingerprint()}"

    val webhooks: Flow<List<WebhookEndpointRecord>> = dataStore.data.map { prefs ->
        decodeWebhooks(prefs[Keys.WEBHOOKS_JSON]).filter { it.tenantId == tenantId }
    }

    val apiKeys: Flow<List<ScopedApiKeyRecord>> = dataStore.data.map { prefs ->
        decodeApiKeys(prefs[Keys.API_KEYS_JSON]).filter { it.tenantId == tenantId }
    }

    val complianceSettings: Flow<IntegrationComplianceSettings> = dataStore.data.map { prefs ->
        IntegrationComplianceSettings(
            dataResidencyRegion = DataResidencyRegion.fromCode(prefs[Keys.RESIDENCY_REGION]),
            cmekKeyId = prefs[Keys.CMEK_KEY_ID].orEmpty(),
            overageOptInEnabled = prefs[Keys.OVERAGE_OPT_IN] ?: false
        )
    }

    val monthlyUsage: Flow<MonthlyMeteredUsage> = combine(
        dataStore.data,
        subscriptionRepository.entitlementFlow
    ) { prefs, entitlement ->
        val planTier = IntegrationPlanTier.fromEntitlement(entitlement)
        val currentMonth = currentMonthKey()
        val storedMonth = prefs[Keys.USAGE_MONTH_KEY]
        val isSameMonth = storedMonth == currentMonth
        MonthlyMeteredUsage(
            monthKey = currentMonth,
            planTier = planTier,
            webhookDeliveries = if (isSameMonth) (prefs[Keys.USAGE_WEBHOOKS] ?: 0) else 0,
            apiCalls = if (isSameMonth) (prefs[Keys.USAGE_API_CALLS] ?: 0) else 0,
            syncedRecords = if (isSameMonth) (prefs[Keys.USAGE_SYNCED_RECORDS] ?: 0) else 0,
            overageOptInEnabled = (prefs[Keys.OVERAGE_OPT_IN] ?: false) && planTier.allowOverageBilling
        )
    }

    val auditLedger: Flow<List<IntegrationAuditRecord>> = auditLedgerDao
        .observeRecent(100)
        .map { rows -> rows.map { it.toDomain() } }

    suspend fun currentPlanTier(nowMillis: Long = System.currentTimeMillis()): IntegrationPlanTier {
        val entitlement = subscriptionRepository.getCurrentEntitlement()
        return IntegrationPlanTier.fromEntitlement(entitlement, nowMillis)
    }

    suspend fun getCurrentMonthlyUsage(nowMillis: Long = System.currentTimeMillis()): MonthlyMeteredUsage {
        val prefs = dataStore.data.first()
        val planTier = currentPlanTier(nowMillis)
        val month = currentMonthKey(nowMillis)
        val sameMonth = prefs[Keys.USAGE_MONTH_KEY] == month
        return MonthlyMeteredUsage(
            monthKey = month,
            planTier = planTier,
            webhookDeliveries = if (sameMonth) (prefs[Keys.USAGE_WEBHOOKS] ?: 0) else 0,
            apiCalls = if (sameMonth) (prefs[Keys.USAGE_API_CALLS] ?: 0) else 0,
            syncedRecords = if (sameMonth) (prefs[Keys.USAGE_SYNCED_RECORDS] ?: 0) else 0,
            overageOptInEnabled = (prefs[Keys.OVERAGE_OPT_IN] ?: false) && planTier.allowOverageBilling
        )
    }

    suspend fun issueScopedApiKey(
        label: String,
        requestedScopes: Set<IntegrationScope>,
        ttlHours: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): IntegrationActionResult<IssuedApiKeyBundle> = mutationMutex.withLock {
        val cleanLabel = label.trim().take(48)
        if (cleanLabel.isEmpty()) {
            return IntegrationActionResult.Blocked(
                reason = "Provide a descriptive label for the scoped API key.",
                verdict = IntegrationAuditVerdict.SCOPE_DENIED
            )
        }
        if (requestedScopes.isEmpty()) {
            return IntegrationActionResult.Blocked(
                reason = "Select at least one least-privilege scope.",
                verdict = IntegrationAuditVerdict.SCOPE_DENIED
            )
        }
        val plan = currentPlanTier(nowMillis)
        val disallowedScopes = requestedScopes - plan.allowedScopes
        if (disallowedScopes.isNotEmpty()) {
            val scopeNames = disallowedScopes.joinToString(", ") { it.wireName }
            appendAudit(
                action = "API_KEY_ISSUE_DENIED",
                actor = "owner:$tenantId",
                resourceId = cleanLabel,
                verdict = IntegrationAuditVerdict.SCOPE_DENIED,
                detail = "Tier ${plan.badge} blocked scopes: $scopeNames",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked(
                reason = "${plan.displayName} does not allow scopes ($scopeNames). Upgrade to Pro or Enterprise.",
                verdict = IntegrationAuditVerdict.SCOPE_DENIED
            )
        }

        val currentKeys = decodeApiKeys(dataStore.data.first()[Keys.API_KEYS_JSON])
        val activeTenantKeys = currentKeys.count { it.tenantId == tenantId && it.isActive(nowMillis) }
        if (activeTenantKeys >= plan.maxApiKeys) {
            appendAudit(
                action = "API_KEY_QUOTA_BLOCKED",
                actor = "owner:$tenantId",
                resourceId = cleanLabel,
                verdict = IntegrationAuditVerdict.QUOTA_BLOCKED,
                detail = "Active key limit reached ($activeTenantKeys/${plan.maxApiKeys}) on ${plan.badge}",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked(
                reason = "${plan.displayName} allows up to ${plan.maxApiKeys} active scoped API key(s). Revoke one or upgrade.",
                verdict = IntegrationAuditVerdict.QUOTA_BLOCKED
            )
        }

        val boundedTtlHours = ttlHours.coerceIn(1, plan.maxKeyTtlHours)
        val (plainKey, keyPrefix) = IntegrationSecurityCodec.generateScopedApiKey()
        val record = ScopedApiKeyRecord(
            keyId = "key_${UUID.randomUUID().toString().take(8)}",
            tenantId = tenantId,
            label = cleanLabel,
            keyPrefix = keyPrefix,
            keyHashSha256 = IntegrationSecurityCodec.sha256Hex(plainKey),
            scopes = requestedScopes.sortedBy { it.ordinal },
            createdAtMillis = nowMillis,
            expiresAtMillis = nowMillis + (boundedTtlHours.toLong() * ONE_HOUR_MILLIS)
        )

        dataStore.edit { prefs ->
            val updated = currentKeys + record
            prefs[Keys.API_KEYS_JSON] = encodeApiKeys(updated)
        }

        appendAudit(
            action = "API_KEY_ISSUED",
            actor = "owner:$tenantId",
            resourceId = record.keyPrefix,
            verdict = IntegrationAuditVerdict.ALLOWED,
            detail = "Issued ${record.label} (${record.scopes.joinToString(",") { it.wireName }}) TTL=${boundedTtlHours}h",
            timestampMillis = nowMillis
        )
        IntegrationActionResult.Success(
            data = IssuedApiKeyBundle(record = record, plainSecretKey = plainKey),
            message = "Scoped API key ${record.keyPrefix}... created. Copy it now—it will not be shown again."
        )
    }

    suspend fun revokeApiKey(
        keyId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): IntegrationActionResult<ScopedApiKeyRecord> = mutationMutex.withLock {
        val currentKeys = decodeApiKeys(dataStore.data.first()[Keys.API_KEYS_JSON])
        val target = currentKeys.firstOrNull { it.keyId == keyId }
            ?: return IntegrationActionResult.Blocked("API key not found.", IntegrationAuditVerdict.TENANT_DENIED)
        if (target.tenantId != tenantId) {
            appendAudit(
                action = "API_KEY_CROSS_TENANT_BLOCKED",
                actor = "owner:$tenantId",
                resourceId = keyId,
                verdict = IntegrationAuditVerdict.TENANT_DENIED,
                detail = "Cross-tenant revocation blocked",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked("Tenant isolation blocked key mutation.", IntegrationAuditVerdict.TENANT_DENIED)
        }
        val revoked = target.copy(revokedAtMillis = nowMillis)
        dataStore.edit { prefs ->
            prefs[Keys.API_KEYS_JSON] = encodeApiKeys(currentKeys.map { if (it.keyId == keyId) revoked else it })
        }
        appendAudit(
            action = "API_KEY_REVOKED",
            actor = "owner:$tenantId",
            resourceId = revoked.keyPrefix,
            verdict = IntegrationAuditVerdict.KEY_REVOKED,
            detail = "Revoked scoped API key ${revoked.label}",
            timestampMillis = nowMillis
        )
        IntegrationActionResult.Success(revoked, "Scoped API key ${revoked.keyPrefix}... revoked immediately.")
    }

    /**
     * Authorizes a presented raw API key against stored SHA-256 hashes, tenant ownership,
     * revocation, expiration, and required scope (least privilege).
     */
    suspend fun authorizeScopedApiKey(
        presentedRawKey: String,
        requiredScope: IntegrationScope,
        expectedTenantId: String = tenantId,
        nowMillis: Long = System.currentTimeMillis()
    ): IntegrationActionResult<ScopedApiKeyRecord> {
        val presentedHash = IntegrationSecurityCodec.sha256Hex(presentedRawKey.trim())
        val allKeys = decodeApiKeys(dataStore.data.first()[Keys.API_KEYS_JSON])
        val matched = allKeys.firstOrNull {
            IntegrationSecurityCodec.constantTimeEquals(it.keyHashSha256, presentedHash)
        } ?: return IntegrationActionResult.Blocked("Invalid API key.", IntegrationAuditVerdict.SCOPE_DENIED)

        if (matched.tenantId != expectedTenantId) {
            appendAudit(
                action = "API_KEY_TENANT_MISMATCH",
                actor = matched.keyPrefix,
                resourceId = requiredScope.wireName,
                verdict = IntegrationAuditVerdict.TENANT_DENIED,
                detail = "Rejected cross-tenant key access attempt",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked("Tenant isolation rejected API key.", IntegrationAuditVerdict.TENANT_DENIED)
        }
        if (matched.isRevoked) {
            return IntegrationActionResult.Blocked("API key has been revoked.", IntegrationAuditVerdict.KEY_REVOKED)
        }
        if (matched.isExpired(nowMillis)) {
            return IntegrationActionResult.Blocked("Short-lived API key has expired.", IntegrationAuditVerdict.SCOPE_DENIED)
        }
        if (requiredScope !in matched.scopes) {
            appendAudit(
                action = "API_KEY_SCOPE_DENIED",
                actor = matched.keyPrefix,
                resourceId = requiredScope.wireName,
                verdict = IntegrationAuditVerdict.SCOPE_DENIED,
                detail = "Missing required scope ${requiredScope.wireName}",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked(
                "API key lacks required scope '${requiredScope.wireName}'.",
                IntegrationAuditVerdict.SCOPE_DENIED
            )
        }
        return IntegrationActionResult.Success(matched, "Scoped API key authorized.")
    }

    suspend fun createWebhook(
        name: String,
        targetUrl: String,
        events: Set<WebhookEventType>,
        redactPii: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): IntegrationActionResult<CreatedWebhookBundle> = mutationMutex.withLock {
        val cleanName = name.trim().take(48)
        if (cleanName.isEmpty()) {
            return IntegrationActionResult.Blocked("Provide a webhook name.", IntegrationAuditVerdict.SCOPE_DENIED)
        }
        val cleanUrl = targetUrl.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            return IntegrationActionResult.Blocked(
                "Webhooks require HTTPS endpoints for transport security.",
                IntegrationAuditVerdict.SIGNATURE_REJECTED
            )
        }
        val urlValidation = CustomEndpointValidator.validateUrl(cleanUrl)
        if (urlValidation is EndpointValidationResult.Rejected) {
            return IntegrationActionResult.Blocked(
                urlValidation.reason,
                IntegrationAuditVerdict.SIGNATURE_REJECTED
            )
        }
        val validUrl = (urlValidation as EndpointValidationResult.Allowed).normalizedUrl
        val selectedEvents = events.ifEmpty { setOf(WebhookEventType.SPEEDTEST_COMPLETED) }

        val plan = currentPlanTier(nowMillis)
        val currentWebhooks = decodeWebhooks(dataStore.data.first()[Keys.WEBHOOKS_JSON])
        val tenantCount = currentWebhooks.count { it.tenantId == tenantId }
        if (tenantCount >= plan.maxWebhooks) {
            appendAudit(
                action = "WEBHOOK_QUOTA_BLOCKED",
                actor = "owner:$tenantId",
                resourceId = cleanName,
                verdict = IntegrationAuditVerdict.QUOTA_BLOCKED,
                detail = "Webhook cap reached ($tenantCount/${plan.maxWebhooks}) on ${plan.badge}",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked(
                reason = "${plan.displayName} supports up to ${plan.maxWebhooks} webhook(s). Upgrade to add more.",
                verdict = IntegrationAuditVerdict.QUOTA_BLOCKED
            )
        }

        val webhookId = "wh_${UUID.randomUUID().toString().take(8)}"
        val plainSecret = IntegrationSecurityCodec.generateWebhookSigningSecret()
        val encryptedEnvelope = integritySigner.encryptTelemetryEnvelope(
            plaintextJson = plainSecret,
            timestampMillis = nowMillis,
            nonce = webhookId,
            method = "VAULT",
            path = "/vault/$tenantId/webhooks/$webhookId"
        )
        val secretFingerprint = IntegrationSecurityCodec.sha256Hex(plainSecret).take(10)

        val record = WebhookEndpointRecord(
            webhookId = webhookId,
            tenantId = tenantId,
            name = cleanName,
            targetUrl = validUrl,
            events = selectedEvents.sortedBy { it.ordinal },
            encryptedSecretEnvelope = encryptedEnvelope,
            secretFingerprint = secretFingerprint,
            redactPii = redactPii,
            enabled = true,
            createdAtMillis = nowMillis
        )

        dataStore.edit { prefs ->
            prefs[Keys.WEBHOOKS_JSON] = encodeWebhooks(currentWebhooks + record)
        }

        appendAudit(
            action = "WEBHOOK_CREATED",
            actor = "owner:$tenantId",
            resourceId = webhookId,
            verdict = IntegrationAuditVerdict.ALLOWED,
            detail = "Created encrypted webhook '$cleanName' (events=${selectedEvents.size}, piiRedact=$redactPii)",
            timestampMillis = nowMillis
        )
        IntegrationActionResult.Success(
            data = CreatedWebhookBundle(record = record, plainSigningSecret = plainSecret),
            message = "Webhook '$cleanName' created with encrypted signing secret."
        )
    }

    suspend fun setWebhookEnabled(
        webhookId: String,
        enabled: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): IntegrationActionResult<WebhookEndpointRecord> = mutationMutex.withLock {
        val current = decodeWebhooks(dataStore.data.first()[Keys.WEBHOOKS_JSON])
        val target = current.firstOrNull { it.webhookId == webhookId && it.tenantId == tenantId }
            ?: return IntegrationActionResult.Blocked("Webhook not found for tenant.", IntegrationAuditVerdict.TENANT_DENIED)
        val updated = target.copy(enabled = enabled)
        dataStore.edit { prefs ->
            prefs[Keys.WEBHOOKS_JSON] = encodeWebhooks(current.map { if (it.webhookId == webhookId) updated else it })
        }
        appendAudit(
            action = if (enabled) "WEBHOOK_RESUMED" else "WEBHOOK_PAUSED",
            actor = "owner:$tenantId",
            resourceId = webhookId,
            verdict = IntegrationAuditVerdict.ALLOWED,
            detail = "Webhook '${updated.name}' set enabled=$enabled",
            timestampMillis = nowMillis
        )
        IntegrationActionResult.Success(updated, if (enabled) "Webhook resumed." else "Webhook paused.")
    }

    suspend fun deleteWebhook(
        webhookId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): IntegrationActionResult<String> = mutationMutex.withLock {
        val current = decodeWebhooks(dataStore.data.first()[Keys.WEBHOOKS_JSON])
        val target = current.firstOrNull { it.webhookId == webhookId && it.tenantId == tenantId }
            ?: return IntegrationActionResult.Blocked("Webhook not found for tenant.", IntegrationAuditVerdict.TENANT_DENIED)
        dataStore.edit { prefs ->
            prefs[Keys.WEBHOOKS_JSON] = encodeWebhooks(current.filterNot { it.webhookId == webhookId })
        }
        appendAudit(
            action = "WEBHOOK_DELETED",
            actor = "owner:$tenantId",
            resourceId = webhookId,
            verdict = IntegrationAuditVerdict.KEY_REVOKED,
            detail = "Deleted webhook '${target.name}' and purged encrypted secret envelope",
            timestampMillis = nowMillis
        )
        IntegrationActionResult.Success(webhookId, "Webhook '${target.name}' deleted.")
    }

    /**
     * Signs a PII-redacted test event using the envelope-decrypted webhook secret, verifies
     * HMAC-SHA256 + replay protection, optionally dispatches over HTTPS, meters 1 event,
     * and appends a hash-chained audit record.
     */
    suspend fun sendSignedTestWebhook(
        webhookId: String,
        dispatchOverNetwork: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): IntegrationActionResult<WebhookDeliveryOutcome> = mutationMutex.withLock {
        val current = decodeWebhooks(dataStore.data.first()[Keys.WEBHOOKS_JSON])
        val webhook = current.firstOrNull { it.webhookId == webhookId && it.tenantId == tenantId }
            ?: return IntegrationActionResult.Blocked("Webhook not found for tenant.", IntegrationAuditVerdict.TENANT_DENIED)
        if (!webhook.enabled) {
            return IntegrationActionResult.Blocked("Webhook is paused. Resume it before testing.", IntegrationAuditVerdict.SCOPE_DENIED)
        }

        val usage = getCurrentMonthlyUsage(nowMillis)
        if (!usage.canConsume(1)) {
            appendAudit(
                action = "METERED_QUOTA_BLOCKED",
                actor = "owner:$tenantId",
                resourceId = webhookId,
                verdict = IntegrationAuditVerdict.QUOTA_BLOCKED,
                detail = "Monthly event cap reached (${usage.totalMeteredEvents}/${usage.allowance}) on ${usage.planTier.badge}",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked(
                reason = "Monthly quota exhausted (${usage.totalMeteredEvents}/${usage.allowance}). Upgrade plan or enable metered overage.",
                verdict = IntegrationAuditVerdict.QUOTA_BLOCKED
            )
        }

        val decryptedSecret = runCatching {
            integritySigner.decryptTelemetryEnvelope(
                envelope = webhook.encryptedSecretEnvelope,
                timestampMillis = webhook.createdAtMillis,
                nonce = webhook.webhookId,
                method = "VAULT",
                path = "/vault/$tenantId/webhooks/${webhook.webhookId}"
            )
        }.getOrElse {
            appendAudit(
                action = "VAULT_DECRYPT_FAILED",
                actor = "owner:$tenantId",
                resourceId = webhookId,
                verdict = IntegrationAuditVerdict.SIGNATURE_REJECTED,
                detail = "Envelope decryption failed (key rotated or tenant mismatch)",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked(
                "Could not decrypt webhook secret from vault. Recreate the webhook after key rotation.",
                IntegrationAuditVerdict.SIGNATURE_REJECTED
            )
        }

        val eventType = webhook.events.firstOrNull() ?: WebhookEventType.SPEEDTEST_COMPLETED
        val deliveryId = "dlv_${UUID.randomUUID().toString().take(10)}"
        val idempotencyKey = "idem_${UUID.randomUUID().toString().take(12)}"
        val rawNetworkLabel = if (webhook.redactPii) {
            "${PiiRedactor.redactSsid("Office-WiFi-5G")} (${PiiRedactor.redactText("192.168.1.42")})"
        } else {
            "PulseNet Verified Probe"
        }
        val payloadJson = """{"event":"${eventType.wireName}","tenantId":"$tenantId","deliveryId":"$deliveryId","timestampMillis":$nowMillis,"downloadMbps":312.4,"uploadMbps":148.9,"pingMs":11.2,"bufferbloatGrade":"A","networkLabel":"$rawNetworkLabel","piiRedacted":${webhook.redactPii}}"""

        val signedEnvelope = IntegrationSecurityCodec.signWebhookPayload(
            deliveryId = deliveryId,
            idempotencyKey = idempotencyKey,
            tenantId = tenantId,
            eventType = eventType,
            payloadJson = payloadJson,
            signingSecret = decryptedSecret,
            timestampMillis = nowMillis
        )

        val verifyResult = IntegrationSecurityCodec.verifyWebhookSignature(
            signatureHeader = signedEnvelope.signatureHeader,
            idempotencyKey = signedEnvelope.idempotencyKey,
            tenantId = tenantId,
            eventType = eventType,
            payloadJson = payloadJson,
            signingSecret = decryptedSecret,
            seenIdempotencyKeys = seenWebhookIdempotencyKeys,
            nowMillis = nowMillis
        )
        if (!verifyResult.valid) {
            return IntegrationActionResult.Blocked(verifyResult.reason, IntegrationAuditVerdict.SIGNATURE_REJECTED)
        }
        recordIdempotencyKey(idempotencyKey)

        var httpStatus: Int? = null
        var statusLabel = "HMAC-SHA256 Verified (Dry-Run)"
        var delivered = true
        if (dispatchOverNetwork && okHttpClient != null) {
            val networkOutcome = dispatchSignedWebhookHttp(webhook.targetUrl, signedEnvelope)
            httpStatus = networkOutcome.first
            delivered = networkOutcome.second
            statusLabel = networkOutcome.third
        }

        incrementMeteredUsage(webhookDelta = 1, nowMillis = nowMillis)
        val updatedWebhook = webhook.copy(
            lastDeliveryStatus = statusLabel,
            lastDeliveryAtMillis = nowMillis
        )
        dataStore.edit { prefs ->
            prefs[Keys.WEBHOOKS_JSON] = encodeWebhooks(current.map { if (it.webhookId == webhookId) updatedWebhook else it })
        }

        appendAudit(
            action = "WEBHOOK_SIGNED_DELIVERY",
            actor = "owner:$tenantId",
            resourceId = webhookId,
            verdict = IntegrationAuditVerdict.SIGNATURE_VERIFIED,
            detail = "Event=${eventType.wireName} sig=${signedEnvelope.signatureHex.take(12)} status=$statusLabel",
            timestampMillis = nowMillis
        )
        IntegrationActionResult.Success(
            data = WebhookDeliveryOutcome(
                delivered = delivered,
                signatureVerified = true,
                httpStatusCode = httpStatus,
                summary = "$statusLabel • sig ${signedEnvelope.signatureHex.take(12)}...",
                envelope = signedEnvelope
            ),
            message = "Signed webhook event metered & verified (${signedEnvelope.signatureHex.take(12)}...)."
        )
    }

    suspend fun verifyReplayRejection(
        envelope: SignedWebhookEnvelope,
        webhookId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): WebhookVerificationResult {
        val webhook = decodeWebhooks(dataStore.data.first()[Keys.WEBHOOKS_JSON])
            .firstOrNull { it.webhookId == webhookId && it.tenantId == tenantId }
            ?: return WebhookVerificationResult(false, "Webhook not found.")
        val secret = runCatching {
            integritySigner.decryptTelemetryEnvelope(
                envelope = webhook.encryptedSecretEnvelope,
                timestampMillis = webhook.createdAtMillis,
                nonce = webhook.webhookId,
                method = "VAULT",
                path = "/vault/$tenantId/webhooks/${webhook.webhookId}"
            )
        }.getOrElse { return WebhookVerificationResult(false, "Vault secret unavailable.") }

        val result = IntegrationSecurityCodec.verifyWebhookSignature(
            signatureHeader = envelope.signatureHeader,
            idempotencyKey = envelope.idempotencyKey,
            tenantId = envelope.tenantId,
            eventType = envelope.eventType,
            payloadJson = envelope.payloadJson,
            signingSecret = secret,
            seenIdempotencyKeys = seenWebhookIdempotencyKeys,
            nowMillis = nowMillis
        )
        if (!result.valid) {
            appendAudit(
                action = "WEBHOOK_REPLAY_BLOCKED",
                actor = "verifier:$tenantId",
                resourceId = webhookId,
                verdict = IntegrationAuditVerdict.SIGNATURE_REJECTED,
                detail = result.reason,
                timestampMillis = nowMillis
            )
        }
        return result
    }

    suspend fun updateComplianceSettings(
        region: DataResidencyRegion,
        cmekKeyId: String,
        overageOptInEnabled: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): IntegrationActionResult<IntegrationComplianceSettings> = mutationMutex.withLock {
        val plan = currentPlanTier(nowMillis)
        val cleanCmek = cmekKeyId.trim().take(128)
        if ((region != DataResidencyRegion.ASIA_SOUTH1 || cleanCmek.isNotEmpty()) && !plan.supportsCmekAndResidency) {
            appendAudit(
                action = "COMPLIANCE_GATE_BLOCKED",
                actor = "owner:$tenantId",
                resourceId = region.regionCode,
                verdict = IntegrationAuditVerdict.SCOPE_DENIED,
                detail = "Enterprise tier required for custom residency / CMEK",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked(
                reason = "Custom data residency and CMEK key binding require Enterprise Monthly.",
                verdict = IntegrationAuditVerdict.SCOPE_DENIED
            )
        }
        if (overageOptInEnabled && !plan.allowOverageBilling) {
            return IntegrationActionResult.Blocked(
                reason = "Metered overage continuation requires Pro or Enterprise.",
                verdict = IntegrationAuditVerdict.QUOTA_BLOCKED
            )
        }

        val updated = IntegrationComplianceSettings(
            dataResidencyRegion = region,
            cmekKeyId = cleanCmek,
            overageOptInEnabled = overageOptInEnabled
        )
        dataStore.edit { prefs ->
            prefs[Keys.RESIDENCY_REGION] = region.regionCode
            prefs[Keys.CMEK_KEY_ID] = cleanCmek
            prefs[Keys.OVERAGE_OPT_IN] = overageOptInEnabled
        }
        appendAudit(
            action = "COMPLIANCE_SETTINGS_UPDATED",
            actor = "owner:$tenantId",
            resourceId = region.regionCode,
            verdict = IntegrationAuditVerdict.ALLOWED,
            detail = "Residency=${region.regionCode}, cmekConfigured=${cleanCmek.isNotEmpty()}, overageOptIn=$overageOptInEnabled",
            timestampMillis = nowMillis
        )
        IntegrationActionResult.Success(updated, "Compliance & metering settings saved.")
    }

    suspend fun recordMeteredApiCall(
        units: Int = 1,
        nowMillis: Long = System.currentTimeMillis()
    ): IntegrationActionResult<MonthlyMeteredUsage> = mutationMutex.withLock {
        val safeUnits = units.coerceIn(1, 500)
        val usage = getCurrentMonthlyUsage(nowMillis)
        if (!usage.canConsume(safeUnits)) {
            appendAudit(
                action = "API_METER_QUOTA_BLOCKED",
                actor = "owner:$tenantId",
                resourceId = usage.monthKey,
                verdict = IntegrationAuditVerdict.QUOTA_BLOCKED,
                detail = "Blocked $safeUnits metered unit(s) at ${usage.totalMeteredEvents}/${usage.allowance}",
                timestampMillis = nowMillis
            )
            return IntegrationActionResult.Blocked(
                reason = "Monthly metered event quota reached (${usage.totalMeteredEvents}/${usage.allowance}).",
                verdict = IntegrationAuditVerdict.QUOTA_BLOCKED
            )
        }
        incrementMeteredUsage(apiCallDelta = safeUnits, nowMillis = nowMillis)
        val updated = getCurrentMonthlyUsage(nowMillis)
        IntegrationActionResult.Success(updated, "Metered $safeUnits integration event(s).")
    }

    suspend fun verifyAuditChainIntegrity(): Boolean {
        val oldestFirst = auditLedgerDao.getAllOldestFirst().map { it.toDomain() }
        return IntegrationSecurityCodec.verifyAuditChain(oldestFirst)
    }

    private suspend fun dispatchSignedWebhookHttp(
        targetUrl: String,
        envelope: SignedWebhookEnvelope
    ): Triple<Int?, Boolean, String> = withContext(Dispatchers.IO) {
        val client = okHttpClient ?: return@withContext Triple(null, true, "HMAC-SHA256 Verified (Dry-Run)")
        runCatching {
            val req = Request.Builder()
                .url(targetUrl)
                .post(envelope.payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("X-PulseNet-Signature", envelope.signatureHeader)
                .header("X-PulseNet-Delivery-Id", envelope.deliveryId)
                .header("X-PulseNet-Idempotency-Key", envelope.idempotencyKey)
                .header("X-PulseNet-Tenant-Id", envelope.tenantId)
                .header("X-PulseNet-Event", envelope.eventType.wireName)
                .build()
            client.newCall(req).execute().use { res ->
                val ok = res.isSuccessful
                val label = if (ok) "HTTP ${res.code} Delivered" else "HTTP ${res.code} Rejected"
                Triple(res.code, ok, label)
            }
        }.getOrElse { err ->
            Triple(null, false, "Network unavailable (${err.javaClass.simpleName}) • Signature verified locally")
        }
    }

    private suspend fun incrementMeteredUsage(
        webhookDelta: Int = 0,
        apiCallDelta: Int = 0,
        syncedRecordsDelta: Int = 0,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val month = currentMonthKey(nowMillis)
        dataStore.edit { prefs ->
            val sameMonth = prefs[Keys.USAGE_MONTH_KEY] == month
            val prevWebhooks = if (sameMonth) (prefs[Keys.USAGE_WEBHOOKS] ?: 0) else 0
            val prevApi = if (sameMonth) (prefs[Keys.USAGE_API_CALLS] ?: 0) else 0
            val prevRecords = if (sameMonth) (prefs[Keys.USAGE_SYNCED_RECORDS] ?: 0) else 0
            prefs[Keys.USAGE_MONTH_KEY] = month
            prefs[Keys.USAGE_WEBHOOKS] = prevWebhooks + webhookDelta
            prefs[Keys.USAGE_API_CALLS] = prevApi + apiCallDelta
            prefs[Keys.USAGE_SYNCED_RECORDS] = prevRecords + syncedRecordsDelta
        }
    }

    private suspend fun appendAudit(
        action: String,
        actor: String,
        resourceId: String,
        verdict: IntegrationAuditVerdict,
        detail: String,
        timestampMillis: Long
    ) {
        val prevHash = auditLedgerDao.getLatest()?.entryHash ?: IntegrationSecurityCodec.GENESIS_CHAIN_HASH
        val redactedDetail = PiiRedactor.redactText(detail).take(240)
        val entryHash = IntegrationSecurityCodec.computeAuditChainHash(
            tenantId = tenantId,
            action = action,
            actor = actor,
            resourceId = resourceId,
            verdict = verdict,
            redactedDetail = redactedDetail,
            timestampMillis = timestampMillis,
            prevEntryHash = prevHash
        )
        auditLedgerDao.append(
            IntegrationAuditLedgerEntity(
                tenantId = tenantId,
                action = action,
                actor = actor,
                resourceId = resourceId,
                verdict = verdict.name,
                redactedDetail = redactedDetail,
                timestampMillis = timestampMillis,
                prevEntryHash = prevHash,
                entryHash = entryHash
            )
        )
    }

    private fun recordIdempotencyKey(key: String) {
        seenWebhookIdempotencyKeys.add(key)
        if (seenWebhookIdempotencyKeys.size > 512) {
            val iterator = seenWebhookIdempotencyKeys.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }

    private fun decodeWebhooks(raw: String?): List<WebhookEndpointRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(WebhookEndpointRecord.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    private fun encodeWebhooks(items: List<WebhookEndpointRecord>): String =
        json.encodeToString(ListSerializer(WebhookEndpointRecord.serializer()), items)

    private fun decodeApiKeys(raw: String?): List<ScopedApiKeyRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(ScopedApiKeyRecord.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    private fun encodeApiKeys(items: List<ScopedApiKeyRecord>): String =
        json.encodeToString(ListSerializer(ScopedApiKeyRecord.serializer()), items)

    companion object {
        private const val ONE_HOUR_MILLIS = 60L * 60L * 1000L

        fun currentMonthKey(nowMillis: Long = System.currentTimeMillis()): String {
            val sdf = SimpleDateFormat("yyyy-MM", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(Date(nowMillis))
        }
    }
}
