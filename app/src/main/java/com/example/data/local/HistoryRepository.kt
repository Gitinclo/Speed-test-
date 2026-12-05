package com.example.data.local

import com.example.domain.model.SpeedTestRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class HistoryRepository(private val dao: SpeedTestDao) {

    fun observeAllRecords(): Flow<List<SpeedTestRecord>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    fun observeLatestRecord(): Flow<SpeedTestRecord?> =
        dao.observeLatest().map { it?.toDomain() }

    suspend fun getRecordsAfterTimestamp(
        afterTimestampMillis: Long,
        limit: Int = 50
    ): List<SpeedTestRecord> =
        dao.getAfterTimestamp(afterTimestampMillis, limit).map { it.toDomain() }

    suspend fun saveRecord(record: SpeedTestRecord): Long =
        dao.insert(SpeedTestRecordEntity.fromDomain(record))

    suspend fun deleteRecord(id: Long) = dao.deleteById(id)

    suspend fun clearAll() = dao.clearAll()
}
