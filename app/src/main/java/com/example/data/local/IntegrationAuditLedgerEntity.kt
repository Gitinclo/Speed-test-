package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.integrations.IntegrationAuditRecord
import com.example.domain.integrations.IntegrationAuditVerdict

/**
 * Append-only Room v7 table storing a tamper-evident, SHA-256 hash-chained, PII-redacted
 * compliance audit trail of all integration key, webhook, quota, and vault operations.
 */
@Entity(
    tableName = "integration_audit_ledger",
    indices = [
        Index(value = ["timestampMillis"]),
        Index(value = ["tenantId"])
    ]
)
data class IntegrationAuditLedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val tenantId: String,
    val action: String,
    val actor: String,
    val resourceId: String,
    val verdict: String,
    val redactedDetail: String,
    val timestampMillis: Long,
    val prevEntryHash: String,
    val entryHash: String
) {
    fun toDomain(): IntegrationAuditRecord = IntegrationAuditRecord(
        id = id,
        tenantId = tenantId,
        action = action,
        actor = actor,
        resourceId = resourceId,
        verdict = runCatching { IntegrationAuditVerdict.valueOf(verdict) }
            .getOrDefault(IntegrationAuditVerdict.ALLOWED),
        redactedDetail = redactedDetail,
        timestampMillis = timestampMillis,
        prevEntryHash = prevEntryHash,
        entryHash = entryHash
    )
}
