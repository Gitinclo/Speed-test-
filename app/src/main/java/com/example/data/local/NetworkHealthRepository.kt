package com.example.data.local

import com.example.domain.model.NetworkHealthLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class NetworkHealthRepository(private val dao: NetworkHealthDao) {

    fun observeRecentLogs(limit: Int = 100): Flow<List<NetworkHealthLog>> =
        dao.observeRecentLogs(limit).map { entities -> entities.map { it.toDomain() } }

    fun observeLatestLog(): Flow<NetworkHealthLog?> =
        dao.observeLatestLog().map { it?.toDomain() }

    suspend fun logHealth(entry: NetworkHealthLog): Long =
        dao.insert(NetworkHealthLogEntity.fromDomain(entry))

    suspend fun pruneOlderThan(cutoffMillis: Long) {
        dao.deleteOlderThan(cutoffMillis)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}
