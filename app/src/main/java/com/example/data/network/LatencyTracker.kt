package com.example.data.network

import com.example.domain.math.SpeedMath
import com.example.domain.security.CustomEndpointValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Transport probe strategy used by [LatencyTracker] to perform ICMP-like round-trip measurements
 * without requiring root / raw socket privileges on Android.
 */
enum class ProbeStrategy {
    /** Reuses a primed HTTP/2 connection with zero-byte no-store cache-busted requests. */
    HTTP_ZERO_BYTE,

    /** Performs a raw TCP SYN/SYN-ACK socket handshake to the endpoint host and port. */
    TCP_HANDSHAKE
}

/**
 * Immutable configuration controlling sample size management, warm-up priming,
 * adaptive convergence, and inter-probe pacing for [LatencyTracker].
 */
data class LatencyTrackerConfig(
    val targetSamples: Int = DEFAULT_TARGET_SAMPLES,
    val minSamples: Int = MIN_SAMPLE_SIZE,
    val maxSamples: Int = DEFAULT_MAX_SAMPLES,
    val warmUpProbes: Int = DEFAULT_WARMUP_PROBES,
    val intervalMillis: Long = DEFAULT_INTERVAL_MS,
    val probeTimeoutMillis: Long = DEFAULT_TIMEOUT_MS,
    val adaptiveSampling: Boolean = true,
    val convergenceStdErrorMs: Double = DEFAULT_CONVERGENCE_STD_ERROR_MS,
    val strategy: ProbeStrategy = ProbeStrategy.HTTP_ZERO_BYTE
) {
    val effectiveMinSamples: Int
        get() = minSamples.coerceIn(MIN_SAMPLE_SIZE, MAX_SAMPLE_SIZE)

    val effectiveTargetSamples: Int
        get() = targetSamples.coerceIn(effectiveMinSamples, MAX_SAMPLE_SIZE)

    val effectiveMaxSamples: Int
        get() = if (adaptiveSampling) {
            maxSamples.coerceIn(effectiveTargetSamples, MAX_SAMPLE_SIZE)
        } else {
            effectiveTargetSamples
        }

    companion object {
        const val MIN_SAMPLE_SIZE = 3
        const val MAX_SAMPLE_SIZE = 50
        const val DEFAULT_TARGET_SAMPLES = 10
        const val DEFAULT_MAX_SAMPLES = 20
        const val DEFAULT_WARMUP_PROBES = 1
        const val DEFAULT_INTERVAL_MS = 50L
        const val DEFAULT_TIMEOUT_MS = 3_000L
        const val DEFAULT_CONVERGENCE_STD_ERROR_MS = 1.5
    }
}

sealed interface PingProbeResult {
    val sequenceNumber: Int
    val timestampMillis: Long

    data class Success(
        override val sequenceNumber: Int,
        val rttMs: Double,
        override val timestampMillis: Long = System.currentTimeMillis()
    ) : PingProbeResult

    data class Failed(
        override val sequenceNumber: Int,
        val reason: String,
        override val timestampMillis: Long = System.currentTimeMillis()
    ) : PingProbeResult
}

/**
 * Aggregated statistical latency metrics computed from valid RTT samples after outlier trimming.
 */
data class LatencyStats(
    val pingMs: Double,
    val medianMs: Double,
    val minMs: Double,
    val maxMs: Double,
    val p95Ms: Double,
    val jitterMs: Double,
    val rfc3550JitterMs: Double,
    val stdDevMs: Double,
    val standardErrorMs: Double,
    val sentCount: Int,
    val receivedCount: Int,
    val trimmedSampleCount: Int,
    val packetLossPercent: Double,
    val isConverged: Boolean
)

/**
 * Live probe-by-probe snapshot emitted while [LatencyTracker] executes a tracking session.
 */
data class LatencyProgressSnapshot(
    val completedProbes: Int,
    val plannedProbes: Int,
    val latestProbe: PingProbeResult,
    val stats: LatencyStats
)

/**
 * Final outcome of a completed [LatencyTracker.measureLatency] session.
 */
data class LatencyReport(
    val endpoint: String,
    val strategy: ProbeStrategy,
    val probes: List<PingProbeResult>,
    val stats: LatencyStats,
    val adaptedSampleCount: Boolean
)

/**
 * Pluggable executor for a single ICMP-like probe, enabling deterministic unit testing
 * and custom transport strategies.
 */
fun interface PingProbeExecutor {
    suspend fun executeProbe(
        endpoint: String,
        sequenceNumber: Int,
        timeoutMillis: Long,
        strategy: ProbeStrategy
    ): PingProbeResult
}

/**
 * Bounded, thread-safe rolling sample window for continuous latency monitoring (e.g., loaded
 * latency / Bufferbloat probing during active transfers) so sample memory never grows unbounded
 * and statistics always reflect recent network conditions.
 */
class RollingLatencyWindow(
    maxWindowSize: Int = DEFAULT_WINDOW_SIZE
) {
    private val capacity: Int = maxWindowSize.coerceIn(
        LatencyTrackerConfig.MIN_SAMPLE_SIZE,
        LatencyTrackerConfig.MAX_SAMPLE_SIZE
    )
    private val lock = Any()
    private val samples = ArrayDeque<Double>(capacity)
    private var totalSent: Int = 0
    private var totalReceived: Int = 0

    fun recordSuccess(rttMs: Double) {
        if (!rttMs.isFinite() || rttMs < 0.0) return
        synchronized(lock) {
            totalSent++
            totalReceived++
            if (samples.size >= capacity) {
                samples.removeFirst()
            }
            samples.addLast(rttMs)
        }
    }

    fun recordFailure() {
        synchronized(lock) {
            totalSent++
        }
    }

    fun snapshotSamples(): List<Double> = synchronized(lock) { samples.toList() }

    fun snapshotStats(convergenceStdErrorMs: Double = LatencyTrackerConfig.DEFAULT_CONVERGENCE_STD_ERROR_MS): LatencyStats {
        synchronized(lock) {
            return LatencyTracker.computeStats(
                rttsMs = samples.toList(),
                sentCount = totalSent,
                convergenceStdErrorMs = convergenceStdErrorMs
            )
        }
    }

    fun clear() {
        synchronized(lock) {
            samples.clear()
            totalSent = 0
            totalReceived = 0
        }
    }

    companion object {
        const val DEFAULT_WINDOW_SIZE = 16
    }
}

/**
 * Service that executes repeated ICMP-like pings to a configured server endpoint, computes
 * packet-delay variation (PDV) & RFC 3550 smoothed jitter, trims transient outliers, and manages
 * sample sizes (clamping, warm-up discarding, adaptive convergence, and rolling windows) to
 * produce accurate network response time metrics.
 */
class LatencyTracker(
    private val okHttpClient: OkHttpClient = SpeedTestEngine.defaultOkHttpClient(),
    private val probeExecutor: PingProbeExecutor? = null,
    private val enforcePublicEndpoints: Boolean = true
) {

    /**
     * Executes a single lightweight ICMP-like reachability probe against [endpoint].
     */
    suspend fun probeOnce(
        endpoint: String,
        timeoutMillis: Long = LatencyTrackerConfig.DEFAULT_TIMEOUT_MS,
        strategy: ProbeStrategy = ProbeStrategy.HTTP_ZERO_BYTE
    ): PingProbeResult = runProbe(
        endpoint = endpoint,
        sequenceNumber = 1,
        timeoutMillis = timeoutMillis,
        strategy = strategy
    )

    /**
     * Reactive stream executing repeated ICMP-like probes against [endpoint] and emitting
     * updated [LatencyProgressSnapshot] metrics after every sample.
     */
    fun trackLatency(
        endpoint: String,
        config: LatencyTrackerConfig = LatencyTrackerConfig()
    ): Flow<LatencyProgressSnapshot> = channelFlow {
        measureLatency(endpoint = endpoint, config = config) { snapshot ->
            trySend(snapshot)
        }
    }

    /**
     * Executes a full sample-size-managed latency tracking session against [endpoint]:
     * 1. Runs uncounted warm-up probes to prime DNS/TCP/TLS state.
     * 2. Executes repeated ICMP-like probes paced by [LatencyTrackerConfig.intervalMillis].
     * 3. If [LatencyTrackerConfig.adaptiveSampling] is enabled and RTT variance remains high
     *    after [LatencyTrackerConfig.effectiveTargetSamples], dynamically extends sampling up to
     *    [LatencyTrackerConfig.effectiveMaxSamples] until variance converges.
     * 4. Trims outliers and computes ping, median, min, max, P95, PDV jitter, RFC 3550 jitter,
     *    and packet loss percentage.
     */
    suspend fun measureLatency(
        endpoint: String,
        config: LatencyTrackerConfig = LatencyTrackerConfig(),
        onProgress: (LatencyProgressSnapshot) -> Unit = {}
    ): LatencyReport = withContext(Dispatchers.IO) {
        val warmUps = config.warmUpProbes.coerceIn(0, 3)
        repeat(warmUps) { idx ->
            if (!isActive) throw CancellationException("Latency tracking cancelled during warm-up")
            runCatching {
                runProbe(
                    endpoint = endpoint,
                    sequenceNumber = -(warmUps - idx),
                    timeoutMillis = config.probeTimeoutMillis,
                    strategy = config.strategy
                )
            }
        }

        val targetCount = config.effectiveTargetSamples
        val maxCount = config.effectiveMaxSamples
        var plannedCount = targetCount
        var adapted = false

        val results = mutableListOf<PingProbeResult>()
        val validRtts = mutableListOf<Double>()

        var seq = 1
        while (seq <= plannedCount) {
            if (!isActive) throw CancellationException("Latency tracking cancelled")

            val result = runProbe(
                endpoint = endpoint,
                sequenceNumber = seq,
                timeoutMillis = config.probeTimeoutMillis,
                strategy = config.strategy
            )
            results += result
            if (result is PingProbeResult.Success && result.rttMs.isFinite() && result.rttMs >= 0.0) {
                validRtts += result.rttMs
            }

            val currentStats = computeStats(
                rttsMs = validRtts,
                sentCount = seq,
                convergenceStdErrorMs = config.convergenceStdErrorMs
            )

            // Adaptive sample size extension: if we reached the current planned sample target
            // but variance hasn't converged yet (e.g., noisy cellular/Wi-Fi), extend up to maxCount.
            if (config.adaptiveSampling &&
                seq == plannedCount &&
                plannedCount < maxCount &&
                shouldExtendSampleSize(currentStats, validRtts.size, config)
            ) {
                plannedCount = (plannedCount + ADAPTIVE_STEP_SAMPLES).coerceAtMost(maxCount)
                adapted = true
            }

            onProgress(
                LatencyProgressSnapshot(
                    completedProbes = seq,
                    plannedProbes = plannedCount,
                    latestProbe = result,
                    stats = currentStats
                )
            )

            if (seq < plannedCount && config.intervalMillis > 0L) {
                delay(config.intervalMillis)
            }
            seq++
        }

        val finalStats = computeStats(
            rttsMs = validRtts,
            sentCount = results.size,
            convergenceStdErrorMs = config.convergenceStdErrorMs
        )
        if (validRtts.isEmpty()) {
            val lastFailure = results.filterIsInstance<PingProbeResult.Failed>().lastOrNull()?.reason
                ?: "All latency probes failed"
            throw IOException(lastFailure)
        }

        LatencyReport(
            endpoint = endpoint,
            strategy = config.strategy,
            probes = results.toList(),
            stats = finalStats,
            adaptedSampleCount = adapted
        )
    }

    /**
     * Creates a bounded [RollingLatencyWindow] for continuous sampling scenarios.
     */
    fun createRollingWindow(maxWindowSize: Int = RollingLatencyWindow.DEFAULT_WINDOW_SIZE): RollingLatencyWindow =
        RollingLatencyWindow(maxWindowSize)

    private suspend fun runProbe(
        endpoint: String,
        sequenceNumber: Int,
        timeoutMillis: Long,
        strategy: ProbeStrategy
    ): PingProbeResult {
        probeExecutor?.let { custom ->
            return custom.executeProbe(endpoint, sequenceNumber, timeoutMillis, strategy)
        }
        return when (strategy) {
            ProbeStrategy.HTTP_ZERO_BYTE -> executeHttpZeroByteProbe(endpoint, sequenceNumber, timeoutMillis)
            ProbeStrategy.TCP_HANDSHAKE -> executeTcpHandshakeProbe(endpoint, sequenceNumber, timeoutMillis)
        }
    }

    private suspend fun executeHttpZeroByteProbe(
        endpoint: String,
        sequenceNumber: Int,
        timeoutMillis: Long
    ): PingProbeResult = withContext(Dispatchers.IO) {
        val client = if (timeoutMillis != LatencyTrackerConfig.DEFAULT_TIMEOUT_MS) {
            okHttpClient.newBuilder()
                .connectTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
                .build()
        } else {
            okHttpClient
        }
        val request = Request.Builder()
            .url(SpeedTestEngine.appendCacheBuster(endpoint))
            .header("Cache-Control", "no-store, no-cache, must-revalidate")
            .header("Pragma", "no-cache")
            .header("Accept-Encoding", "identity")
            .get()
            .build()
        val call = client.newCall(request)
        val startNs = System.nanoTime()
        try {
            executeCancellable(call) { response ->
                response.body?.close()
                if (!response.isSuccessful && response.code != 204) {
                    throw IOException("Ping failed with HTTP ${response.code}")
                }
            }
            val rttMs = (System.nanoTime() - startNs) / 1_000_000.0
            PingProbeResult.Success(sequenceNumber = sequenceNumber, rttMs = rttMs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            PingProbeResult.Failed(
                sequenceNumber = sequenceNumber,
                reason = e.message ?: e::class.java.simpleName
            )
        }
    }

    private suspend fun executeTcpHandshakeProbe(
        endpoint: String,
        sequenceNumber: Int,
        timeoutMillis: Long
    ): PingProbeResult = withContext(Dispatchers.IO) {
        val (host, port) = parseHostAndPort(endpoint)
            ?: return@withContext PingProbeResult.Failed(
                sequenceNumber = sequenceNumber,
                reason = "Invalid server endpoint: $endpoint"
            )
        val socket = Socket()
        try {
            val resolvedAddresses = InetAddress.getAllByName(host)
            val safeAddress = if (enforcePublicEndpoints) {
                resolvedAddresses.firstOrNull { addr ->
                    CustomEndpointValidator.checkAddressRestriction(addr) == null
                } ?: return@withContext PingProbeResult.Failed(
                    sequenceNumber = sequenceNumber,
                    reason = "Blocked non-public address for TCP probe: $host"
                )
            } else {
                resolvedAddresses.firstOrNull() ?: return@withContext PingProbeResult.Failed(
                    sequenceNumber = sequenceNumber,
                    reason = "Unresolvable host for TCP probe: $host"
                )
            }
            val startNs = System.nanoTime()
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(safeAddress, port), timeoutMillis.toInt().coerceAtLeast(250))
            val rttMs = (System.nanoTime() - startNs) / 1_000_000.0
            PingProbeResult.Success(sequenceNumber = sequenceNumber, rttMs = rttMs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            PingProbeResult.Failed(
                sequenceNumber = sequenceNumber,
                reason = e.message ?: e::class.java.simpleName
            )
        } finally {
            runCatching { socket.close() }
        }
    }

    private suspend inline fun <T> executeCancellable(
        call: Call,
        crossinline block: (okhttp3.Response) -> T
    ): T = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        try {
            call.execute().use { response ->
                val result = block(response)
                if (cont.isActive) {
                    cont.resumeWith(Result.success(result))
                }
            }
        } catch (e: Throwable) {
            if (cont.isActive) {
                cont.resumeWith(Result.failure(e))
            }
        }
    }

    companion object {
        private const val ADAPTIVE_STEP_SAMPLES = 4

        internal fun shouldExtendSampleSize(
            stats: LatencyStats,
            receivedCount: Int,
            config: LatencyTrackerConfig
        ): Boolean {
            if (receivedCount < config.effectiveMinSamples) return true
            if (stats.packetLossPercent > 0.0) return true
            return !stats.isConverged
        }

        internal fun parseHostAndPort(endpoint: String): Pair<String, Int>? {
            val trimmed = endpoint.trim()
            if (trimmed.isBlank()) return null
            return try {
                val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
                val uri = URI(withScheme)
                val host = uri.host ?: return null
                val port = when {
                    uri.port in 1..65535 -> uri.port
                    uri.scheme.equals("http", ignoreCase = true) -> 80
                    else -> 443
                }
                host to port
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Computes trimmed ping, median, min, max, P95, consecutive-delta jitter,
         * RFC 3550 smoothed jitter, standard deviation, standard error, and packet loss.
         */
        fun computeStats(
            rttsMs: List<Double>,
            sentCount: Int = rttsMs.size,
            convergenceStdErrorMs: Double = LatencyTrackerConfig.DEFAULT_CONVERGENCE_STD_ERROR_MS
        ): LatencyStats {
            val valid = rttsMs.filter { it.isFinite() && it >= 0.0 }
            val safeSent = sentCount.coerceAtLeast(valid.size)
            val lossPercent = if (safeSent == 0) {
                0.0
            } else {
                ((safeSent - valid.size).toDouble() / safeSent.toDouble()) * 100.0
            }

            if (valid.isEmpty()) {
                return LatencyStats(
                    pingMs = 0.0,
                    medianMs = 0.0,
                    minMs = 0.0,
                    maxMs = 0.0,
                    p95Ms = 0.0,
                    jitterMs = 0.0,
                    rfc3550JitterMs = 0.0,
                    stdDevMs = 0.0,
                    standardErrorMs = Double.POSITIVE_INFINITY,
                    sentCount = safeSent,
                    receivedCount = 0,
                    trimmedSampleCount = 0,
                    packetLossPercent = lossPercent,
                    isConverged = false
                )
            }

            val sorted = valid.sorted()
            val minMs = sorted.first()
            val maxMs = sorted.last()
            val medianMs = SpeedMath.calculateMedian(sorted) ?: sorted.first()
            val p95Index = (ceil(sorted.size * 0.95).toInt() - 1).coerceIn(0, sorted.lastIndex)
            val p95Ms = sorted[p95Index]

            // Trim transient spikes: single slowest outlier for 3..7 samples, or top-10% upper tail for >= 8 samples
            val trimmedChronological = trimOutliersPreservingOrder(valid)
            val pingMs = trimmedChronological.average()

            // Consecutive-delta Packet Delay Variation (PDV) jitter
            val consecutiveDeltas = trimmedChronological.zipWithNext { a, b -> abs(b - a) }
            val pdvJitter = if (consecutiveDeltas.isEmpty()) 0.0 else consecutiveDeltas.average()

            // RFC 3550 Section A.8 smoothed interarrival jitter: J(i) = J(i-1) + (|D(i)| - J(i-1)) / 16
            var rfc3550 = 0.0
            for (delta in consecutiveDeltas) {
                rfc3550 += (delta - rfc3550) / 16.0
            }

            val variance = if (trimmedChronological.size >= 2) {
                trimmedChronological.sumOf { (it - pingMs) * (it - pingMs) } / (trimmedChronological.size - 1)
            } else {
                0.0
            }
            val stdDev = sqrt(variance.coerceAtLeast(0.0))
            val stdError = if (trimmedChronological.size >= 2) {
                stdDev / sqrt(trimmedChronological.size.toDouble())
            } else {
                Double.POSITIVE_INFINITY
            }

            val converged = valid.size >= LatencyTrackerConfig.MIN_SAMPLE_SIZE &&
                stdError <= convergenceStdErrorMs

            return LatencyStats(
                pingMs = pingMs,
                medianMs = medianMs,
                minMs = minMs,
                maxMs = maxMs,
                p95Ms = p95Ms,
                jitterMs = pdvJitter,
                rfc3550JitterMs = rfc3550,
                stdDevMs = stdDev,
                standardErrorMs = stdError,
                sentCount = safeSent,
                receivedCount = valid.size,
                trimmedSampleCount = trimmedChronological.size,
                packetLossPercent = lossPercent,
                isConverged = converged
            )
        }

        private fun trimOutliersPreservingOrder(valid: List<Double>): List<Double> {
            if (valid.size < 3) return valid
            val dropCount = if (valid.size >= 8) {
                (valid.size * 0.10).toInt().coerceAtLeast(1)
            } else {
                1
            }
            val indicesToDrop = valid.indices
                .sortedByDescending { valid[it] }
                .take(dropCount)
                .toSet()
            return valid.filterIndexed { idx, _ -> idx !in indicesToDrop }
        }
    }
}
