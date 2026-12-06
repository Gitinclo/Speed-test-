package com.example.domain.diagnostics

import com.example.domain.math.SpeedMath
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Architectural stacks compared in PulseNet's Socket Efficiency & Memory Lab,
 * modeled after single-core high-density Linux networking benchmarks.
 */
enum class SocketArchitectureProfile(
    val displayName: String,
    val shortTag: String,
    val bytesPerConnection: Long,
    val guestStateBytes: Long,
    val usesKernelBypass: Boolean,
    val supportsIpv6AnyIp: Boolean,
    val summary: String
) {
    PROCESS_PER_CONN(
        displayName = "Linux Process-per-Conn",
        shortTag = "Fork / Thread",
        bytesPerConnection = 4L * 1024L * 1024L, // ~4 MB per OS process/stack
        guestStateBytes = 4L * 1024L * 1024L,
        usesKernelBypass = false,
        supportsIpv6AnyIp = false,
        summary = "Heavyweight OS process/thread stack per connection; hits RAM ceiling quickly."
    ),
    LINUX_EPOLL_KERNEL(
        displayName = "Linux Kernel epoll Socket",
        shortTag = "Kernel TCP",
        bytesPerConnection = 8_192L, // ~8 KB kernel sk_buff + tcp_sock overhead
        guestStateBytes = 8_192L,
        usesKernelBypass = false,
        supportsIpv6AnyIp = true,
        summary = "Event-driven kernel sockets; scales to hundreds of thousands before kernel RAM dominates."
    ),
    NODE_SLAB_EVENT_LOOP(
        displayName = "PulseNet Node.js Slab",
        shortTag = "Typed-Array Ring",
        bytesPerConnection = 1_280L, // Compact slab metadata (16B) + pooled ring + keep-alive socket
        guestStateBytes = 16L,
        usesKernelBypass = false,
        supportsIpv6AnyIp = true,
        summary = "PulseNet Cloud Run control plane: pre-allocated typed-array ring slabs eliminating GC churn."
    ),
    RUST_SMOLTCP_AF_XDP(
        displayName = "Rust smoltcp + AF_XDP",
        shortTag = "Kernel Bypass",
        bytesPerConnection = 620L, // ~620 B idle userspace TCP server, 16 B compact ConnSlot
        guestStateBytes = 16L,
        usesKernelBypass = true,
        supportsIpv6AnyIp = true,
        summary = "Userspace TCP + AF_XDP + IPv6 AnyIP: fits 16M idle endpoints in ~10 GB on 1 CPU core."
    )
}

data class SocketLabConfig(
    val targetConnections: Long = 1_000_000L,
    val ramBudgetGb: Int = 10
)

data class SocketArchitectureComparison(
    val profile: SocketArchitectureProfile,
    val requiredRamBytes: Long,
    val requiredRamGb: Double,
    val fitsInRamBudget: Boolean,
    val ramUtilizationFraction: Float,
    val maxConnectionsInBudget: Long,
    val memorySavingsVsEpollX: Double
)

data class SocketLabReport(
    val config: SocketLabConfig,
    val comparisons: List<SocketArchitectureComparison>,
    val ipv4PortCeilingExceeded: Boolean,
    val ipv4IpsRequiredAt65kPorts: Long,
    val singleCoreHeadline: String
)

object SocketEfficiencyCalculator {
    const val IPV4_PORT_CEILING: Long = 65_535L
    const val BYTES_PER_GIB: Double = 1024.0 * 1024.0 * 1024.0

    val CONNECTION_PRESETS: List<Long> = listOf(
        10_000L,
        100_000L,
        1_000_000L,
        4_000_000L,
        16_000_000L
    )

    val RAM_BUDGET_PRESETS_GB: List<Int> = listOf(2, 10, 32, 64)

    fun evaluate(config: SocketLabConfig): SocketLabReport {
        val safeConnections = config.targetConnections.coerceIn(1_000L, 16_000_000L)
        val safeRamGb = config.ramBudgetGb.coerceIn(1, 256)
        val budgetBytes = safeRamGb.toDouble() * BYTES_PER_GIB
        val epollBytesPerConn = SocketArchitectureProfile.LINUX_EPOLL_KERNEL.bytesPerConnection.toDouble()

        val comparisons = SocketArchitectureProfile.entries.map { profile ->
            val requiredBytesDouble = safeConnections.toDouble() * profile.bytesPerConnection.toDouble()
            val requiredBytes = requiredBytesDouble.toLong().coerceAtLeast(0L)
            val requiredGb = requiredBytesDouble / BYTES_PER_GIB
            val fits = requiredBytesDouble <= budgetBytes
            val utilization = (requiredBytesDouble / budgetBytes).toFloat().coerceIn(0.02f, 1.0f)
            val maxConns = (budgetBytes / profile.bytesPerConnection.toDouble()).toLong().coerceAtLeast(0L)
            val savingsX = epollBytesPerConn / profile.bytesPerConnection.toDouble()

            SocketArchitectureComparison(
                profile = profile,
                requiredRamBytes = requiredBytes,
                requiredRamGb = requiredGb,
                fitsInRamBudget = fits,
                ramUtilizationFraction = utilization,
                maxConnectionsInBudget = maxConns,
                memorySavingsVsEpollX = savingsX
            )
        }

        val portCeilingExceeded = safeConnections > IPV4_PORT_CEILING
        val ipv4IpsNeeded = max(1L, ceil(safeConnections.toDouble() / IPV4_PORT_CEILING.toDouble()).toLong())

        val rustEntry = comparisons.first { it.profile == SocketArchitectureProfile.RUST_SMOLTCP_AF_XDP }
        val epollEntry = comparisons.first { it.profile == SocketArchitectureProfile.LINUX_EPOLL_KERNEL }

        val headline = when {
            rustEntry.fitsInRamBudget && !epollEntry.fitsInRamBudget ->
                "Kernel bypass unlocks ${formatConnectionCount(safeConnections)} endpoints inside $safeRamGb GB where Linux epoll overflows (${formatMemoryGb(epollEntry.requiredRamGb)})."
            rustEntry.fitsInRamBudget ->
                "All event-driven stacks fit in $safeRamGb GB; Rust smoltcp + AF_XDP cuts socket RAM ${String.format(Locale.US, "%.1fx", rustEntry.memorySavingsVsEpollX)} vs. kernel epoll."
            else ->
                "Target ${formatConnectionCount(safeConnections)} exceeds $safeRamGb GB even with 620 B userspace sockets; raise RAM budget or shard across IPv6 AnyIP nodes."
        }

        return SocketLabReport(
            config = SocketLabConfig(safeConnections, safeRamGb),
            comparisons = comparisons,
            ipv4PortCeilingExceeded = portCeilingExceeded,
            ipv4IpsRequiredAt65kPorts = ipv4IpsNeeded,
            singleCoreHeadline = headline
        )
    }

    fun formatConnectionCount(count: Long): String = when {
        count >= 1_000_000L -> {
            val millions = count / 1_000_000.0
            if (count % 1_000_000L == 0L) "${count / 1_000_000L}M" else String.format(Locale.US, "%.1fM", millions)
        }
        count >= 1_000L -> {
            val thousands = count / 1_000.0
            if (count % 1_000L == 0L) "${count / 1_000L}K" else String.format(Locale.US, "%.1fK", thousands)
        }
        else -> count.toString()
    }

    fun formatMemoryGb(gb: Double): String = when {
        gb >= 1024.0 -> String.format(Locale.US, "%.1f TB", gb / 1024.0)
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        else -> String.format(Locale.US, "%.0f MB", gb * 1024.0)
    }
}

enum class ConcurrencySweepPreset(
    val label: String,
    val tiers: List<Int>,
    val requestsPerStream: Int
) {
    QUICK_SWEEP("1→16 Sweep", listOf(1, 4, 8, 16), 2),
    FULL_SWEEP("1→32 Sweep", listOf(1, 4, 8, 16, 32), 2),
    BURST_16("16-Stream", listOf(16), 3),
    BURST_32("32-Stream", listOf(32), 3)
}

data class ConcurrencyTierMetric(
    val concurrencyLevel: Int,
    val completedRequests: Int,
    val failedRequests: Int,
    val elapsedMs: Double,
    val requestsPerSecond: Double,
    val p50Ms: Double,
    val p95Ms: Double,
    val p99Ms: Double,
    val reusedConnectionRatio: Double,
    val heapDeltaKb: Long
)

data class ConcurrencyBenchmarkResult(
    val targetHost: String,
    val preset: ConcurrencySweepPreset,
    val tiers: List<ConcurrencyTierMetric>,
    val optimalConcurrency: Int,
    val peakRequestsPerSecond: Double,
    val scalingEfficiencyPercent: Double,
    val verdictHeadline: String,
    val verdictDetail: String,
    val measuredAtMillis: Long
)

object ConcurrencyBenchmarkAnalyzer {
    fun buildTierMetric(
        concurrencyLevel: Int,
        latenciesMs: List<Double>,
        failedRequests: Int,
        elapsedMs: Double,
        totalConnectionsAcquired: Int,
        newConnectionsOpened: Int,
        heapDeltaKb: Long
    ): ConcurrencyTierMetric {
        val completed = latenciesMs.size
        val safeElapsedSec = max(elapsedMs / 1_000.0, 0.001)
        val rps = if (completed > 0) completed / safeElapsedSec else 0.0
        val p50 = SpeedMath.calculatePercentile(latenciesMs, 50.0) ?: 0.0
        val p95 = SpeedMath.calculatePercentile(latenciesMs, 95.0) ?: 0.0
        val p99 = SpeedMath.calculatePercentile(latenciesMs, 99.0) ?: 0.0
        val reuseRatio = if (totalConnectionsAcquired > 0) {
            val reused = (totalConnectionsAcquired - newConnectionsOpened).coerceAtLeast(0)
            (reused.toDouble() / totalConnectionsAcquired.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        return ConcurrencyTierMetric(
            concurrencyLevel = concurrencyLevel,
            completedRequests = completed,
            failedRequests = failedRequests,
            elapsedMs = elapsedMs,
            requestsPerSecond = rps,
            p50Ms = p50,
            p95Ms = p95,
            p99Ms = p99,
            reusedConnectionRatio = reuseRatio,
            heapDeltaKb = heapDeltaKb
        )
    }

    fun summarize(
        targetHost: String,
        preset: ConcurrencySweepPreset,
        tiers: List<ConcurrencyTierMetric>,
        measuredAtMillis: Long = System.currentTimeMillis()
    ): ConcurrencyBenchmarkResult {
        val validTiers = tiers.filter { it.completedRequests > 0 }
        if (validTiers.isEmpty()) {
            return ConcurrencyBenchmarkResult(
                targetHost = targetHost,
                preset = preset,
                tiers = tiers,
                optimalConcurrency = 1,
                peakRequestsPerSecond = 0.0,
                scalingEfficiencyPercent = 0.0,
                verdictHeadline = "No Concurrency Tiers Completed",
                verdictDetail = "Verify internet reachability or check whether your custom server blocks burst requests.",
                measuredAtMillis = measuredAtMillis
            )
        }

        val bestTier = validTiers.maxByOrNull { it.requestsPerSecond } ?: validTiers.first()
        val baseline = validTiers.minByOrNull { it.concurrencyLevel } ?: validTiers.first()
        val idealMultiplier = max(1.0, bestTier.concurrencyLevel.toDouble() / max(1, baseline.concurrencyLevel).toDouble())
        val observedMultiplier = if (baseline.requestsPerSecond > 0.0) {
            bestTier.requestsPerSecond / baseline.requestsPerSecond
        } else {
            1.0
        }
        val efficiencyPct = min(100.0, (observedMultiplier / idealMultiplier) * 100.0).coerceAtLeast(0.0)

        val avgReusePct = (bestTier.reusedConnectionRatio * 100.0)
        val headline = "Sweet Spot: ${bestTier.concurrencyLevel} Parallel Streams (${String.format(Locale.US, "%.1f", bestTier.requestsPerSecond)} req/s)"
        val detail = String.format(
            Locale.US,
            "P50 %.1f ms • P99 %.1f ms • %.0f%% HTTP socket reuse • %.0f%% scaling efficiency vs. baseline.",
            bestTier.p50Ms,
            bestTier.p99Ms,
            avgReusePct,
            efficiencyPct
        )

        return ConcurrencyBenchmarkResult(
            targetHost = targetHost,
            preset = preset,
            tiers = tiers,
            optimalConcurrency = bestTier.concurrencyLevel,
            peakRequestsPerSecond = bestTier.requestsPerSecond,
            scalingEfficiencyPercent = efficiencyPct,
            verdictHeadline = headline,
            verdictDetail = detail,
            measuredAtMillis = measuredAtMillis
        )
    }
}
