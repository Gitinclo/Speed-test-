package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface IntegrationAuditLedgerDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun append(entry: IntegrationAuditLedgerEntity): Long

    @Query("SELECT * FROM integration_audit_ledger ORDER BY id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<IntegrationAuditLedgerEntity>>

    @Query("SELECT * FROM integration_audit_ledger ORDER BY id ASC")
    suspend fun getAllOldestFirst(): List<IntegrationAuditLedgerEntity>

    @Query("SELECT * FROM integration_audit_ledger ORDER BY id DESC LIMIT 1")
    suspend fun getLatest(): IntegrationAuditLedgerEntity?

    @Query("SELECT COUNT(*) FROM integration_audit_ledger")
    suspend fun count(): Int
}
