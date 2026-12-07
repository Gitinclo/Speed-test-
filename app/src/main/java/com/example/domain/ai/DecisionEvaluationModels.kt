package com.example.domain.ai

import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.SpeedTestRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.math.roundToInt

enum class DecisionTier(val label: String, val badgeText: String) {
    S("S", "S-Tier"),
    A("A", "A-Tier"),
    B("B", "B-Tier"),
    C("C", "C-Tier"),
    D("D", "D-Tier"),
    F("F", "F-Tier");

    companion object {
        fun fromScore(score: Int): DecisionTier = when {
            score >= 92 -> S
            score >= 82 -> A
            score >= 70 -> B
            score >= 55 -> C
            score >= 40 -> D
            else -> F
        }

        fun fromCode(raw: String?): DecisionTier {
            val normalized = raw.orEmpty().trim().uppercase(Locale.US)
            return entries.firstOrNull { it.label == normalized || it.name == normalized } ?: B
        }
    }
}

enum class EvaluationSource {
    LOCAL_CALIBRATED,
    GEMINI_AI;

    companion object {
        fun fromName(raw: String?): EvaluationSource =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LOCAL_CALIBRATED
    }
}

enum class HistorySortOption {
    NEWEST,
    HIGHEST_SCORE,
    LOWEST_SCORE,
    FASTEST_DOWNLOAD
}

enum class HistoryVerdictFilter {
    ALL,
    GAMING_READY,
    CALLS_READY,
    STREAMING_4K_READY,
    SLA_DISPUTE
}

@Serializable
data class GeminiDecisionPayload(
    val overallScore: Int,
    val tierGrade: String,
    val category: String,
    val gamingReady: Boolean,
    val videoCallReady: Boolean,
    val streaming4kReady: Boolean,
    val slaDisputeRecommended: Boolean,
    val confidencePercent: Int = 88,
    val summaryReason: String,
    val recommendedAction: String
)

data class NetworkDecisionEvaluation(
    val recordId: Long,
    val overallScore: Int,
    val tierGrade: DecisionTier,
    val category: String,
    val gamingReady: Boolean,
    val videoCallReady: Boolean,
    val streaming4kReady: Boolean,
    val slaDisputeRecommended: Boolean,
    val confidencePercent: Int,
    val summaryReason: String,
    val recommendedAction: String,
    val evaluationSource: EvaluationSource,
    val modelUsed: String,
    val evaluatedAtMillis: Long
)

data class SpeedTestWithDecision(
    val record: SpeedTestRecord,
    val decision: NetworkDecisionEvaluation
)

sealed interface DecisionScoringUiState {
    data object Idle : DecisionScoringUiState
    data class Loading(val recordId: Long) : DecisionScoringUiState
    data class Error(val recordId: Long, val message: String) : DecisionScoringUiState
}

/**
 * Deterministic calibrated rubric evaluator grounded in decimal Mbps throughput,
 * idle/loaded latency, RFC 3550 jitter, packet loss, and configured ISP SLA floors.
 */
object CalibratedRubricEvaluator {

    fun evaluate(
        record: SpeedTestRecord,
        promisedDownloadMbps: Double = 100.0,
        slaThresholdPercent: Int = 70,
        evaluatedAtMillis: Long = System.currentTimeMillis()
    ): NetworkDecisionEvaluation {
        val safePromised = promisedDownloadMbps.coerceAtLeast(1.0)
        val safeThresholdPct = slaThresholdPercent.coerceIn(10, 100)
        val slaFloorMbps = safePromised * (safeThresholdPct / 100.0)
        val slaShortfall = record.downloadMbps < slaFloorMbps

        val effectiveJitter = record.rfc3550JitterMs ?: record.jitterMs
        val packetLoss = record.packetLossPercent ?: 0.0
        val bloat = record.bufferbloatGrade

        // 1. Throughput component (0..40 pts)
        val downloadRatio = (record.downloadMbps / safePromised).coerceIn(0.0, 1.25)
        val downloadPts = when {
            record.downloadMbps >= 300.0 -> 30.0
            record.downloadMbps >= 100.0 -> 24.0 + ((record.downloadMbps - 100.0) / 200.0) * 6.0
            record.downloadMbps >= 35.0 -> 15.0 + ((record.downloadMbps - 35.0) / 65.0) * 9.0
            record.downloadMbps >= 10.0 -> 7.0 + ((record.downloadMbps - 10.0) / 25.0) * 8.0
            else -> (record.downloadMbps / 10.0) * 7.0
        }
        val uploadPts = when {
            record.uploadMbps >= 100.0 -> 10.0
            record.uploadMbps >= 25.0 -> 7.0 + ((record.uploadMbps - 25.0) / 75.0) * 3.0
            record.uploadMbps >= 10.0 -> 4.5 + ((record.uploadMbps - 10.0) / 15.0) * 2.5
            else -> (record.uploadMbps / 10.0) * 4.5
        }
        val slaRatioBonus = if (downloadRatio >= 0.90) 4.0 else if (downloadRatio >= 0.70) 0.0 else -8.0

        // 2. Latency & Jitter component (0..35 pts)
        val pingPts = when {
            record.pingMs <= 15.0 -> 23.0
            record.pingMs <= 35.0 -> 18.0 + ((35.0 - record.pingMs) / 20.0) * 5.0
            record.pingMs <= 70.0 -> 10.0 + ((70.0 - record.pingMs) / 35.0) * 8.0
            record.pingMs <= 130.0 -> 3.0 + ((130.0 - record.pingMs) / 60.0) * 7.0
            else -> 0.0
        }
        val jitterPts = when {
            effectiveJitter <= 3.0 -> 12.0
            effectiveJitter <= 10.0 -> 8.0 + ((10.0 - effectiveJitter) / 7.0) * 4.0
            effectiveJitter <= 25.0 -> 3.0 + ((25.0 - effectiveJitter) / 15.0) * 5.0
            else -> 0.0
        }

        // 3. Stability, Packet Loss & Bufferbloat component (0..25 pts)
        val bloatPts = when (bloat) {
            BufferbloatGrade.A_PLUS -> 15.0
            BufferbloatGrade.A -> 13.0
            BufferbloatGrade.B -> 10.0
            BufferbloatGrade.C -> 6.0
            BufferbloatGrade.D -> 2.0
            BufferbloatGrade.F -> 0.0
            null -> 10.0
        }
        val lossPts = when {
            packetLoss <= 0.1 -> 10.0
            packetLoss <= 1.0 -> 7.0
            packetLoss <= 2.5 -> 3.0
            else -> 0.0
        }

        val overallScore = (downloadPts + uploadPts + slaRatioBonus + pingPts + jitterPts + bloatPts + lossPts)
            .roundToInt()
            .coerceIn(0, 100)
        val tier = DecisionTier.fromScore(overallScore)

        val severeBloat = bloat == BufferbloatGrade.D || bloat == BufferbloatGrade.F
        val gamingReady = record.pingMs <= 45.0 &&
            effectiveJitter <= 15.0 &&
            packetLoss <= 1.0 &&
            !severeBloat &&
            record.downloadMbps >= 25.0 &&
            record.uploadMbps >= 5.0

        val videoCallReady = record.downloadMbps >= 10.0 &&
            record.uploadMbps >= 5.0 &&
            record.pingMs <= 80.0 &&
            effectiveJitter <= 25.0 &&
            packetLoss <= 2.0

        val streaming4kReady = record.downloadMbps >= 35.0 && packetLoss <= 2.0

        val slaDisputeRecommended = slaShortfall || severeBloat || packetLoss >= 3.0

        val category = when {
            slaDisputeRecommended && slaShortfall -> "ISP SLA Shortfall"
            severeBloat -> "Bufferbloat Constrained"
            overallScore >= 90 && gamingReady -> "Ultra-Responsive Link"
            overallScore >= 75 -> "Balanced Broadband"
            overallScore >= 55 -> "Moderate Congestion"
            else -> "Degraded Connection"
        }

        val summaryReason = when {
            slaShortfall -> String.format(
                Locale.US,
                "Measured %.1f Mbps down is below your %d%% SLA floor (%.1f Mbps on a %.0f Mbps plan).",
                record.downloadMbps,
                safeThresholdPct,
                slaFloorMbps,
                safePromised
            )
            severeBloat -> String.format(
                Locale.US,
                "Router queue bufferbloat (%s) spikes latency under load despite %.1f Mbps download.",
                bloat.code,
                record.downloadMbps
            )
            packetLoss >= 3.0 -> String.format(
                Locale.US,
                "Elevated packet loss (%.1f%%) degrades real-time gaming and voice stability.",
                packetLoss
            )
            gamingReady && videoCallReady && streaming4kReady -> String.format(
                Locale.US,
                "Clean %.1f ms ping, %.1f ms jitter, and %.1f Mbps down pass gaming, calls, and 4K checks.",
                record.pingMs,
                effectiveJitter,
                record.downloadMbps
            )
            else -> String.format(
                Locale.US,
                "Measured %.1f / %.1f Mbps with %.1f ms ping; verify router QoS or 5 GHz band for lower latency.",
                record.downloadMbps,
                record.uploadMbps,
                record.pingMs
            )
        }

        val recommendedAction = when {
            slaShortfall -> "Export signed PDF evidence and open an ISP SLA support ticket."
            severeBloat -> "Enable SQM/CAKE QoS on your router to cap queue latency under load."
            packetLoss >= 2.0 -> "Inspect Wi-Fi RSSI/channel interference or test over wired Ethernet."
            !gamingReady -> "Switch to 5 GHz/6 GHz Wi-Fi or Ethernet to trim ping and jitter."
            else -> "No remediation required; schedule periodic background checks to track consistency."
        }

        val signalCount = listOfNotNull(
            record.loadedDownloadPingMs,
            record.rfc3550JitterMs,
            record.packetLossPercent,
            record.bufferbloatGrade
        ).size
        val confidence = (78 + signalCount * 5).coerceIn(75, 98)

        return NetworkDecisionEvaluation(
            recordId = record.id,
            overallScore = overallScore,
            tierGrade = tier,
            category = category,
            gamingReady = gamingReady,
            videoCallReady = videoCallReady,
            streaming4kReady = streaming4kReady,
            slaDisputeRecommended = slaDisputeRecommended,
            confidencePercent = confidence,
            summaryReason = summaryReason,
            recommendedAction = recommendedAction,
            evaluationSource = EvaluationSource.LOCAL_CALIBRATED,
            modelUsed = "calibrated-rubric-v1",
            evaluatedAtMillis = evaluatedAtMillis
        )
    }
}

object DecisionEvaluationParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    /**
     * Parses raw schema-enforced JSON directly from Gemini via Kotlinx Serialization
     * without regex or markdown fence stripping.
     */
    fun parse(
        recordId: Long,
        rawJson: String,
        modelUsed: String,
        evaluatedAtMillis: Long = System.currentTimeMillis()
    ): NetworkDecisionEvaluation {
        val payload = json.decodeFromString(GeminiDecisionPayload.serializer(), rawJson.trim())
        val clampedScore = payload.overallScore.coerceIn(0, 100)
        return NetworkDecisionEvaluation(
            recordId = recordId,
            overallScore = clampedScore,
            tierGrade = DecisionTier.fromCode(payload.tierGrade),
            category = payload.category.trim().ifBlank { "Network Assessment" },
            gamingReady = payload.gamingReady,
            videoCallReady = payload.videoCallReady,
            streaming4kReady = payload.streaming4kReady,
            slaDisputeRecommended = payload.slaDisputeRecommended,
            confidencePercent = payload.confidencePercent.coerceIn(0, 100),
            summaryReason = payload.summaryReason.trim().ifBlank { "Evaluated from redacted network telemetry." },
            recommendedAction = payload.recommendedAction.trim().ifBlank { "Monitor network stability over time." },
            evaluationSource = EvaluationSource.GEMINI_AI,
            modelUsed = modelUsed,
            evaluatedAtMillis = evaluatedAtMillis
        )
    }
}
