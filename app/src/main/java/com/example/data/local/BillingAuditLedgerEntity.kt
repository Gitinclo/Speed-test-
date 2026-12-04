package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.subscription.AuditVerdict
import com.example.domain.subscription.BillingAuditRecord

/**
 * Append-only Room v5 table storing an immutable, PII-redacted ledger of all subscription
 * transitions, duplicate replays, stale rejections, sweeper reconciliations, and quota blocks.
 */
@Entity(
    tableName = "billing_audit_ledger",
    indices = [
        Index(value = ["timestampMillis"]),
        Index(value = ["idempotencyKey"])
    ]
)
data class BillingAuditLedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val idempotencyKey: String,
    val correlationId: String,
    val eventType: String,
    val verdict: String,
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
    fun toDomain(): BillingAuditRecord = BillingAuditRecord(
        id = id,
        idempotencyKey = idempotencyKey,
        correlationId = correlationId,
        eventType = eventType,
        verdict = runCatching { AuditVerdict.valueOf(verdict) }.getOrDefault(AuditVerdict.APPLIED),
        fromStatus = fromStatus,
        toStatus = toStatus,
        tier = tier,
        planVersion = planVersion,
        amountMinor = amountMinor,
        taxMinor = taxMinor,
        currencyCode = currencyCode,
        source = source,
        redactedTokenHash = redactedTokenHash,
        redactedNote = redactedNote,
        timestampMillis = timestampMillis
    )
}
