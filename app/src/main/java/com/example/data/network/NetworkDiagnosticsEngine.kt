package com.example.data.network

import com.example.domain.diagnostics.BottleneckAnalyzer
import com.example.domain.diagnostics.ConcurrencyBenchmarkAnalyzer
import com.example.domain.diagnostics.ConcurrencyBenchmarkResult
import com.example.domain.diagnostics.ConcurrencySweepPreset
import com.example.domain.diagnostics.ConcurrencyTierMetric
import com.example.domain.diagnostics.DualStackNatResult
import com.example.domain.diagnostics.LanWanDiagnosticResult
import com.example.domain.diagnostics.MultiRegionPathResult
import com.example.domain.diagnostics.NatClassification
import com.example.domain.diagnostics.RegionLatencyProbe
import com.example.domain.diagnostics.StackPreference
import com.example.domain.math.SpeedMath
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.UserSettings
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.SafePublicEndpointDns
import com.example.domain.security.SafePublicEndpointInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Real-network diagnostic probe engine executing:
 *  1. LAN vs. WAN hop isolation (default gateway probe vs. WAN edge probe + Wi-Fi PHY telemetry)
 *  2. IPv4 vs. IPv6 dual-stack socket RTT comparison + CGNAT/RFC 1918 NAT classification
 *  3. Multi-region edge path latency comparison across all configured [ServerRegion] PoPs
 */
class NetworkDiagnosticsEngine(
    private val connectivityMonitor: ConnectivityMonitor,
    private val latencyTracker: LatencyTracker,
    private val speedTestEngine: SpeedTestEngine
) {

    suspend fun runLanWanDiagnostic(
        settings: UserSettings,
        latestRecord: SpeedTestRecord?
    ): LanWanDiagnosticResult = withContext(Dispatchers.IO) {
        val env = connectivityMonitor.snapshot()
        val gatewayIp = connectivityMonitor.getGatewayIpAddress()
        val gatewayRtt = gatewayIp?.let { probeGatewayRttMs(it) }

        val endpoints = BackendEndpoints.resolve(settings)
        val wanReport = if (env.isConnected) {
            runCatching {
                latencyTracker.measureLatency(
                    endpoint = endpoints.pingUrl,
                    config = LatencyTrackerConfig(
                        targetSamples = 5,
                        maxSamples = 5,
                        warmUpProbes = 1,
                        intervalMillis = 40L,
                        adaptiveSampling = false
                    )
                )
            }.getOrNull()
        } else {
            null
        }
        val wanRtt = wanReport?.stats?.takeIf { it.receivedCount > 0 }?.pingMs

        BottleneckAnalyzer.analyze(
            env = env,
            gatewayIp = gatewayIp,
            gatewayRttMs = gatewayRtt,
            wanRttMs = wanRtt,
            latestRecord = latestRecord
        )
    }

    suspend fun runDualStackAndNatDiagnostic(
        settings: UserSettings
    ): DualStackNatResult = withContext(Dispatchers.IO) {
        val env = connectivityMonitor.snapshot()
        val (localIpv4, localIpv6) = connectivityMonitor.getLocalIpAddresses()
        val endpoints = BackendEndpoints.resolve(settings)
        val targetHost = SpeedMath.extractHost(endpoints.pingUrl).ifBlank { "speed.cloudflare.com" }

        val resolved = runCatching { InetAddress.getAllByName(targetHost).toList() }
            .getOrDefault(emptyList())
            .filter { addr -> CustomEndpointValidator.checkAddressRestriction(addr) == null }
        val ipv4Addr = resolved.firstOrNull { it is Inet4Address }
        val ipv6Addr = resolved.firstOrNull { it is Inet6Address }

        val ipv4Rtt = ipv4Addr?.let { probeTcpAddressRttMs(it, port = 443, samples = 3) }
        val ipv6Rtt = ipv6Addr?.let { probeTcpAddressRttMs(it, port = 443, samples = 3) }

        val meta = runCatching { speedTestEngine.fetchEdgeMetadata(settings) }.getOrNull()
        val publicIp = meta?.clientIp?.takeIf { it.isNotBlank() }

        val ipv4Ok = ipv4Rtt != null
        val ipv6Ok = ipv6Rtt != null
        val preference = when {
            ipv4Rtt != null && ipv6Rtt != null -> if (ipv6Rtt <= ipv4Rtt) {
                StackPreference.IPV6_PREFERRED
            } else {
                StackPreference.IPV4_PREFERRED
            }
            ipv4Ok -> StackPreference.IPV4_ONLY
            ipv6Ok -> StackPreference.IPV6_ONLY
            else -> StackPreference.UNREACHABLE
        }
        val delta = if (ipv4Rtt != null && ipv6Rtt != null) abs(ipv4Rtt - ipv6Rtt) else null
        val natClass = classifyNat(
            localIpv4 = localIpv4,
            publicIp = publicIp,
            isVpn = env.isVpn
        )

        DualStackNatResult(
            ipv4Reachable = ipv4Ok,
            ipv4RttMs = ipv4Rtt,
            ipv4ResolvedHost = ipv4Addr?.hostAddress,
            ipv6Reachable = ipv6Ok,
            ipv6RttMs = ipv6Rtt,
            ipv6ResolvedHost = ipv6Addr?.hostAddress,
            stackPreference = preference,
            rttDeltaMs = delta,
            localIpv4 = localIpv4,
            localIpv6 = localIpv6,
            publicIp = publicIp,
            natClassification = natClass,
            measuredAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun runMultiRegionPathDiagnostic(
        settings: UserSettings,
        onRegionCompleted: (List<RegionLatencyProbe>) -> Unit = {}
    ): MultiRegionPathResult = withContext(Dispatchers.IO) {
        val probes = mutableListOf<RegionLatencyProbe>()
        val probeConfig = LatencyTrackerConfig(
            targetSamples = 4,
            maxSamples = 4,
            warmUpProbes = 1,
            intervalMillis = 35L,
            adaptiveSampling = false
        )

        for (region in ServerRegion.entries) {
            val regionEndpoints = BackendEndpoints.resolve(settings.copy(serverRegion = region))
            val report = runCatching {
                latencyTracker.measureLatency(
                    endpoint = regionEndpoints.pingUrl,
                    config = probeConfig
                )
            }.getOrNull()

            val stats = report?.stats
            val reachable = stats != null && stats.receivedCount > 0
            probes += RegionLatencyProbe(
                region = region,
                rttMs = stats?.pingMs?.takeIf { reachable },
                jitterMs = stats?.jitterMs?.takeIf { reachable },
                packetLossPercent = stats?.packetLossPercent ?: 100.0,
                reachable = reachable
            )
            onRegionCompleted(probes.toList())
        }

        val fastest = probes
            .mapNotNull { probe -> probe.rttMs?.takeIf { probe.reachable }?.let { probe to it } }
            .minByOrNull { it.second }
            ?.first

        MultiRegionPathResult(
            probes = probes.toList(),
            fastestRegion = fastest?.region,
            fastestRttMs = fastest?.rttMs,
            measuredAtMillis = System.currentTimeMillis()
        )
    }

    /**
     * Runs a bounded, real-network multi-connection concurrency sweep (`1` to `32` parallel
     * HTTPS streams) against the validated public edge ping endpoint, measuring aggregate
     * req/s, P50/P95/P99 latency, HTTP socket reuse ratio, and client JVM heap delta.
     */
    suspend fun runConcurrencyBenchmark(
        settings: UserSettings,
        preset: ConcurrencySweepPreset = ConcurrencySweepPreset.QUICK_SWEEP,
        onTierCompleted: (List<ConcurrencyTierMetric>) -> Unit = {}
    ): ConcurrencyBenchmarkResult = withContext(Dispatchers.IO) {
        val endpoints = BackendEndpoints.resolve(settings)
        val targetUrl = endpoints.pingUrl
        val targetHost = SpeedMath.extractHost(targetUrl).ifBlank { "speed.cloudflare.com" }

        val maxStreams = (preset.tiers.maxOrNull() ?: 16).coerceIn(1, 32)
        val newConnectionsOpened = AtomicInteger(0)
        val totalConnectionsAcquired = AtomicInteger(0)

        val dispatcher = Dispatcher().apply {
            maxRequests = maxStreams * 2
            maxRequestsPerHost = maxStreams
        }
        val pool = ConnectionPool(maxStreams, 20, TimeUnit.SECONDS)
        val client = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(pool)
            .dns(SafePublicEndpointDns())
            .addInterceptor(SafePublicEndpointInterceptor())
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .eventListener(object : EventListener() {
                override fun connectStart(
                    call: Call,
                    inetSocketAddress: InetSocketAddress,
                    proxy: Proxy
                ) {
                    newConnectionsOpened.incrementAndGet()
                }

                override fun connectionAcquired(call: Call, connection: Connection) {
                    totalConnectionsAcquired.incrementAndGet()
                }
            })
            .build()

        val completedTiers = mutableListOf<ConcurrencyTierMetric>()
        try {
            val runtime = Runtime.getRuntime()
            for (tierConcurrency in preset.tiers) {
                val safeConcurrency = tierConcurrency.coerceIn(1, 32)
                newConnectionsOpened.set(0)
                totalConnectionsAcquired.set(0)

                val heapBeforeBytes = runtime.totalMemory() - runtime.freeMemory()
                val tierLatencies = Collections.synchronizedList(mutableListOf<Double>())
                val failedCount = AtomicInteger(0)
                val tierStartNs = System.nanoTime()

                coroutineScope {
                    (0 until safeConcurrency).map { streamIdx ->
                        async(Dispatchers.IO) {
                            repeat(preset.requestsPerStream) { reqIdx ->
                                val reqStartNs = System.nanoTime()
                                val cacheBuster = "c=${safeConcurrency}_${streamIdx}_${reqIdx}_${reqStartNs}"
                                val sep = if (targetUrl.contains("?")) "&" else "?"
                                val request = Request.Builder()
                                    .url("$targetUrl$sep$cacheBuster")
                                    .get()
                                    .header("Cache-Control", "no-store, no-cache")
                                    .header("Accept-Encoding", "identity")
                                    .build()
                                val ok = runCatching {
                                    client.newCall(request).execute().use { response ->
                                        response.body?.close()
                                        response.isSuccessful || response.code in 200..399
                                    }
                                }.getOrDefault(false)
                                val elapsedMs = (System.nanoTime() - reqStartNs) / 1_000_000.0
                                if (ok) {
                                    tierLatencies.add(elapsedMs)
                                } else {
                                    failedCount.incrementAndGet()
                                }
                            }
                        }
                    }.awaitAll()
                }

                val tierElapsedMs = (System.nanoTime() - tierStartNs) / 1_000_000.0
                val heapAfterBytes = runtime.totalMemory() - runtime.freeMemory()
                val heapDeltaKb = ((heapAfterBytes - heapBeforeBytes) / 1024L).coerceAtLeast(0L)

                val metric = ConcurrencyBenchmarkAnalyzer.buildTierMetric(
                    concurrencyLevel = safeConcurrency,
                    latenciesMs = tierLatencies.toList(),
                    failedRequests = failedCount.get(),
                    elapsedMs = tierElapsedMs,
                    totalConnectionsAcquired = totalConnectionsAcquired.get(),
                    newConnectionsOpened = newConnectionsOpened.get(),
                    heapDeltaKb = heapDeltaKb
                )
                completedTiers += metric
                onTierCompleted(completedTiers.toList())
            }
        } finally {
            pool.evictAll()
            dispatcher.executorService.shutdown()
        }

        ConcurrencyBenchmarkAnalyzer.summarize(
            targetHost = targetHost,
            preset = preset,
            tiers = completedTiers.toList()
        )
    }

    /**
     * Runs a bounded, real-network multi-connection concurrency sweep (`1` to `32` parallel
     * HTTPS streams) against the validated public edge ping endpoint, measuring aggregate
     * req/s, P50/P95/P99 latency, HTTP socket reuse ratio, and client JVM heap delta.
     */
    suspend fun runConcurrencyBenchmark(
        settings: UserSettings,
        preset: ConcurrencySweepPreset = ConcurrencySweepPreset.QUICK_SWEEP,
        onTierCompleted: (List<ConcurrencyTierMetric>) -> Unit = {}
    ): ConcurrencyBenchmarkResult = withContext(Dispatchers.IO) {
        val endpoints = BackendEndpoints.resolve(settings)
        val targetUrl = endpoints.pingUrl
        val targetHost = SpeedMath.extractHost(targetUrl).ifBlank { "speed.cloudflare.com" }

        val maxStreams = (preset.tiers.maxOrNull() ?: 16).coerceIn(1, 32)
        val newConnectionsOpened = AtomicInteger(0)
        val totalConnectionsAcquired = AtomicInteger(0)

        val dispatcher = Dispatcher().apply {
            maxRequests = maxStreams * 2
            maxRequestsPerHost = maxStreams
        }
        val pool = ConnectionPool(maxStreams, 20, TimeUnit.SECONDS)
        val client = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(pool)
            .dns(SafePublicEndpointDns())
            .addInterceptor(SafePublicEndpointInterceptor())
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .eventListener(object : EventListener() {
                override fun connectStart(
                    call: Call,
                    inetSocketAddress: InetSocketAddress,
                    proxy: Proxy
                ) {
                    newConnectionsOpened.incrementAndGet()
                }

                override fun connectionAcquired(call: Call, connection: Connection) {
                    totalConnectionsAcquired.incrementAndGet()
                }
            })
            .build()

        val completedTiers = mutableListOf<ConcurrencyTierMetric>()
        try {
            val runtime = Runtime.getRuntime()
            for (tierConcurrency in preset.tiers) {
                val safeConcurrency = tierConcurrency.coerceIn(1, 32)
                newConnectionsOpened.set(0)
                totalConnectionsAcquired.set(0)

                val heapBeforeBytes = runtime.totalMemory() - runtime.freeMemory()
                val tierLatencies = Collections.synchronizedList(mutableListOf<Double>())
                val failedCount = AtomicInteger(0)
                val tierStartNs = System.nanoTime()

                coroutineScope {
                    (0 until safeConcurrency).map { streamIdx ->
                        async(Dispatchers.IO) {
                            repeat(preset.requestsPerStream) { reqIdx ->
                                val reqStartNs = System.nanoTime()
                                val cacheBuster = "c=${safeConcurrency}_${streamIdx}_${reqIdx}_${reqStartNs}"
                                val sep = if (targetUrl.contains("?")) "&" else "?"
                                val request = Request.Builder()
                                    .url("$targetUrl$sep$cacheBuster")
                                    .get()
                                    .header("Cache-Control", "no-store, no-cache")
                                    .header("Accept-Encoding", "identity")
                                    .build()
                                val ok = runCatching {
                                    client.newCall(request).execute().use { response ->
                                        response.body?.close()
                                        response.isSuccessful || response.code in 200..399
                                    }
                                }.getOrDefault(false)
                                val elapsedMs = (System.nanoTime() - reqStartNs) / 1_000_000.0
                                if (ok) {
                                    tierLatencies.add(elapsedMs)
                                } else {
                                    failedCount.incrementAndGet()
                                }
                            }
                        }
                    }.awaitAll()
                }

                val tierElapsedMs = (System.nanoTime() - tierStartNs) / 1_000_000.0
                val heapAfterBytes = runtime.totalMemory() - runtime.freeMemory()
                val heapDeltaKb = ((heapAfterBytes - heapBeforeBytes) / 1024L).coerceAtLeast(0L)

                val metric = ConcurrencyBenchmarkAnalyzer.buildTierMetric(
                    concurrencyLevel = safeConcurrency,
                    latenciesMs = tierLatencies.toList(),
                    failedRequests = failedCount.get(),
                    elapsedMs = tierElapsedMs,
                    totalConnectionsAcquired = totalConnectionsAcquired.get(),
                    newConnectionsOpened = newConnectionsOpened.get(),
                    heapDeltaKb = heapDeltaKb
                )
                completedTiers += metric
                onTierCompleted(completedTiers.toList())
            }
        } finally {
            pool.evictAll()
            dispatcher.executorService.shutdown()
        }

        ConcurrencyBenchmarkAnalyzer.summarize(
            targetHost = targetHost,
            preset = preset,
            tiers = completedTiers.toList()
        )
    }

    private fun probeGatewayRttMs(gatewayIp: String): Double? {
        val candidatePorts = listOf(80, 443, 53)
        val inet = runCatching { InetAddress.getByName(gatewayIp) }.getOrNull() ?: return null

        for (port in candidatePorts) {
            val rtt = probeTcpAddressRttMs(inet, port = port, samples = 3, timeoutMs = 800)
            if (rtt != null) return rtt
        }

        // Fallback to InetAddress.isReachable (ICMP echo / TCP port 7)
        val samples = mutableListOf<Double>()
        repeat(3) {
            val startNs = System.nanoTime()
            val ok = runCatching { inet.isReachable(1_000) }.getOrDefault(false)
            if (ok) {
                samples += (System.nanoTime() - startNs) / 1_000_000.0
            }
        }
        return SpeedMath.calculateMedian(samples)
    }

    private fun probeTcpAddressRttMs(
        address: InetAddress,
        port: Int,
        samples: Int = 3,
        timeoutMs: Int = 1_500
    ): Double? {
        val rtts = mutableListOf<Double>()
        repeat(samples) {
            val startNs = System.nanoTime()
            val connected = runCatching {
                Socket().use { socket ->
                    socket.tcpNoDelay = true
                    socket.connect(InetSocketAddress(address, port), timeoutMs)
                }
                true
            }.getOrDefault(false)
            if (connected) {
                rtts += (System.nanoTime() - startNs) / 1_000_000.0
            }
        }
        return SpeedMath.calculateMedian(rtts)
    }

    companion object {
        /**
         * Pure NAT / CGNAT classification helper verified by unit tests.
         */
        fun classifyNat(
            localIpv4: String?,
            publicIp: String?,
            isVpn: Boolean
        ): NatClassification {
            if (isVpn) return NatClassification.DOUBLE_NAT_OR_VPN
            if (SpeedMath.isCgnatIpv4(localIpv4) || SpeedMath.isCgnatIpv4(publicIp)) {
                return NatClassification.CGNAT
            }
            if (!localIpv4.isNullOrBlank() && !publicIp.isNullOrBlank() && localIpv4 == publicIp) {
                return NatClassification.DIRECT_PUBLIC
            }
            if (SpeedMath.isPrivateRfc1918Ipv4(localIpv4)) {
                return NatClassification.STANDARD_NAT
            }
            if (!localIpv4.isNullOrBlank()) {
                return NatClassification.DIRECT_PUBLIC
            }
            return NatClassification.UNKNOWN
        }
    }
}
