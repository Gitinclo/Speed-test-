package com.example

import com.example.data.network.LatencyTracker
import com.example.data.network.LatencyTrackerConfig
import com.example.data.network.PingProbeExecutor
import com.example.data.network.PingProbeResult
import com.example.data.network.ProbeStrategy
import com.example.data.network.SpeedTestEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

class LatencyTrackerTest {

    @Test
    fun `latency tracker trims spikes and computes exact ping median p95 pdv and rfc3550 jitter`() = runBlocking {
        // 1 warm-up probe (250ms, excluded) + 6 measured probes with one 180ms outlier
        val scriptedRtts = listOf(12.0, 14.0, 13.0, 180.0, 15.0, 11.0)
        var warmUpsSeen = 0

        val executor = PingProbeExecutor { _, seq, _, _ ->
            if (seq <= 0) {
                warmUpsSeen++
                PingProbeResult.Success(sequenceNumber = seq, rttMs = 250.0)
            } else {
                PingProbeResult.Success(sequenceNumber = seq, rttMs = scriptedRtts[seq - 1])
            }
        }

        val tracker = LatencyTracker(probeExecutor = executor)
        val report = tracker.measureLatency(
            endpoint = "https://speed.example.test/ping",
            config = LatencyTrackerConfig(
                targetSamples = 6,
                warmUpProbes = 1,
                intervalMillis = 0L,
                adaptiveSampling = false
            )
        )

        assertEquals(1, warmUpsSeen)
        assertEquals(6, report.stats.sentCount)
        assertEquals(6, report.stats.receivedCount)
        assertEquals(0.0, report.stats.packetLossPercent, 0.001)
        assertEquals(5, report.stats.trimmedSampleCount)
        // Trimmed chronological samples: [12, 14, 13, 15, 11] -> mean = 65 / 5 = 13.0 ms
        assertEquals(13.0, report.stats.pingMs, 0.01)
        // Consecutive deltas: |14-12|=2, |13-14|=1, |15-13|=2, |11-15|=4 -> PDV jitter = 9 / 4 = 2.25 ms
        assertEquals(2.25, report.stats.jitterMs, 0.01)
        assertTrue("Expected positive RFC 3550 smoothed jitter", report.stats.rfc3550JitterMs > 0.0)
        assertEquals(11.0, report.stats.minMs, 0.01)
        assertEquals(180.0, report.stats.maxMs, 0.01)
        assertEquals(13.5, report.stats.medianMs, 0.01)
        assertEquals(180.0, report.stats.p95Ms, 0.01)
        assertFalse(report.adaptedSampleCount)
    }

    @Test
    fun `adaptive sample sizing stops early on stable links and extends on high variance links`() = runBlocking {
        // Stable link: tight 20ms +/- 0.2ms samples -> stops right at targetSamples (6)
        val stableTracker = LatencyTracker(
            probeExecutor = { _, seq, _, _ ->
                PingProbeResult.Success(seq, 20.0 + (seq % 2) * 0.2)
            }
        )
        val stableReport = stableTracker.measureLatency(
            endpoint = "https://speed.example.test/ping",
            config = LatencyTrackerConfig(
                targetSamples = 6,
                maxSamples = 16,
                warmUpProbes = 0,
                intervalMillis = 0L,
                adaptiveSampling = true,
                convergenceStdErrorMs = 1.0
            )
        )
        assertEquals(6, stableReport.stats.sentCount)
        assertFalse(stableReport.adaptedSampleCount)
        assertTrue(stableReport.stats.isConverged)

        // Noisy link: alternating 15ms and 95ms -> fails convergence -> adapts up to maxSamples (14)
        val noisyTracker = LatencyTracker(
            probeExecutor = { _, seq, _, _ ->
                val rtt = if (seq % 2 == 0) 95.0 else 15.0
                PingProbeResult.Success(seq, rtt)
            }
        )
        val noisyReport = noisyTracker.measureLatency(
            endpoint = "https://speed.example.test/ping",
            config = LatencyTrackerConfig(
                targetSamples = 6,
                maxSamples = 14,
                warmUpProbes = 0,
                intervalMillis = 0L,
                adaptiveSampling = true,
                convergenceStdErrorMs = 1.0
            )
        )
        assertEquals(14, noisyReport.stats.sentCount)
        assertTrue(noisyReport.adaptedSampleCount)
    }

    @Test
    fun `latency tracker clamps out-of-range sample sizes and tracks packet loss accurately`() = runBlocking {
        val configTiny = LatencyTrackerConfig(targetSamples = 1, minSamples = 1, maxSamples = 200)
        assertEquals(LatencyTrackerConfig.MIN_SAMPLE_SIZE, configTiny.effectiveMinSamples)
        assertEquals(LatencyTrackerConfig.MIN_SAMPLE_SIZE, configTiny.effectiveTargetSamples)
        assertEquals(LatencyTrackerConfig.MAX_SAMPLE_SIZE, configTiny.effectiveMaxSamples)

        // 2 out of 10 probes fail -> 20% packet loss
        val lossyTracker = LatencyTracker(
            probeExecutor = { _, seq, _, _ ->
                if (seq == 3 || seq == 7) {
                    PingProbeResult.Failed(seq, "Request timed out")
                } else {
                    PingProbeResult.Success(seq, 22.0 + (seq % 3))
                }
            }
        )
        val report = lossyTracker.measureLatency(
            endpoint = "https://speed.example.test/ping",
            config = LatencyTrackerConfig(
                targetSamples = 10,
                warmUpProbes = 0,
                intervalMillis = 0L,
                adaptiveSampling = false
            )
        )
        assertEquals(10, report.stats.sentCount)
        assertEquals(8, report.stats.receivedCount)
        assertEquals(20.0, report.stats.packetLossPercent, 0.01)

        // 100% packet loss throws IOException
        val deadTracker = LatencyTracker(
            probeExecutor = { _, seq, _, _ -> PingProbeResult.Failed(seq, "Host unreachable") }
        )
        var threw = false
        try {
            deadTracker.measureLatency(
                endpoint = "https://unreachable.test/ping",
                config = LatencyTrackerConfig(
                    targetSamples = 4,
                    warmUpProbes = 0,
                    intervalMillis = 0L,
                    adaptiveSampling = false
                )
            )
        } catch (_: IOException) {
            threw = true
        }
        assertTrue("Expected IOException when all probes fail", threw)
    }

    @Test
    fun `trackLatency reactive flow executes cache-busted HTTP zero-byte probes via OkHttp`() = runBlocking {
        val totalCalls = AtomicInteger(0)
        val mockClient = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .addInterceptor { chain ->
                val req = chain.request()
                totalCalls.incrementAndGet()
                assertTrue(req.url.toString().contains("cb="))
                assertTrue(req.header("Cache-Control")?.contains("no-store") == true)
                assertEquals("identity", req.header("Accept-Encoding"))
                Thread.sleep(5L)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_2)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        val tracker = LatencyTracker(okHttpClient = mockClient)
        val snapshots = tracker.trackLatency(
            endpoint = "https://speed.example.test/__down?bytes=0",
            config = LatencyTrackerConfig(
                targetSamples = 5,
                warmUpProbes = 1,
                intervalMillis = 0L,
                adaptiveSampling = false
            )
        ).toList()

        assertEquals(5, snapshots.size)
        // 1 warm-up + 5 measured = 6 total HTTP requests
        assertEquals(6, totalCalls.get())
        assertTrue(snapshots.last().stats.pingMs >= 4.0)
        assertEquals(0.0, snapshots.last().stats.packetLossPercent, 0.001)

        // Also verify SpeedTestEngine delegates cleanly to LatencyTracker
        val engine = SpeedTestEngine(okHttpClient = mockClient, latencyTracker = tracker)
        val updates = mutableListOf<Double?>()
        val (ping, jitter) = engine.measurePingAndJitter(
            pingUrl = "https://speed.example.test/__down?bytes=0",
            probeCount = 4
        ) { updates += it.minPingMs }
        assertTrue(ping >= 4.0)
        assertTrue(jitter >= 0.0)
        assertNotNull(updates.lastOrNull())
    }

    @Test
    fun `tcp handshake probe measures loopback socket RTT and parses endpoint host and port`() = runBlocking {
        assertEquals("speed.cloudflare.com" to 443, LatencyTracker.parseHostAndPort("https://speed.cloudflare.com/__down?bytes=0"))
        assertEquals("192.168.1.5" to 8080, LatencyTracker.parseHostAndPort("http://192.168.1.5:8080/ping"))
        assertEquals("example.org" to 443, LatencyTracker.parseHostAndPort("example.org"))

        ServerSocket(0).use { server ->
            server.soTimeout = 2_000
            val acceptJob = launch(Dispatchers.IO) {
                runCatching { server.accept().close() }
            }
            val tracker = LatencyTracker(enforcePublicEndpoints = false)
            val probe = tracker.probeOnce(
                endpoint = "http://127.0.0.1:${server.localPort}/ping",
                timeoutMillis = 1_500L,
                strategy = ProbeStrategy.TCP_HANDSHAKE
            )
            acceptJob.join()
            assertTrue("Expected successful TCP handshake probe", probe is PingProbeResult.Success)
            assertTrue((probe as PingProbeResult.Success).rttMs >= 0.0)
        }
    }

    @Test
    fun `rolling latency window enforces bounded sample capacity and evicts oldest readings`() {
        val tracker = LatencyTracker()
        val window = tracker.createRollingWindow(maxWindowSize = 4)
        listOf(100.0, 90.0, 20.0, 22.0, 24.0, 26.0).forEach { window.recordSuccess(it) }

        val retained = window.snapshotSamples()
        assertEquals(listOf(20.0, 22.0, 24.0, 26.0), retained)
        val stats = window.snapshotStats()
        assertEquals(23.0, stats.medianMs, 0.01)
        assertEquals(20.0, stats.minMs, 0.01)
        assertEquals(26.0, stats.maxMs, 0.01)
    }
}
