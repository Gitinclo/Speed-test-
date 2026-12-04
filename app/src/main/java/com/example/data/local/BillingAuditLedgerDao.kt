package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Append-only DAO for [BillingAuditLedgerEntity].
 * Intentionally exposes only INSERT and read-only SELECT queries to preserve financial
 * and security audit immutability (no UPDATE or DELETE mutations).
 */
@Dao
interface BillingAuditLedgerDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun append(entry: BillingAuditLedgerEntity): Long

    @Query("SELECT * FROM billing_audit_ledger ORDER BY id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<BillingAuditLedgerEntity>>

    @Query("SELECT * FROM billing_audit_ledger ORDER BY id DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<BillingAuditLedgerEntity>

    @Query("SELECT COUNT(*) FROM billing_audit_ledger")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM billing_audit_ledger")
    suspend fun getTotalCount(): Int
}
