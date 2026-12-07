package com.example.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class SpeedTestJoinedDecisionRow(
    @Embedded val record: SpeedTestRecordEntity,
    @Embedded(prefix = "dec_") val decision: TestDecisionEvaluationEntity?
)

@Dao
interface TestDecisionEvaluationDao {
    @Query("SELECT * FROM test_decision_evaluations ORDER BY evaluatedAtMillis DESC")
    fun observeAll(): Flow<List<TestDecisionEvaluationEntity>>

    @Query("SELECT * FROM test_decision_evaluations WHERE recordId = :recordId LIMIT 1")
    suspend fun getByRecordId(recordId: Long): TestDecisionEvaluationEntity?

    @Query(
        """
        SELECT r.*,
            d.recordId AS dec_recordId,
            d.overallScore AS dec_overallScore,
            d.tierGrade AS dec_tierGrade,
            d.category AS dec_category,
            d.gamingReady AS dec_gamingReady,
            d.videoCallReady AS dec_videoCallReady,
            d.streaming4kReady AS dec_streaming4kReady,
            d.slaDisputeRecommended AS dec_slaDisputeRecommended,
            d.confidencePercent AS dec_confidencePercent,
            d.summaryReason AS dec_summaryReason,
            d.recommendedAction AS dec_recommendedAction,
            d.evaluationSource AS dec_evaluationSource,
            d.modelUsed AS dec_modelUsed,
            d.evaluatedAtMillis AS dec_evaluatedAtMillis
        FROM speed_test_records r
        LEFT JOIN test_decision_evaluations d ON r.id = d.recordId
        WHERE (:verdictFilter = 'ALL'
            OR (:verdictFilter = 'GAMING_READY' AND d.gamingReady = 1)
            OR (:verdictFilter = 'CALLS_READY' AND d.videoCallReady = 1)
            OR (:verdictFilter = 'STREAMING_4K_READY' AND d.streaming4kReady = 1)
            OR (:verdictFilter = 'SLA_DISPUTE' AND d.slaDisputeRecommended = 1))
        ORDER BY
            CASE WHEN :sortBy = 'HIGHEST_SCORE' THEN COALESCE(d.overallScore, -1) END DESC,
            CASE WHEN :sortBy = 'LOWEST_SCORE' THEN COALESCE(d.overallScore, 999) END ASC,
            CASE WHEN :sortBy = 'FASTEST_DOWNLOAD' THEN r.downloadMbps END DESC,
            r.timestampMillis DESC
        """
    )
    fun observeJoinedFilteredAndSorted(
        verdictFilter: String,
        sortBy: String
    ): Flow<List<SpeedTestJoinedDecisionRow>>

    @Query("SELECT COUNT(*) FROM test_decision_evaluations WHERE slaDisputeRecommended = 1")
    fun observeSlaDisputeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TestDecisionEvaluationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<TestDecisionEvaluationEntity>)

    @Query("DELETE FROM test_decision_evaluations WHERE recordId = :recordId")
    suspend fun deleteByRecordId(recordId: Long)

    @Query("DELETE FROM test_decision_evaluations")
    suspend fun clearAll()
}
