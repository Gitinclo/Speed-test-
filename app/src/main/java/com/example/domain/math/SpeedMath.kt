package com.example.domain.math

import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedUnit
import com.example.domain.model.StabilityGrade
import com.example.domain.model.ThroughputStability
import java.net.URI
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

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
     * Converts decimal Mbps to the active display unit (Mbps, MB/s, or Gbps).
     */
    fun convertMbpsForUnit(mbps: Double, unit: SpeedUnit): Double {
        val safeMbps = mbps.coerceAtLeast(0.0)
        return when (unit) {
            SpeedUnit.MBPS -> safeMbps
            SpeedUnit.MB_PER_SEC -> safeMbps / 8.0
            SpeedUnit.GBPS -> safeMbps / 1000.0
        }
    }

    /**
     * Formats decimal Mbps according to the active display unit with appropriate precision.
     */
    fun formatSpeedForUnit(mbps: Double, unit: SpeedUnit): String {
        val converted = convertMbpsForUnit(mbps, unit)
        return when (unit) {
            SpeedUnit.GBPS -> String.format(Locale.US, "%.2f", converted)
            SpeedUnit.MBPS, SpeedUnit.MB_PER_SEC -> String.format(Locale.US, "%.1f", converted)
        }
    }

    fun unitShortLabel(unit: SpeedUnit): String = when (unit) {
        SpeedUnit.MBPS -> "Mbps"
        SpeedUnit.MB_PER_SEC -> "MB/s"
        SpeedUnit.GBPS -> "Gbps"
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
     * Computes an interpolated percentile (e.g., 50.0, 95.0, 99.0) across finite non-negative values.
     */
    fun calculatePercentile(values: List<Double>, percentile: Double): Double? {
        val sorted = values.filter { it.isFinite() && it >= 0.0 }.sorted()
        if (sorted.isEmpty()) return null
        if (sorted.size == 1) return sorted.first()
        val p = percentile.coerceIn(0.0, 100.0) / 100.0
        val index = p * (sorted.size - 1)
        val lower = floor(index).toInt().coerceIn(0, sorted.lastIndex)
        val upper = ceil(index).toInt().coerceIn(0, sorted.lastIndex)
        if (lower == upper) return sorted[lower]
        val fraction = index - lower
        return sorted[lower] + (sorted[upper] - sorted[lower]) * fraction
    }

    /**
     * Computes Voice/Video Call Quality Mean Opinion Score (MOS, 1.0–4.5) using the
     * ITU-T G.107 E-Model R-Factor approximation from RTT latency, jitter, and packet loss %.
     */
    fun calculateMosScore(
        latencyMs: Double,
        jitterMs: Double,
        packetLossPercent: Double = 0.0
    ): Double {
        val safeRtt = if (latencyMs.isFinite()) latencyMs.coerceAtLeast(0.0) else 0.0
        val safeJitter = if (jitterMs.isFinite()) jitterMs.coerceAtLeast(0.0) else 0.0
        val safeLoss = if (packetLossPercent.isFinite()) packetLossPercent.coerceIn(0.0, 100.0) else 0.0

        val effectiveLatency = (safeRtt / 2.0) + (safeJitter * 2.0) + 10.0
        val delayImpairment = if (effectiveLatency < 160.0) {
            effectiveLatency / 40.0
        } else {
            (effectiveLatency - 120.0) / 10.0
        }
        val lossImpairment = safeLoss * 2.5
        val rFactor = (93.2 - delayImpairment - lossImpairment).coerceIn(0.0, 100.0)
        if (rFactor <= 0.0) return 1.0
        val mos = 1.0 + (0.035 * rFactor) + (rFactor * (rFactor - 60.0) * (100.0 - rFactor) * 7e-6)
        return mos.coerceIn(1.0, 4.5)
    }

    /**
     * Returns true when an IPv4 address falls inside the RFC 6598 Carrier-Grade NAT
     * shared address space (100.64.0.0/10: 100.64.0.0 – 100.127.255.255).
     */
    fun isCgnatIpv4(ip: String?): Boolean {
        val octets = parseIpv4Octets(ip) ?: return false
        return octets[0] == 100 && octets[1] in 64..127
    }

    /**
     * Returns true when an IPv4 address falls inside RFC 1918 private LAN space
     * (10.0.0.0/8, 172.16.0.0/12, or 192.168.0.0/16).
     */
    fun isPrivateRfc1918Ipv4(ip: String?): Boolean {
        val octets = parseIpv4Octets(ip) ?: return false
        return octets[0] == 10 ||
            (octets[0] == 172 && octets[1] in 16..31) ||
            (octets[0] == 192 && octets[1] == 168)
    }

    private fun parseIpv4Octets(ip: String?): IntArray? {
        if (ip.isNullOrBlank()) return null
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0 until 4) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            out[i] = v
        }
        return out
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
     * Computes sliding-window instantaneous Mbps per parallel stream from cumulative
     * `(elapsedMs, LongArray)` snapshots for live stream-balance visualization.
     */
    fun calculatePerStreamWindowMbps(
        snapshots: List<Pair<Long, LongArray>>,
        windowMillis: Long = 600L
    ): List<Double> {
        if (snapshots.isEmpty()) return emptyList()
        val latest = snapshots.last()
        val streamCount = latest.second.size
        if (streamCount == 0) return emptyList()
        if (snapshots.size == 1) {
            val elapsed = latest.first.coerceAtLeast(1L)
            return List(streamCount) { idx -> bytesToMbps(latest.second[idx], elapsed) }
        }
        val targetTime = (latest.first - windowMillis).coerceAtLeast(0L)
        val anchor = snapshots.lastOrNull { it.first <= targetTime } ?: snapshots.first()
        val deltaMillis = (latest.first - anchor.first).coerceAtLeast(1L)
        return List(streamCount) { idx ->
            val anchorBytes = if (idx < anchor.second.size) anchor.second[idx] else 0L
            val deltaBytes = (latest.second[idx] - anchorBytes).coerceAtLeast(0L)
            bytesToMbps(deltaBytes, deltaMillis)
        }
    }

    /**
     * Computes deterministic steady-state throughput consistency (Coefficient of Variation %)
     * across post-warm-up samples to classify a link as Steady, Variable, or Unstable/Throttled.
     */
    fun calculateThroughputStability(
        samples: List<SpeedSample>,
        minSteadySamples: Int = 5
    ): ThroughputStability {
        val steady = samples
            .filter { !it.isWarmUp && it.mbps.isFinite() && it.mbps > 0.0 }
            .map { it.mbps }
        if (steady.size < minSteadySamples.coerceAtLeast(2)) {
            return ThroughputStability(
                coefficientOfVariationPercent = 0.0,
                grade = StabilityGrade.CALIBRATING,
                sampleCount = steady.size
            )
        }
        val mean = steady.average()
        if (!mean.isFinite() || mean <= 0.0) {
            return ThroughputStability(
                coefficientOfVariationPercent = 0.0,
                grade = StabilityGrade.CALIBRATING,
                sampleCount = steady.size
            )
        }
        val variance = steady.sumOf { (it - mean) * (it - mean) } / (steady.size - 1)
        val stdDev = sqrt(variance.coerceAtLeast(0.0))
        val covPercent = ((stdDev / mean) * 100.0).coerceIn(0.0, 200.0)
        val grade = when {
            covPercent < 12.0 -> StabilityGrade.STEADY
            covPercent < 28.0 -> StabilityGrade.VARIABLE
            else -> StabilityGrade.UNSTABLE
        }
        return ThroughputStability(
            coefficientOfVariationPercent = covPercent,
            grade = grade,
            sampleCount = steady.size
        )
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
        return com.example.domain.security.CustomEndpointValidator.isAllowedPublicUrl(rawUrl)
    }

    fun extractHost(rawUrl: String): String {
        return try {
            URI(normalizeBaseUrl(rawUrl)).host ?: rawUrl
        } catch (_: Exception) {
            rawUrl
        }
    }
}
