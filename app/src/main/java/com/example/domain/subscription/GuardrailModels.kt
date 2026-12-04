package com.example.domain.subscription

/**
 * Verdict recorded in the append-only Room v5 Billing & Guardrail Audit Ledger.
 */
enum class AuditVerdict(val label: String) {
    APPLIED("Applied"),
    DUPLICATE_IGNORED("Duplicate Ignored"),
    STALE_REJECTED("Stale Rejected"),
    ILLEGAL_TRANSITION("Illegal Blocked"),
    SWEEPER_EXPIRED("Sweeper Expired"),
    QUOTA_BLOCKED("Quota Blocked"),
    DOUBLE_SUB_BLOCKED("Double-Sub Guard"),
    OFFLINE_GRACE_LOCKED("Offline Grace Lock")
}

/**
 * Immutable domain model representing a single entry in the append-only audit ledger.
 */
data class BillingAuditRecord(
    val id: Long = 0L,
    val idempotencyKey: String,
    val correlationId: String,
    val eventType: String,
    val verdict: AuditVerdict,
    val fromStatus: String,
    val toStatus: String,
    val tier: String,
    val planVersion: String,
    val amountMinor: Long,
    val taxMinor: Long,
    val currencyCode: String,
    val source: String,
    val redactedTokenHash: String,
    val redactedNote: String,
    val timestampMillis: Long
) {
    val money: MoneyMinorUnits
        get() = MoneyMinorUnits(amountMinor, currencyCode)

    val taxMoney: MoneyMinorUnits
        get() = MoneyMinorUnits(taxMinor, currencyCode)
}

/**
 * Live snapshot of PulseNet's on-device guardrail health, resource quotas, and cryptographic signing status.
 */
data class GuardrailHealthSnapshot(
    val dailyBackgroundRunsUsed: Int = 0,
    val dailyBackgroundRunsLimit: Int = DEFAULT_DAILY_BACKGROUND_RUN_CAP,
    val exportsUsedLastHour: Int = 0,
    val exportsLimitPerHour: Int = DEFAULT_HOURLY_EXPORT_LIMIT,
    val exportCooldownSeconds: Int = 0,
    val lastSweeperRunMillis: Long = 0L,
    val lastSweeperResult: String = "Ready",
    val totalAuditEntries: Int = 0,
    val signingKeyFingerprint: String = "",
    val piiRedactionActive: Boolean = true
) {
    val dailyRunQuotaRemaining: Int
        get() = (dailyBackgroundRunsLimit - dailyBackgroundRunsUsed).coerceAtLeast(0)

    val exportQuotaRemaining: Int
        get() = (exportsLimitPerHour - exportsUsedLastHour).coerceAtLeast(0)

    companion object {
        const val DEFAULT_DAILY_BACKGROUND_RUN_CAP = 96
        const val DEFAULT_HOURLY_EXPORT_LIMIT = 10
        const val EXPORT_WINDOW_MILLIS = 60L * 60L * 1000L
    }
}

sealed interface QuotaDecision {
    data class Allowed(val usedCount: Int, val limit: Int) : QuotaDecision
    data class Blocked(
        val reason: String,
        val usedCount: Int,
        val limit: Int,
        val retryAfterSeconds: Int = 0
    ) : QuotaDecision
}
