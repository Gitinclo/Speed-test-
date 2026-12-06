package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NetworkHealthDao {
    @Query("SELECT * FROM network_health_logs ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 100): Flow<List<NetworkHealthLogEntity>>

    @Query("SELECT * FROM network_health_logs ORDER BY timestampMillis DESC LIMIT 1")
    fun observeLatestLog(): Flow<NetworkHealthLogEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: NetworkHealthLogEntity): Long

    @Query("DELETE FROM network_health_logs WHERE timestampMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query(
        "DELETE FROM network_health_logs WHERE id NOT IN " +
            "(SELECT id FROM network_health_logs ORDER BY timestampMillis DESC LIMIT :keepCount)"
    )
    suspend fun pruneExceedingLimit(keepCount: Int): Int

    @Query("DELETE FROM network_health_logs")
    suspend fun clearAll()
}
