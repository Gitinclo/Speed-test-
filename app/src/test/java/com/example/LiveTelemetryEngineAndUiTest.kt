package com.example

import androidx.compose.foundation.layout.size
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.data.network.LatencyTracker
import com.example.data.network.PingProbeResult
import com.example.data.network.ProbeStrategy
import com.example.data.network.RotatingPayloadPool
import com.example.data.network.UncompressibleUploadBody
import com.example.domain.math.SpeedMath
import com.example.domain.model.EdgeMetadata
import com.example.domain.model.LatencySample
import com.example.domain.model.LatencySamplePhase
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedTestUiState
import com.example.domain.model.SpeedUnit
import com.example.domain.model.StabilityGrade
import com.example.domain.model.ThroughputStability
import com.example.domain.model.UserSettings
import com.example.ui.components.ChartActiveSeries
import com.example.ui.components.RealtimeBandwidthChart
import com.example.ui.screens.TestDashboardScreen
import com.example.ui.theme.PulseNetTheme
import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h1200dp")
class LiveTelemetryEngineAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `calculateThroughputStability excludes warm-up and classifies steady variable and unstable links`() {
        val warmUpOnly = listOf(
            SpeedSample(200L, 12.0, isWarmUp = true),
            SpeedSample(400L, 45.0, isWarmUp = true),
            SpeedSample(600L, 110.0, isWarmUp = true),
            SpeedSample(800L, 220.0, isWarmUp = true),
            SpeedSample(1000L, 310.0, isWarmUp = true)
        )
        assertEquals(StabilityGrade.CALIBRATING, SpeedMath.calculateThroughputStability(warmUpOnly).grade)

        val steadySamples = listOf(
            SpeedSample(500L, 40.0, isWarmUp = true),
            SpeedSample(1600L, 298.0, isWarmUp = false),
            SpeedSample(1800L, 302.0, isWarmUp = false),
            SpeedSample(2000L, 305.0, isWarmUp = false),
            SpeedSample(2200L, 296.0, isWarmUp = false),
            SpeedSample(2400L, 301.0, isWarmUp = false)
        )
        val steady = SpeedMath.calculateThroughputStability(steadySamples)
        assertEquals(StabilityGrade.STEADY, steady.grade)
        assertEquals(5, steady.sampleCount)
        assertTrue(steady.coefficientOfVariationPercent < 12.0)

        val variableSamples = listOf(
            SpeedSample(1600L, 200.0, isWarmUp = false),
            SpeedSample(1800L, 240.0, isWarmUp = false),
            SpeedSample(2000L, 180.0, isWarmUp = false),
            SpeedSample(2200L, 270.0, isWarmUp = false),
            SpeedSample(2400L, 210.0, isWarmUp = false)
        )
        val variable = SpeedMath.calculateThroughputStability(variableSamples)
        assertEquals(StabilityGrade.VARIABLE, variable.grade)
        assertTrue(variable.coefficientOfVariationPercent in 12.0..28.0)

        val unstableSamples = listOf(
            SpeedSample(1600L, 420.0, isWarmUp = false),
            SpeedSample(1800L, 95.0, isWarmUp = false),
            SpeedSample(2000L, 390.0, isWarmUp = false),
            SpeedSample(2200L, 60.0, isWarmUp = false),
            SpeedSample(2400L, 350.0, isWarmUp = false)
        )
        val unstable = SpeedMath.calculateThroughputStability(unstableSamples)
        assertEquals(StabilityGrade.UNSTABLE, unstable.grade)
        assertTrue(unstable.coefficientOfVariationPercent >= 28.0)
    }

    @Test
    fun `calculatePerStreamWindowMbps computes accurate decimal Mbps per parallel stream`() {
        val snapshots = listOf(
            0L to longArrayOf(0L, 0L, 0L, 0L),
            400L to longArrayOf(1_000_000L, 500_000L, 2_000_000L, 0L),
            1_000L to longArrayOf(7_250_000L, 3_625_000L, 14_500_000L, 0L)
        )
        // Over 600ms (400ms -> 1000ms):
        // stream 0: 6,250,000 bytes * 8 / 0.6s / 1e6 = 83.333 Mbps
        // stream 1: 3,125,000 bytes * 8 / 0.6s / 1e6 = 41.667 Mbps
        // stream 2: 12,500,000 bytes * 8 / 0.6s / 1e6 = 166.667 Mbps
        // stream 3: 0 bytes -> 0.0 Mbps
        val rates = SpeedMath.calculatePerStreamWindowMbps(snapshots, windowMillis = 600L)
        assertEquals(4, rates.size)
        assertEquals(83.333, rates[0], 0.05)
        assertEquals(41.667, rates[1], 0.05)
        assertEquals(166.667, rates[2], 0.05)
        assertEquals(0.0, rates[3], 0.001)
    }

    @Test
    fun `UncompressibleUploadBody attributes bytes to both total and per-stream AtomicLongArray`() {
        val pool = RotatingPayloadPool(slotCount = 2, slotSizeBytes = 64 * 1024, seed = 42L)
        val total = AtomicLong(0L)
        val perStream = AtomicLongArray(4)
        val body = UncompressibleUploadBody(
            payloadPool = pool,
            totalPayloadBytes = 192L * 1024L,
            bytesCounter = total,
            isActive = { true },
            streamIndex = 2,
            writeSliceBytes = 32 * 1024,
            perStreamBytesCounter = perStream
        )
        val sink = Buffer()
        body.writeTo(sink)

        assertEquals(192L * 1024L, total.get())
        assertEquals(0L, perStream.get(0))
        assertEquals(0L, perStream.get(1))
        assertEquals(192L * 1024L, perStream.get(2))
        assertEquals(0L, perStream.get(3))
    }

    @Test
    fun `LatencyTracker TCP handshake strategy blocks loopback and RFC1918 SSRF targets`() = runBlocking {
        val tracker = LatencyTracker()
        val blockedTargets = listOf(
            "https://127.0.0.1:443",
            "https://10.0.0.1:443",
            "https://192.168.1.1:80",
            "https://169.254.169.254:80"
        )
        for (target in blockedTargets) {
            val result = tracker.probeOnce(
                endpoint = target,
                timeoutMillis = 500L,
                strategy = ProbeStrategy.TCP_HANDSHAKE
            )
            assertTrue("Expected SSRF block for $target", result is PingProbeResult.Failed)
            val reason = (result as PingProbeResult.Failed).reason
            assertTrue("Unexpected reason for $target: $reason", reason.contains("Blocked non-public"))
        }
    }

    @Test
    fun `dashboard renders live telemetry cockpit stream lanes and gauge RTT delta during active download`() {
        val activeState = SpeedTestUiState.TestingDownload(
            networkEnv = NetworkEnvironment(
                transport = NetworkTransport.WIFI,
                isConnected = true,
                isMetered = false,
                isValidated = true
            ),
            edgeMetadata = EdgeMetadata(
                ispName = "PulseFiber",
                edgeColo = "BOM",
                city = "Mumbai"
            ),
            progress = 0.55f,
            liveSpeedMbps = 428.5,
            pingMs = 12.0,
            jitterMs = 1.6,
            loadedPingMs = 40.0,
            samples = listOf(
                SpeedSample(500L, 180.0, isWarmUp = true),
                SpeedSample(2000L, 420.0, isWarmUp = false),
                SpeedSample(4000L, 432.0, isWarmUp = false),
                SpeedSample(6000L, 428.5, isWarmUp = false)
            ),
            bytesTransferred = 148_500_000L,
            isWarmUp = false,
            streamThroughputMbps = listOf(108.0, 105.0, 110.5, 105.0),
            loadedLatencySamples = listOf(
                LatencySample(1000L, 36.0, LatencySamplePhase.LOADED_DOWNLOAD),
                LatencySample(2500L, 42.0, LatencySamplePhase.LOADED_DOWNLOAD),
                LatencySample(4500L, 40.0, LatencySamplePhase.LOADED_DOWNLOAD)
            ),
            pingProbeSamples = listOf(
                LatencySample(100L, 11.8, LatencySamplePhase.IDLE_PING),
                LatencySample(250L, 12.2, LatencySamplePhase.IDLE_PING)
            ),
            stability = ThroughputStability(
                coefficientOfVariationPercent = 4.2,
                grade = StabilityGrade.STEADY,
                sampleCount = 12
            ),
            negotiatedProtocol = "h2",
            remainingMillis = 5_400L
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PulseNetTheme {
                androidx.compose.foundation.layout.Box(
                    modifier = androidx.compose.ui.Modifier
                        .size(width = 412.dp, height = 1200.dp)
                ) {
                    TestDashboardScreen(
                        uiState = activeState,
                        settings = UserSettings(parallelStreams = 4),
                        recentRecords = emptyList(),
                        showMeteredWarning = false,
                        snackbarHostState = SnackbarHostState(),
                        onToggleUnit = {},
                        onStartClick = {},
                        onAbortClick = {},
                        onConfirmMetered = {},
                        onDismissMetered = {},
                        onRefreshNetwork = {}
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.onNodeWithTag("gauge_loaded_delta_label").assertIsDisplayed()
        composeRule.onNodeWithTag("live_telemetry_cockpit").assertIsDisplayed()
        composeRule.onNodeWithTag("cockpit_protocol_pill").assertTextContains("HTTP/2", substring = true)
        composeRule.onNodeWithTag("cockpit_stability_pill").assertTextContains("Steady", substring = true)
        composeRule.onNodeWithTag("cockpit_bloat_pill").assertTextContains("+28 ms", substring = true)
        composeRule.onNodeWithTag("cockpit_stream_lanes").assertIsDisplayed()
        composeRule.onNodeWithTag("cockpit_eta_label").assertTextContains("5.4s", substring = true)
    }

    @Test
    fun `RealtimeBandwidthChart switches cleanly between Throughput and Latency & Bloat oscilloscope`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PulseNetTheme {
                RealtimeBandwidthChart(
                    downloadSamples = listOf(
                        SpeedSample(1000L, 220.0, isWarmUp = true),
                        SpeedSample(3000L, 380.0, isWarmUp = false)
                    ),
                    uploadSamples = listOf(
                        SpeedSample(1000L, 95.0, isWarmUp = true),
                        SpeedSample(3000L, 145.0, isWarmUp = false)
                    ),
                    durationSeconds = 12,
                    unit = SpeedUnit.MBPS,
                    activeSeries = ChartActiveSeries.DOWNLOAD,
                    idlePingMs = 14.0,
                    pingProbeSamples = listOf(
                        LatencySample(100L, 13.5, LatencySamplePhase.IDLE_PING),
                        LatencySample(250L, 14.5, LatencySamplePhase.IDLE_PING)
                    ),
                    loadedDownloadLatencySamples = listOf(
                        LatencySample(1000L, 38.0, LatencySamplePhase.LOADED_DOWNLOAD),
                        LatencySample(3000L, 46.0, LatencySamplePhase.LOADED_DOWNLOAD)
                    ),
                    loadedUploadLatencySamples = listOf(
                        LatencySample(1500L, 52.0, LatencySamplePhase.LOADED_UPLOAD)
                    )
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.onNodeWithTag("chart_mode_throughput_tab").assertIsDisplayed()
        composeRule.onNodeWithTag("chart_mode_latency_tab").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeBy(200L)
        composeRule.onNodeWithTag("latency_oscilloscope_canvas").assertIsDisplayed()

        composeRule.onNodeWithTag("chart_mode_throughput_tab").performClick()
        composeRule.mainClock.advanceTimeBy(200L)
        composeRule.onNodeWithTag("realtime_bandwidth_chart").assertIsDisplayed()
    }
}
