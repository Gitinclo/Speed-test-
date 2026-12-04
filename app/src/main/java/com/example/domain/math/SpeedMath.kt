package com.example.domain.math

import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedUnit
import java.net.URI
import kotlin.math.abs
import kotlin.math.max

data class PingJitterResult(
    val pingMs: Double,
    val jitterMs: Double,
    val trimmedCount: Int
)

object SpeedMath {

    /**
     * Converts byte count over an elapsed millisecond duration to decimal Mbps:
     * (bytes * 8) / (seconds * 1_000_000)
     */
    fun bytesToMbps(bytes: Long, durationMillis: Long): Double {
        if (bytes <= 0L || durationMillis <= 0L) return 0.0
        val seconds = durationMillis / 1000.0
        return (bytes.toDouble() * 8.0) / (seconds * 1_000_000.0)
    }

    /**
     * Converts decimal Mbps to the active display unit (Mbps or MB/s).
     */
    fun convertMbpsForUnit(mbps: Double, unit: SpeedUnit): Double {
        val safeMbps = mbps.coerceAtLeast(0.0)
        return when (unit) {
            SpeedUnit.MBPS -> safeMbps
            SpeedUnit.MB_PER_SEC -> safeMbps / 8.0
        }
    }

    /**
     * Computes steady-state throughput from cumulative (elapsedMs, totalBytes) snapshots
     * while discarding the initial TCP slow-start warm-up window.
     */
    fun calculateSteadyStateMbps(
        snapshots: List<Pair<Long, Long>>,
        warmUpMillis: Long = 1_500L
    ): Double {
        if (snapshots.size < 2) return 0.0
        val last = snapshots.last()
        if (last.first <= warmUpMillis) {
            return bytesToMbps(last.second, last.first)
        }
        val baseline = snapshots.lastOrNull { it.first <= warmUpMillis } ?: snapshots.first()
        val deltaBytes = (last.second - baseline.second).coerceAtLeast(0L)
        val deltaMillis = (last.first - baseline.first).coerceAtLeast(1L)
        return bytesToMbps(deltaBytes, deltaMillis)
    }

    /**
     * Computes a 10%-trimmed mean across post-warm-up throughput samples so short network bursts
     * or momentary stalls do not skew the final reported steady-state speed.
     */
    fun calculateTrimmedMeanMbps(
        samples: List<SpeedSample>,
        trimFraction: Double = 0.10
    ): Double? {
        val steady = samples
            .filter { !it.isWarmUp && it.mbps.isFinite() && it.mbps > 0.0 }
            .map { it.mbps }
            .sorted()
        if (steady.size < 5) return null
        val trimCount = (steady.size * trimFraction).toInt().coerceAtMost((steady.size - 1) / 2)
        val trimmed = steady.subList(trimCount, steady.size - trimCount)
        return if (trimmed.isEmpty()) null else trimmed.average()
    }

    /**
     * Computes the statistical median of positive finite values (e.g., loaded RTT probes).
     */
    fun calculateMedian(values: List<Double>): Double? {
        val sorted = values.filter { it.isFinite() && it >= 0.0 }.sorted()
        if (sorted.isEmpty()) return null
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

    /**
     * Computes sliding-window instantaneous Mbps for smooth live gauge updates.
     */
    fun calculateWindowMbps(
        snapshots: List<Pair<Long, Long>>,
        windowMillis: Long = 600L
    ): Double {
        if (snapshots.size < 2) {
            val single = snapshots.firstOrNull() ?: return 0.0
            return bytesToMbps(single.second, single.first)
        }
        val latest = snapshots.last()
        val targetTime = (latest.first - windowMillis).coerceAtLeast(0L)
        val anchor = snapshots.lastOrNull { it.first <= targetTime } ?: snapshots.first()
        val deltaBytes = (latest.second - anchor.second).coerceAtLeast(0L)
        val deltaMillis = (latest.first - anchor.first).coerceAtLeast(1L)
        return bytesToMbps(deltaBytes, deltaMillis)
    }

    /**
     * Trims the single slowest outlier from ping probes (when >= 3 probes exist),
     * averages the remaining probes for Ping (ms), and computes average consecutive
     * response variance for Jitter (ms).
     */
    fun computePingAndJitter(probesMs: List<Double>): PingJitterResult {
        val valid = probesMs.filter { it.isFinite() && it >= 0.0 }
        if (valid.isEmpty()) return PingJitterResult(0.0, 0.0, 0)
        if (valid.size == 1) return PingJitterResult(valid[0], 0.0, 1)

        val trimmed = if (valid.size >= 3) {
            val maxIndex = valid.indices.maxBy { valid[it] }
            valid.filterIndexed { index, _ -> index != maxIndex }
        } else {
            valid
        }

        val meanPing = trimmed.average()
        val deltas = trimmed.zipWithNext { a, b -> abs(b - a) }
        val jitter = if (deltas.isEmpty()) 0.0 else deltas.average()
        return PingJitterResult(
            pingMs = meanPing,
            jitterMs = jitter,
            trimmedCount = trimmed.size
        )
    }

    /**
     * Computes maximum latency increase (ms) under download/upload load relative to idle ping.
     */
    fun computeBufferbloatDeltaMs(
        idlePingMs: Double,
        loadedDownloadPingMs: Double?,
        loadedUploadPingMs: Double?
    ): Double? {
        val downDelta = loadedDownloadPingMs?.let { (it - idlePingMs).coerceAtLeast(0.0) }
        val upDelta = loadedUploadPingMs?.let { (it - idlePingMs).coerceAtLeast(0.0) }
        return when {
            downDelta != null && upDelta != null -> max(downDelta, upDelta)
            downDelta != null -> downDelta
            upDelta != null -> upDelta
            else -> null
        }
    }

    /**
     * Waveform-calibrated Bufferbloat Grade (A+ through F) derived from the worst-case
     * latency increase under active download or upload saturation.
     */
    fun computeBufferbloatGrade(
        idlePingMs: Double,
        loadedDownloadPingMs: Double?,
        loadedUploadPingMs: Double?
    ): BufferbloatGrade? {
        val delta = computeBufferbloatDeltaMs(
            idlePingMs = idlePingMs,
            loadedDownloadPingMs = loadedDownloadPingMs,
            loadedUploadPingMs = loadedUploadPingMs
        ) ?: return null
        return when {
            delta < 5.0 -> BufferbloatGrade.A_PLUS
            delta < 30.0 -> BufferbloatGrade.A
            delta < 60.0 -> BufferbloatGrade.B
            delta < 200.0 -> BufferbloatGrade.C
            delta < 400.0 -> BufferbloatGrade.D
            else -> BufferbloatGrade.F
        }
    }

    /**
     * Non-linear piece-wise mapping from Mbps [0..1000+] to gauge sweep fraction [0f..1f]
     * so both 20 Mbps LTE and 900 Mbps fiber produce expressive needle deflection.
     */
    fun speedToGaugeProgress(mbps: Double): Float {
        if (mbps <= 0.0 || !mbps.isFinite()) return 0f
        val brackets = listOf(
            0.0 to 0.00f,
            10.0 to 0.16f,
            25.0 to 0.30f,
            50.0 to 0.45f,
            100.0 to 0.60f,
            250.0 to 0.74f,
            500.0 to 0.87f,
            1000.0 to 1.00f
        )
        for (i in 0 until brackets.lastIndex) {
            val (lowSpeed, lowFrac) = brackets[i]
            val (highSpeed, highFrac) = brackets[i + 1]
            if (mbps <= highSpeed) {
                val ratio = ((mbps - lowSpeed) / (highSpeed - lowSpeed)).toFloat().coerceIn(0f, 1f)
                return lowFrac + ratio * (highFrac - lowFrac)
            }
        }
        return 1.0f
    }

    fun normalizeBaseUrl(rawUrl: String): String {
        return rawUrl.trim().trimEnd('/')
    }

    fun isValidHttpUrl(rawUrl: String): Boolean {
        val normalized = normalizeBaseUrl(rawUrl)
        if (normalized.isBlank()) return false
        return try {
            val uri = URI(normalized)
            val scheme = uri.scheme?.lowercase()
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun extractHost(rawUrl: String): String {
        return try {
            URI(normalizeBaseUrl(rawUrl)).host ?: rawUrl
        } catch (_: Exception) {
            rawUrl
        }
    }
}
