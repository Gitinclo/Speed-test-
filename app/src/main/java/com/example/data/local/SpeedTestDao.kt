package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SpeedTestDao {
    @Query("SELECT * FROM speed_test_records ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<SpeedTestRecordEntity>>

    @Query("SELECT * FROM speed_test_records ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 250): Flow<List<SpeedTestRecordEntity>>

    @Query("SELECT * FROM speed_test_records ORDER BY timestampMillis DESC LIMIT 1")
    fun observeLatest(): Flow<SpeedTestRecordEntity?>

    @Query("SELECT * FROM speed_test_records WHERE timestampMillis > :afterTimestampMillis ORDER BY timestampMillis ASC LIMIT :limit")
    suspend fun getAfterTimestamp(afterTimestampMillis: Long, limit: Int = 50): List<SpeedTestRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: SpeedTestRecordEntity): Long

    @Query("DELETE FROM speed_test_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM speed_test_records")
    suspend fun clearAll()
}
