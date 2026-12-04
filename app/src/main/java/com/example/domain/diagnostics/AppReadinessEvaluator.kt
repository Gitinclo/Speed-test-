package com.example.domain.diagnostics

import com.example.domain.math.SpeedMath
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.SpeedTestRecord
import java.util.Locale

/**
 * Pure Layer-7 Quality of Experience (QoE) evaluator translating raw L3/L4 throughput,
 * latency, jitter, packet loss, and loaded bufferbloat metrics into deterministic
 * real-world application readiness scores and ITU-T G.107 MOS voice/video quality.
 */
object AppReadinessEvaluator {

    fun evaluate(record: SpeedTestRecord): AppReadinessReport {
        val effectiveJitter = record.rfc3550JitterMs ?: record.jitterMs
        val packetLoss = record.packetLossPercent ?: 0.0
        val mos = record.mosScore ?: SpeedMath.calculateMosScore(
            latencyMs = record.pingMs,
            jitterMs = effectiveJitter,
            packetLossPercent = packetLoss
        )
        val mosLabel = when {
            mos >= 4.2 -> "Crystal Clear"
            mos >= 3.8 -> "Good Call Quality"
            mos >= 3.3 -> "Fair / Occasional Artifacts"
            else -> "Degraded Voice/Video"
        }

        val streamingItem = evaluateStreaming(record, packetLoss)
        val gamingItem = evaluateGaming(record, effectiveJitter, packetLoss)
        val voipItem = evaluateVoip(record, mos, mosLabel)
        val browsingItem = evaluateBrowsing(record)

        return AppReadinessReport(
            mosScore = mos,
            mosLabel = mosLabel,
            items = listOf(streamingItem, gamingItem, voipItem, browsingItem)
        )
    }

    private fun evaluateStreaming(
        record: SpeedTestRecord,
        packetLoss: Double
    ): AppReadinessItem {
        val down = record.downloadMbps
        val p95Floor = record.p50DownloadMbps ?: down
        val tier = when {
            down >= 50.0 && p95Floor >= 25.0 && packetLoss < 1.0 -> ReadinessTier.OPTIMAL
            down >= 25.0 && packetLoss < 2.0 -> ReadinessTier.GOOD
            down >= 10.0 -> ReadinessTier.FAIR
            else -> ReadinessTier.DEGRADED
        }
        val headline = when (tier) {
            ReadinessTier.OPTIMAL -> "Multi-Stream 4K HDR"
            ReadinessTier.GOOD -> "Single 4K / 1440p"
            ReadinessTier.FAIR -> "1080p HD Ready"
            ReadinessTier.DEGRADED -> "720p / Buffering Risk"
        }
        val detail = String.format(
            Locale.US,
            "%.0f Mbps sustained • %.1f%% loss",
            down,
            packetLoss
        )
        return AppReadinessItem(
            category = ReadinessCategory.STREAMING_4K,
            tier = tier,
            headline = headline,
            detail = detail
        )
    }

    private fun evaluateGaming(
        record: SpeedTestRecord,
        jitterMs: Double,
        packetLoss: Double
    ): AppReadinessItem {
        val ping = record.pingMs
        val bloat = record.bufferbloatGrade
        val bloatSevere = bloat == BufferbloatGrade.D || bloat == BufferbloatGrade.F
        val bloatModerate = bloat == BufferbloatGrade.C

        val tier = when {
            ping <= 30.0 && jitterMs <= 8.0 && packetLoss < 0.5 && !bloatSevere && !bloatModerate ->
                ReadinessTier.OPTIMAL
            ping <= 60.0 && jitterMs <= 18.0 && packetLoss < 1.5 && !bloatSevere ->
                ReadinessTier.GOOD
            ping <= 110.0 && packetLoss < 3.0 ->
                ReadinessTier.FAIR
            else ->
                ReadinessTier.DEGRADED
        }
        val headline = when (tier) {
            ReadinessTier.OPTIMAL -> "Competitive & Cloud Ready"
            ReadinessTier.GOOD -> "Smooth Online Play"
            ReadinessTier.FAIR -> "Casual Play Only"
            ReadinessTier.DEGRADED -> "Lag & Spike Prone"
        }
        val bloatNote = bloat?.let { " • Bloat ${it.code}" } ?: ""
        val detail = String.format(
            Locale.US,
            "%.0f ms RTT • %.1f ms jitter%s",
            ping,
            jitterMs,
            bloatNote
        )
        return AppReadinessItem(
            category = ReadinessCategory.CLOUD_GAMING,
            tier = tier,
            headline = headline,
            detail = detail
        )
    }

    private fun evaluateVoip(
        record: SpeedTestRecord,
        mos: Double,
        mosLabel: String
    ): AppReadinessItem {
        val up = record.uploadMbps
        val tier = when {
            mos >= 4.2 && up >= 10.0 -> ReadinessTier.OPTIMAL
            mos >= 3.8 && up >= 4.0 -> ReadinessTier.GOOD
            mos >= 3.3 && up >= 1.5 -> ReadinessTier.FAIR
            else -> ReadinessTier.DEGRADED
        }
        val headline = String.format(Locale.US, "MOS %.2f • %s", mos, mosLabel)
        val detail = String.format(
            Locale.US,
            "%.1f Mbps up • %.0f ms idle ping",
            up,
            record.pingMs
        )
        return AppReadinessItem(
            category = ReadinessCategory.VIDEO_VOIP,
            tier = tier,
            headline = headline,
            detail = detail
        )
    }

    private fun evaluateBrowsing(record: SpeedTestRecord): AppReadinessItem {
        val down = record.downloadMbps
        val ping = record.pingMs
        val tier = when {
            down >= 25.0 && ping <= 60.0 -> ReadinessTier.OPTIMAL
            down >= 10.0 && ping <= 120.0 -> ReadinessTier.GOOD
            down >= 3.0 -> ReadinessTier.FAIR
            else -> ReadinessTier.DEGRADED
        }
        val headline = when (tier) {
            ReadinessTier.OPTIMAL -> "Instant Page & Cloud Sync"
            ReadinessTier.GOOD -> "Snappy Everyday Use"
            ReadinessTier.FAIR -> "Moderate Load Times"
            ReadinessTier.DEGRADED -> "Slow Page Rendering"
        }
        val detail = String.format(
            Locale.US,
            "%.0f ms TTFB base • %.1f Mbps",
            ping,
            down
        )
        return AppReadinessItem(
            category = ReadinessCategory.WEB_BROWSING,
            tier = tier,
            headline = headline,
            detail = detail
        )
    }
}
