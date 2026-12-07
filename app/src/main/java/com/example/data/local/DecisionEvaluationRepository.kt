package com.example.data.local

import com.example.data.ai.AiCopilotRepository
import com.example.domain.ai.CalibratedRubricEvaluator
import com.example.domain.ai.HistorySortOption
import com.example.domain.ai.HistoryVerdictFilter
import com.example.domain.ai.NetworkDecisionEvaluation
import com.example.domain.ai.SpeedTestWithDecision
import com.example.domain.ai.TelemetryAiRedactor
import com.example.domain.model.SpeedTestRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class DecisionEvaluationRepository(
    private val decisionDao: TestDecisionEvaluationDao,
    private val aiCopilotRepository: AiCopilotRepository? = null
) {
    fun observeEvaluationsMap(): Flow<Map<Long, NetworkDecisionEvaluation>> =
        decisionDao.observeAll().map { entities ->
            entities.associate { entity -> entity.recordId to entity.toDomain() }
        }

    fun observeJoinedFilteredAndSorted(
        verdictFilter: HistoryVerdictFilter,
        sortOption: HistorySortOption,
        promisedDownloadMbps: Double,
        slaThresholdPercent: Int
    ): Flow<List<SpeedTestWithDecision>> =
        decisionDao.observeJoinedFilteredAndSorted(
            verdictFilter = verdictFilter.name,
            sortBy = sortOption.name
        ).map { rows ->
            rows.map { row ->
                val domainRecord = row.record.toDomain()
                val decision = row.decision?.toDomain()
                    ?: CalibratedRubricEvaluator.evaluate(
                        record = domainRecord,
                        promisedDownloadMbps = promisedDownloadMbps,
                        slaThresholdPercent = slaThresholdPercent
                    )
                SpeedTestWithDecision(record = domainRecord, decision = decision)
            }
        }

    fun observeSlaDisputeCount(): Flow<Int> = decisionDao.observeSlaDisputeCount()

    suspend fun getForRecord(recordId: Long): NetworkDecisionEvaluation? =
        decisionDao.getByRecordId(recordId)?.toDomain()

    suspend fun ensureBaselineEvaluation(
        record: SpeedTestRecord,
        promisedDownloadMbps: Double = 100.0,
        slaThresholdPercent: Int = 70
    ): NetworkDecisionEvaluation {
        if (record.id <= 0L) {
            return CalibratedRubricEvaluator.evaluate(
                record = record,
                promisedDownloadMbps = promisedDownloadMbps,
                slaThresholdPercent = slaThresholdPercent
            )
        }
        val existing = decisionDao.getByRecordId(record.id)?.toDomain()
        if (existing != null) return existing

        val baseline = CalibratedRubricEvaluator.evaluate(
            record = record,
            promisedDownloadMbps = promisedDownloadMbps,
            slaThresholdPercent = slaThresholdPercent
        )
        decisionDao.upsert(TestDecisionEvaluationEntity.fromDomain(baseline))
        return baseline
    }

    suspend fun ensureBaselineEvaluations(
        records: List<SpeedTestRecord>,
        promisedDownloadMbps: Double = 100.0,
        slaThresholdPercent: Int = 70
    ) {
        val toInsert = mutableListOf<TestDecisionEvaluationEntity>()
        for (record in records) {
            if (record.id <= 0L) continue
            if (decisionDao.getByRecordId(record.id) == null) {
                val baseline = CalibratedRubricEvaluator.evaluate(
                    record = record,
                    promisedDownloadMbps = promisedDownloadMbps,
                    slaThresholdPercent = slaThresholdPercent
                )
                toInsert.add(TestDecisionEvaluationEntity.fromDomain(baseline))
            }
        }
        if (toInsert.isNotEmpty()) {
            decisionDao.upsertAll(toInsert)
        }
    }

    suspend fun saveEvaluation(evaluation: NetworkDecisionEvaluation) {
        if (evaluation.recordId > 0L) {
            decisionDao.upsert(TestDecisionEvaluationEntity.fromDomain(evaluation))
        }
    }

    /**
     * Runs live Firebase AI Logic structured scoring on redacted telemetry and persists the
     * upgraded Gemini decision in Room v8. Surfaces real AI/App Check errors transparently.
     */
    suspend fun evaluateWithGeminiAi(
        record: SpeedTestRecord,
        promisedDownloadMbps: Double = 100.0,
        slaThresholdPercent: Int = 70
    ): NetworkDecisionEvaluation {
        val repo = aiCopilotRepository
            ?: throw IllegalStateException("Firebase AI Logic repository is not configured.")
        val redacted = TelemetryAiRedactor.buildFromRecord(
            record = record,
            promisedDownloadMbps = promisedDownloadMbps,
            slaThresholdPercent = slaThresholdPercent,
            sourceLabel = "PulseNet Sort, Score & Decide Evaluation"
        )
        val evaluation = repo.evaluateNetworkDecision(
            recordId = record.id,
            context = redacted,
            promisedDownloadMbps = promisedDownloadMbps,
            slaThresholdPercent = slaThresholdPercent
        )
        if (record.id > 0L) {
            decisionDao.upsert(TestDecisionEvaluationEntity.fromDomain(evaluation))
        }
        return evaluation
    }

    suspend fun clearAll() {
        decisionDao.clearAll()
    }
}
