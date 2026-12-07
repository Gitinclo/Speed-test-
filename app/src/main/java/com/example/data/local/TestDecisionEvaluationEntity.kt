package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.ai.DecisionTier
import com.example.domain.ai.EvaluationSource
import com.example.domain.ai.NetworkDecisionEvaluation

@Entity(
    tableName = "test_decision_evaluations",
    foreignKeys = [
        ForeignKey(
            entity = SpeedTestRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["overallScore"]),
        Index(value = ["tierGrade"]),
        Index(value = ["slaDisputeRecommended"])
    ]
)
data class TestDecisionEvaluationEntity(
    @PrimaryKey val recordId: Long,
    val overallScore: Int,
    val tierGrade: String,
    val category: String,
    val gamingReady: Boolean,
    val videoCallReady: Boolean,
    val streaming4kReady: Boolean,
    val slaDisputeRecommended: Boolean,
    val confidencePercent: Int,
    val summaryReason: String,
    val recommendedAction: String,
    val evaluationSource: String,
    val modelUsed: String,
    val evaluatedAtMillis: Long
) {
    fun toDomain(): NetworkDecisionEvaluation = NetworkDecisionEvaluation(
        recordId = recordId,
        overallScore = overallScore.coerceIn(0, 100),
        tierGrade = DecisionTier.fromCode(tierGrade),
        category = category,
        gamingReady = gamingReady,
        videoCallReady = videoCallReady,
        streaming4kReady = streaming4kReady,
        slaDisputeRecommended = slaDisputeRecommended,
        confidencePercent = confidencePercent.coerceIn(0, 100),
        summaryReason = summaryReason,
        recommendedAction = recommendedAction,
        evaluationSource = EvaluationSource.fromName(evaluationSource),
        modelUsed = modelUsed,
        evaluatedAtMillis = evaluatedAtMillis
    )

    companion object {
        fun fromDomain(evaluation: NetworkDecisionEvaluation): TestDecisionEvaluationEntity =
            TestDecisionEvaluationEntity(
                recordId = evaluation.recordId,
                overallScore = evaluation.overallScore.coerceIn(0, 100),
                tierGrade = evaluation.tierGrade.label,
                category = evaluation.category,
                gamingReady = evaluation.gamingReady,
                videoCallReady = evaluation.videoCallReady,
                streaming4kReady = evaluation.streaming4kReady,
                slaDisputeRecommended = evaluation.slaDisputeRecommended,
                confidencePercent = evaluation.confidencePercent.coerceIn(0, 100),
                summaryReason = evaluation.summaryReason,
                recommendedAction = evaluation.recommendedAction,
                evaluationSource = evaluation.evaluationSource.name,
                modelUsed = evaluation.modelUsed,
                evaluatedAtMillis = evaluation.evaluatedAtMillis
            )
    }
}
