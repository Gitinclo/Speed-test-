package com.example.domain.integrations

import com.example.domain.security.EncryptedPayloadEnvelope
import com.example.domain.security.PiiRedactor
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.MoneyMinorUnits
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Monetization tier mapped strictly from PulseNet's recurring entitlements (never Lifetime Pass).
 */
enum class IntegrationPlanTier(
    val displayName: String,
    val badge: String,
    val maxWebhooks: Int,
    val maxApiKeys: Int,
    val maxKeyTtlHours: Int,
    val monthlyEventAllowance: Int,
    val rateLimitPerMinute: Int,
    val overagePer100EventsMinor: Long,
    val allowOverageBilling: Boolean,
    val supportsCmekAndResidency: Boolean,
    val allowedScopes: Set<IntegrationScope>
) {
    STARTER(
        displayName = "Starter (Free)",
        badge = "STARTER",
        maxWebhooks = 1,
        maxApiKeys = 1,
        maxKeyTtlHours = 24,
        monthlyEventAllowance = 250,
        rateLimitPerMinute = 30,
        overagePer100EventsMinor = 0L,
        allowOverageBilling = false,
        supportsCmekAndResidency = false,
        allowedScopes = setOf(IntegrationScope.TELEMETRY_READ, IntegrationScope.USAGE_READ)
    ),
    PRO(
        displayName = "Pro",
        badge = "PRO",
        maxWebhooks = 10,
        maxApiKeys = 5,
        maxKeyTtlHours = 24 * 30,
        monthlyEventAllowance = 10_000,
        rateLimitPerMinute = 180,
        overagePer100EventsMinor = 15L,
        allowOverageBilling = true,
        supportsCmekAndResidency = false,
        allowedScopes = setOf(
            IntegrationScope.TELEMETRY_READ,
            IntegrationScope.TELEMETRY_WRITE,
            IntegrationScope.WEBHOOKS_MANAGE,
            IntegrationScope.AUDIT_READ,
            IntegrationScope.USAGE_READ
        )
    ),
    ENTERPRISE(
        displayName = "Enterprise",
        badge = "ENTERPRISE",
        maxWebhooks = 50,
        maxApiKeys = 25,
        maxKeyTtlHours = 24 * 90,
        monthlyEventAllowance = 100_000,
        rateLimitPerMinute = 1_200,
        overagePer100EventsMinor = 10L,
        allowOverageBilling = true,
        supportsCmekAndResidency = true,
        allowedScopes = IntegrationScope.entries.toSet()
    );

    companion object {
        fun fromEntitlement(
            entitlement: EntitlementState,
            nowMillis: Long = System.currentTimeMillis()
        ): IntegrationPlanTier = when {
            entitlement.hasEnterpriseAccess(nowMillis) -> ENTERPRISE
            entitlement.hasProAccess(nowMillis) -> PRO
            else -> STARTER
        }
    }
}

@Serializable
enum class IntegrationScope(
    val wireName: String,
    val displayLabel: String
) {
    TELEMETRY_READ("telemetry:read", "Telemetry Read"),
    TELEMETRY_WRITE("telemetry:write", "Telemetry Write"),
    WEBHOOKS_MANAGE("webhooks:manage", "Manage Webhooks"),
    AUDIT_READ("audit:read", "Audit Read"),
    USAGE_READ("usage:read", "Usage Read");

    companion object {
        fun fromWireName(raw: String): IntegrationScope? =
            entries.firstOrNull { it.wireName.equals(raw.trim(), ignoreCase = true) || it.name.equals(raw.trim(), ignoreCase = true) }
    }
}

@Serializable
enum class WebhookEventType(
    val wireName: String,
    val displayLabel: String
) {
    SPEEDTEST_COMPLETED("speedtest.completed", "Speed Test Completed"),
    SLA_BREACH_DETECTED("sla.breach.detected", "SLA Breach Detected"),
    DIAGNOSTICS_COMPLETED("diagnostics.completed", "Diagnostics Finished"),
    QUOTA_THRESHOLD_REACHED("quota.threshold.reached", "Quota Alert (80% / 100%)");

    companion object {
        fun fromWireName(raw: String): WebhookEventType? =
            entries.firstOrNull { it.wireName.equals(raw.trim(), ignoreCase = true) || it.name.equals(raw.trim(), ignoreCase = true) }
    }
}

@Serializable
enum class DataResidencyRegion(
    val regionCode: String,
    val displayLabel: String
) {
    ASIA_SOUTH1("asia-south1", "Mumbai (asia-south1)"),
    ASIA_SOUTHEAST1("asia-southeast1", "Singapore (asia-southeast1)"),
    US_CENTRAL1("us-central1", "Iowa (us-central1)"),
    EUROPE_WEST1("europe-west1", "Belgium (europe-west1)");

    companion object {
        fun fromCode(raw: String?): DataResidencyRegion =
            entries.firstOrNull { it.regionCode.equals(raw?.trim(), ignoreCase = true) } ?: ASIA_SOUTH1
    }
}

enum class IntegrationAuditVerdict(val displayLabel: String) {
    ALLOWED("Allowed"),
    QUOTA_BLOCKED("Quota Blocked"),
    SIGNATURE_VERIFIED("Signature Verified"),
    SIGNATURE_REJECTED("Signature Rejected"),
    KEY_REVOKED("Key Revoked"),
    SCOPE_DENIED("Scope Denied"),
    TENANT_DENIED("Tenant Denied")
}

@Serializable
data class ScopedApiKeyRecord(
    val keyId: String,
    val tenantId: String,
    val label: String,
    val keyPrefix: String,
    val keyHashSha256: String,
    val scopes: List<IntegrationScope>,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val lastUsedAtMillis: Long? = null,
    val revokedAtMillis: Long? = null
) {
    fun isExpired(nowMillis: Long = System.currentTimeMillis()): Boolean = nowMillis >= expiresAtMillis
    val isRevoked: Boolean get() = revokedAtMillis != null
    fun isActive(nowMillis: Long = System.currentTimeMillis()): Boolean = !isRevoked && !isExpired(nowMillis)
}

data class IssuedApiKeyBundle(
    val record: ScopedApiKeyRecord,
    val plainSecretKey: String
)

@Serializable
data class WebhookEndpointRecord(
    val webhookId: String,
    val tenantId: String,
    val name: String,
    val targetUrl: String,
    val events: List<WebhookEventType>,
    val encryptedSecretEnvelope: EncryptedPayloadEnvelope,
    val secretFingerprint: String,
    val redactPii: Boolean = true,
    val enabled: Boolean = true,
    val createdAtMillis: Long,
    val lastDeliveryStatus: String = "Not tested yet",
    val lastDeliveryAtMillis: Long? = null
)

data class CreatedWebhookBundle(
    val record: WebhookEndpointRecord,
    val plainSigningSecret: String
)

data class SignedWebhookEnvelope(
    val deliveryId: String,
    val idempotencyKey: String,
    val tenantId: String,
    val eventType: WebhookEventType,
    val timestampMillis: Long,
    val payloadJson: String,
    val signatureHeader: String,
    val signatureHex: String
)

data class WebhookVerificationResult(
    val valid: Boolean,
    val reason: String
)

data class WebhookDeliveryOutcome(
    val delivered: Boolean,
    val signatureVerified: Boolean,
    val httpStatusCode: Int?,
    val summary: String,
    val envelope: SignedWebhookEnvelope? = null
)

data class MonthlyMeteredUsage(
    val monthKey: String,
    val planTier: IntegrationPlanTier,
    val webhookDeliveries: Int = 0,
    val apiCalls: Int = 0,
    val syncedRecords: Int = 0,
    val overageOptInEnabled: Boolean = false
) {
    val totalMeteredEvents: Int
        get() = webhookDeliveries + apiCalls + syncedRecords

    val allowance: Int
        get() = planTier.monthlyEventAllowance

    val usageRatio: Float
        get() = if (allowance <= 0) 1f else (totalMeteredEvents.toFloat() / allowance.toFloat()).coerceIn(0f, 1.5f)

    val percentUsed: Int
        get() = if (allowance <= 0) 100 else ((totalMeteredEvents * 100L) / allowance).toInt().coerceAtLeast(0)

    val isSoftWarning: Boolean
        get() = percentUsed >= 80 && !isQuotaExceeded

    val isQuotaExceeded: Boolean
        get() = totalMeteredEvents >= allowance

    val overageEvents: Int
        get() = (totalMeteredEvents - allowance).coerceAtLeast(0)

    val estimatedOverageCost: MoneyMinorUnits
        get() {
            if (overageEvents <= 0 || !planTier.allowOverageBilling || planTier.overagePer100EventsMinor <= 0L) {
                return MoneyMinorUnits(0L, MoneyMinorUnits.DEFAULT_CURRENCY)
            }
            val blocksOf100 = (overageEvents + 99) / 100
            return MoneyMinorUnits(
                amountMinor = blocksOf100.toLong() * planTier.overagePer100EventsMinor,
                currencyCode = MoneyMinorUnits.DEFAULT_CURRENCY
            )
        }

    fun canConsume(units: Int = 1): Boolean {
        val nextTotal = totalMeteredEvents + units.coerceAtLeast(1)
        return nextTotal <= allowance || (planTier.allowOverageBilling && overageOptInEnabled)
    }
}

data class IntegrationAuditRecord(
    val id: Long = 0L,
    val tenantId: String,
    val action: String,
    val actor: String,
    val resourceId: String,
    val verdict: IntegrationAuditVerdict,
    val redactedDetail: String,
    val timestampMillis: Long,
    val prevEntryHash: String,
    val entryHash: String
)

data class IntegrationComplianceSettings(
    val dataResidencyRegion: DataResidencyRegion = DataResidencyRegion.ASIA_SOUTH1,
    val cmekKeyId: String = "",
    val overageOptInEnabled: Boolean = false
)

sealed interface IntegrationActionResult<out T> {
    data class Success<T>(val data: T, val message: String) : IntegrationActionResult<T>
    data class Blocked(val reason: String, val verdict: IntegrationAuditVerdict) : IntegrationActionResult<Nothing>
}

/**
 * Pure cryptographic and deterministic metering primitives for PulseNet's Integrations Engine.
 * Provides HMAC-SHA256 webhook signing, 5-minute replay-window verification, constant-time
 * comparison, scoped key hashing, and SHA-256 hash-chain audit integrity verification.
 */
object IntegrationSecurityCodec {
    const val REPLAY_WINDOW_MILLIS = 5L * 60L * 1000L
    const val GENESIS_CHAIN_HASH = "0000000000000000000000000000000000000000000000000000000000000000"
    private const val HMAC_SHA256 = "HmacSHA256"
    private val secureRandom = SecureRandom()

    fun generateRandomSecretHex(bytes: Int = 32): String {
        val buf = ByteArray(bytes)
        secureRandom.nextBytes(buf)
        return buf.joinToString("") { b -> String.format(Locale.US, "%02x", b.toInt() and 0xFF) }
    }

    fun generateScopedApiKey(): Pair<String, String> {
        val rawToken = "pn_live_${generateRandomSecretHex(24)}"
        val prefix = rawToken.take(16)
        return rawToken to prefix
    }

    fun generateWebhookSigningSecret(): String = "whsec_${generateRandomSecretHex(24)}"

    fun sha256Hex(input: String): String = PiiRedactor.sha256Hex(input)

    fun computeHmacSha256Hex(canonical: String, secret: String): String {
        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), HMAC_SHA256))
        val digest = mac.doFinal(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { b -> String.format(Locale.US, "%02x", b.toInt() and 0xFF) }
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    fun signWebhookPayload(
        deliveryId: String,
        idempotencyKey: String,
        tenantId: String,
        eventType: WebhookEventType,
        payloadJson: String,
        signingSecret: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): SignedWebhookEnvelope {
        val canonical = "$timestampMillis.$idempotencyKey.$tenantId.${eventType.wireName}.$payloadJson"
        val sigHex = computeHmacSha256Hex(canonical, signingSecret)
        return SignedWebhookEnvelope(
            deliveryId = deliveryId,
            idempotencyKey = idempotencyKey,
            tenantId = tenantId,
            eventType = eventType,
            timestampMillis = timestampMillis,
            payloadJson = payloadJson,
            signatureHeader = "t=$timestampMillis,v1=$sigHex",
            signatureHex = sigHex
        )
    }

    fun verifyWebhookSignature(
        signatureHeader: String,
        idempotencyKey: String,
        tenantId: String,
        eventType: WebhookEventType,
        payloadJson: String,
        signingSecret: String,
        seenIdempotencyKeys: Set<String> = emptySet(),
        nowMillis: Long = System.currentTimeMillis(),
        maxSkewMillis: Long = REPLAY_WINDOW_MILLIS
    ): WebhookVerificationResult {
        if (idempotencyKey.isBlank()) {
            return WebhookVerificationResult(false, "Missing webhook idempotency key.")
        }
        if (idempotencyKey in seenIdempotencyKeys) {
            return WebhookVerificationResult(false, "Replay detected: duplicate idempotency key.")
        }
        val parts = signatureHeader.split(",").associate { segment ->
            val idx = segment.indexOf('=')
            if (idx <= 0) "" to "" else segment.substring(0, idx).trim() to segment.substring(idx + 1).trim()
        }
        val ts = parts["t"]?.toLongOrNull()
            ?: return WebhookVerificationResult(false, "Malformed signature timestamp.")
        val presentedSig = parts["v1"].orEmpty()
        if (presentedSig.length != 64) {
            return WebhookVerificationResult(false, "Malformed HMAC-SHA256 signature digest.")
        }
        val skew = kotlin.math.abs(nowMillis - ts)
        if (skew > maxSkewMillis) {
            return WebhookVerificationResult(false, "Webhook timestamp outside 5-minute replay window.")
        }
        val canonical = "$ts.$idempotencyKey.$tenantId.${eventType.wireName}.$payloadJson"
        val expectedSig = computeHmacSha256Hex(canonical, signingSecret)
        if (!constantTimeEquals(presentedSig.lowercase(Locale.US), expectedSig.lowercase(Locale.US))) {
            return WebhookVerificationResult(false, "HMAC-SHA256 signature mismatch.")
        }
        return WebhookVerificationResult(true, "HMAC-SHA256 signature and replay window verified.")
    }

    fun computeAuditChainHash(
        tenantId: String,
        action: String,
        actor: String,
        resourceId: String,
        verdict: IntegrationAuditVerdict,
        redactedDetail: String,
        timestampMillis: Long,
        prevEntryHash: String
    ): String {
        val canonical = listOf(
            prevEntryHash,
            tenantId,
            action,
            actor,
            resourceId,
            verdict.name,
            redactedDetail,
            timestampMillis.toString()
        ).joinToString("|")
        return sha256Hex(canonical)
    }

    /**
     * Verifies an ordered (oldest-to-newest) list of audit ledger entries form an unbroken SHA-256 chain.
     */
    fun verifyAuditChain(entriesOldestFirst: List<IntegrationAuditRecord>): Boolean {
        var expectedPrev = GENESIS_CHAIN_HASH
        for (entry in entriesOldestFirst) {
            if (!constantTimeEquals(entry.prevEntryHash, expectedPrev)) {
                return false
            }
            val recomputed = computeAuditChainHash(
                tenantId = entry.tenantId,
                action = entry.action,
                actor = entry.actor,
                resourceId = entry.resourceId,
                verdict = entry.verdict,
                redactedDetail = entry.redactedDetail,
                timestampMillis = entry.timestampMillis,
                prevEntryHash = entry.prevEntryHash
            )
            if (!constantTimeEquals(entry.entryHash, recomputed)) {
                return false
            }
            expectedPrev = entry.entryHash
        }
        return true
    }
}
