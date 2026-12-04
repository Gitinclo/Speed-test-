package com.example

import android.content.Context
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.SpeedTestExportPayload
import com.example.data.export.SpeedTestShareExporter
import com.example.data.local.HistoryRepository
import com.example.data.local.PulseNetDatabase
import com.example.data.local.SettingsRepository
import com.example.data.network.NetworkDiagnosticsEngine
import com.example.domain.diagnostics.AppReadinessEvaluator
import com.example.domain.diagnostics.BottleneckAnalyzer
import com.example.domain.diagnostics.BottleneckVerdict
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.DualStackNatResult
import com.example.domain.diagnostics.LanWanDiagnosticResult
import com.example.domain.diagnostics.MultiRegionPathResult
import com.example.domain.diagnostics.NatClassification
import com.example.domain.diagnostics.ReadinessCategory
import com.example.domain.diagnostics.ReadinessTier
import com.example.domain.diagnostics.RegionLatencyProbe
import com.example.domain.diagnostics.StackPreference
import com.example.domain.math.SpeedMath
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.HttpProtocolPreference
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.ui.components.AppReadinessCard
import com.example.ui.components.MeasurementTruthCard
import com.example.ui.components.QuickSettingsDialog
import com.example.ui.components.ShareReportBottomSheet
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.DiagnosticsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PulseNet2027ProTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: PulseNetDatabase
    private lateinit var historyRepository: HistoryRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        historyRepository = HistoryRepository(database.speedTestDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun speedMath_gbps_percentiles_mos_and_cgnatHelpers_areAccurate() {
        // Gbps unit conversion & formatting
        assertEquals(0.85, SpeedMath.convertMbpsForUnit(850.0, SpeedUnit.GBPS), 0.0001)
        assertEquals("0.85", SpeedMath.formatSpeedForUnit(850.0, SpeedUnit.GBPS))
        assertEquals("Gbps", SpeedMath.unitShortLabel(SpeedUnit.GBPS))

        // Percentiles
        val values = listOf(100.0, 200.0, 300.0, 400.0, 500.0)
        assertEquals(300.0, SpeedMath.calculatePercentile(values, 50.0)!!, 0.001)
        assertEquals(480.0, SpeedMath.calculatePercentile(values, 95.0)!!, 0.001)
        assertEquals(496.0, SpeedMath.calculatePercentile(values, 99.0)!!, 0.001)

        // ITU-T G.107 MOS
        val fiberMos = SpeedMath.calculateMosScore(latencyMs = 12.0, jitterMs = 1.5, packetLossPercent = 0.0)
        val poorMos = SpeedMath.calculateMosScore(latencyMs = 350.0, jitterMs = 60.0, packetLossPercent = 6.0)
        assertTrue("Expected fiber MOS >= 4.2, got $fiberMos", fiberMos >= 4.2)
        assertTrue("Expected poor link MOS < 3.4, got $poorMos", poorMos < 3.4)

        // CGNAT (100.64.0.0/10) and RFC 1918 checks
        assertTrue(SpeedMath.isCgnatIpv4("100.64.0.1"))
        assertTrue(SpeedMath.isCgnatIpv4("100.127.255.254"))
        assertFalse(SpeedMath.isCgnatIpv4("100.63.255.255"))
        assertFalse(SpeedMath.isCgnatIpv4("100.128.0.1"))
        assertTrue(SpeedMath.isPrivateRfc1918Ipv4("192.168.1.42"))
        assertTrue(SpeedMath.isPrivateRfc1918Ipv4("10.0.0.12"))
        assertTrue(SpeedMath.isPrivateRfc1918Ipv4("172.16.5.9"))
        assertFalse(SpeedMath.isPrivateRfc1918Ipv4("1.1.1.1"))
    }

    @Test
    fun appReadinessEvaluator_classifiesFiberOptimalAndDegradedCorrectly() {
        val fiberRecord = sampleRecord(
            downloadMbps = 480.0,
            uploadMbps = 320.0,
            pingMs = 11.0,
            jitterMs = 1.4,
            rfc3550JitterMs = 1.6,
            packetLossPercent = 0.0,
            bufferbloatGrade = BufferbloatGrade.A_PLUS
        )
        val fiberReport = AppReadinessEvaluator.evaluate(fiberRecord)
        assertTrue(fiberReport.mosScore >= 4.2)
        assertTrue(fiberReport.items.all { it.tier == ReadinessTier.OPTIMAL })

        val badRecord = sampleRecord(
            downloadMbps = 4.5,
            uploadMbps = 0.9,
            pingMs = 190.0,
            jitterMs = 45.0,
            rfc3550JitterMs = 52.0,
            packetLossPercent = 5.0,
            bufferbloatGrade = BufferbloatGrade.F
        )
        val badReport = AppReadinessEvaluator.evaluate(badRecord)
        val gaming = badReport.items.first { it.category == ReadinessCategory.CLOUD_GAMING }
        val streaming = badReport.items.first { it.category == ReadinessCategory.STREAMING_4K }
        assertEquals(ReadinessTier.DEGRADED, gaming.tier)
        assertEquals(ReadinessTier.DEGRADED, streaming.tier)
    }

    @Test
    fun bottleneckAnalyzer_and_natClassifier_identifyRootCauses() {
        val weakWifiEnv = NetworkEnvironment(
            transport = NetworkTransport.WIFI,
            isConnected = true,
            wifiRssiDbm = -81,
            wifiLinkSpeedMbps = 65,
            wifiFrequencyMhz = 2437
        )
        val localResult = BottleneckAnalyzer.analyze(
            env = weakWifiEnv,
            gatewayIp = "192.168.1.1",
            gatewayRttMs = 24.5,
            wanRttMs = 38.0,
            latestRecord = null
        )
        assertEquals(BottleneckVerdict.LOCAL_WIFI_OR_ROUTER, localResult.verdict)

        val goodWifiEnv = NetworkEnvironment(
            transport = NetworkTransport.WIFI,
            isConnected = true,
            wifiRssiDbm = -48,
            wifiLinkSpeedMbps = 866,
            wifiFrequencyMhz = 5180
        )
        val wanResult = BottleneckAnalyzer.analyze(
            env = goodWifiEnv,
            gatewayIp = "192.168.1.1",
            gatewayRttMs = 2.1,
            wanRttMs = 118.0,
            latestRecord = null
        )
        assertEquals(BottleneckVerdict.ISP_OR_WAN, wanResult.verdict)

        val bloatResult = BottleneckAnalyzer.analyze(
            env = goodWifiEnv,
            gatewayIp = "192.168.1.1",
            gatewayRttMs = 1.9,
            wanRttMs = 18.0,
            latestRecord = sampleRecord(bufferbloatGrade = BufferbloatGrade.D)
        )
        assertEquals(BottleneckVerdict.ROUTER_BUFFERBLOAT, bloatResult.verdict)

        // NAT classifications
        assertEquals(
            NatClassification.CGNAT,
            NetworkDiagnosticsEngine.classifyNat("100.100.12.5", "203.0.113.10", isVpn = false)
        )
        assertEquals(
            NatClassification.STANDARD_NAT,
            NetworkDiagnosticsEngine.classifyNat("192.168.1.50", "203.0.113.10", isVpn = false)
        )
        assertEquals(
            NatClassification.DIRECT_PUBLIC,
            NetworkDiagnosticsEngine.classifyNat("198.51.100.5", "198.51.100.5", isVpn = false)
        )
        assertEquals(
            NatClassification.DOUBLE_NAT_OR_VPN,
            NetworkDiagnosticsEngine.classifyNat("10.8.0.2", "203.0.113.10", isVpn = true)
        )
    }

    @Test
    fun roomV4Persistence_and_settingsDataStore_roundTripProFields() = runBlocking {
        val original = sampleRecord(
            singleStreamDownloadMbps = 215.4,
            p50DownloadMbps = 460.0,
            p95DownloadMbps = 510.0,
            p99DownloadMbps = 528.0,
            peakDownloadMbps = 535.2,
            rfc3550JitterMs = 2.1,
            packetLossPercent = 0.0,
            httpProtocol = "h2",
            mosScore = 4.38
        )
        historyRepository.saveRecord(original)
        val stored = historyRepository.observeAllRecords().first().first()
        assertEquals(215.4, stored.singleStreamDownloadMbps!!, 0.01)
        assertEquals(460.0, stored.p50DownloadMbps!!, 0.01)
        assertEquals(510.0, stored.p95DownloadMbps!!, 0.01)
        assertEquals(2.1, stored.rfc3550JitterMs!!, 0.01)
        assertEquals("h2", stored.httpProtocol)
        assertEquals(4.38, stored.mosScore!!, 0.01)

        // DataStore 3-way unit cycle & Pro settings
        val file = File(context.cacheDir, "pro_settings_${System.nanoTime()}.preferences_pb")
        val ds = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file }
        )
        val settingsRepo = SettingsRepository(ds)
        assertEquals(SpeedUnit.MBPS, settingsRepo.getCurrentSettings().speedUnit)
        settingsRepo.toggleSpeedUnit()
        assertEquals(SpeedUnit.MB_PER_SEC, settingsRepo.getCurrentSettings().speedUnit)
        settingsRepo.toggleSpeedUnit()
        assertEquals(SpeedUnit.GBPS, settingsRepo.getCurrentSettings().speedUnit)
        settingsRepo.toggleSpeedUnit()
        assertEquals(SpeedUnit.MBPS, settingsRepo.getCurrentSettings().speedUnit)

        settingsRepo.setHttpProtocolPreference(HttpProtocolPreference.FORCE_HTTP1_1)
        settingsRepo.setSingleStreamComparisonEnabled(true)
        val updated = settingsRepo.getCurrentSettings()
        assertEquals(HttpProtocolPreference.FORCE_HTTP1_1, updated.httpProtocolPreference)
        assertTrue(updated.singleStreamComparisonEnabled)
    }

    @Test
    fun exporter_generatesValidJsonV11_and_rfc4180Csv() {
        val record = sampleRecord(
            ispName = "Fiber, \"Pro\" ISP",
            singleStreamDownloadMbps = 220.0,
            p50DownloadMbps = 450.0,
            p95DownloadMbps = 505.0,
            rfc3550JitterMs = 1.9,
            packetLossPercent = 0.2,
            httpProtocol = "h2",
            mosScore = 4.35
        )
        val jsonStr = SpeedTestShareExporter.buildSummaryJson(
            record = record,
            unit = SpeedUnit.GBPS,
            serverRegion = ServerRegion.EU_CENTRAL,
            testMode = TestMode.THOROUGH
        )
        val decoded = Json.decodeFromString<SpeedTestExportPayload>(jsonStr)
        assertEquals("1.1", decoded.schemaVersion)
        assertEquals("Gbps", decoded.displayUnit)
        assertEquals(220.0, decoded.singleStreamDownloadMbps!!, 0.01)
        assertEquals(4.35, decoded.mosScore!!, 0.01)
        assertEquals("h2", decoded.httpProtocol)

        val csv = SpeedTestShareExporter.buildSingleRecordCsv(
            record = record,
            serverRegion = ServerRegion.EU_CENTRAL,
            testMode = TestMode.THOROUGH
        )
        val lines = csv.trim().lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("mos_score"))
        assertTrue(lines[0].contains("single_stream_download_mbps"))
        assertTrue(lines[1].contains("\"Fiber, \"\"Pro\"\" ISP\""))
        assertTrue(lines[1].contains("4.35"))

        val csvFile = SpeedTestShareExporter.writeCsvFile(
            context = context,
            record = record,
            serverRegion = ServerRegion.EU_CENTRAL,
            testMode = TestMode.THOROUGH
        )
        assertTrue(csvFile.exists())
        assertTrue(csvFile.readText().contains("mos_score"))
    }

    @Test
    fun proTelemetryCards_and_diagnosticsScreen_renderAllModules() {
        val record = sampleRecord(
            singleStreamDownloadMbps = 210.0,
            p50DownloadMbps = 440.0,
            p95DownloadMbps = 498.0,
            peakDownloadMbps = 520.0,
            rfc3550JitterMs = 2.0,
            packetLossPercent = 0.0,
            httpProtocol = "h2",
            mosScore = 4.39
        )
        var openedDiagnostics = false

        composeRule.setContent {
            PulseNetTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = androidx.compose.ui.Modifier.verticalScroll(
                        androidx.compose.foundation.rememberScrollState()
                    )
                ) {
                    AppReadinessCard(record = record)
                    MeasurementTruthCard(
                        record = record,
                        unit = SpeedUnit.GBPS,
                        onOpenDiagnostics = { openedDiagnostics = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("app_readiness_card").assertIsDisplayed()
        composeRule.onNodeWithTag("mos_score_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("measurement_truth_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("single_vs_multi_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("protocol_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("open_diagnostics_cta_button").performScrollTo().performClick()
        assertTrue(openedDiagnostics)
    }

    @Test
    fun diagnosticsScreen_displaysReadyModules_andTriggersRunAll() {
        var ranAll = false
        val readyState = DiagnosticsUiState(
            lanWan = DiagnosticModuleState.Ready(
                LanWanDiagnosticResult(
                    gatewayIp = "192.168.1.1",
                    gatewayRttMs = 1.8,
                    wanRttMs = 16.4,
                    wifiBandLabel = "6 GHz (Wi-Fi 6E/7)",
                    wifiRssiDbm = -49,
                    wifiLinkSpeedMbps = 1200,
                    verdict = BottleneckVerdict.HEALTHY,
                    explanation = "Local and WAN hops are healthy.",
                    recommendation = "No bottleneck detected.",
                    measuredAtMillis = 1_700_000_000_000L
                )
            ),
            dualStackNat = DiagnosticModuleState.Ready(
                DualStackNatResult(
                    ipv4Reachable = true,
                    ipv4RttMs = 18.2,
                    ipv4ResolvedHost = "104.18.0.1",
                    ipv6Reachable = true,
                    ipv6RttMs = 15.1,
                    ipv6ResolvedHost = "2606:4700::1",
                    stackPreference = StackPreference.IPV6_PREFERRED,
                    rttDeltaMs = 3.1,
                    localIpv4 = "192.168.1.44",
                    localIpv6 = "2001:db8::44",
                    publicIp = "203.0.113.10",
                    natClassification = NatClassification.STANDARD_NAT,
                    measuredAtMillis = 1_700_000_000_000L
                )
            ),
            multiRegion = DiagnosticModuleState.Ready(
                MultiRegionPathResult(
                    probes = listOf(
                        RegionLatencyProbe(ServerRegion.AUTO, 14.0, 1.2, 0.0, true),
                        RegionLatencyProbe(ServerRegion.US_EAST, 22.0, 2.0, 0.0, true)
                    ),
                    fastestRegion = ServerRegion.AUTO,
                    fastestRttMs = 14.0,
                    measuredAtMillis = 1_700_000_000_000L
                )
            )
        )

        composeRule.setContent {
            PulseNetTheme {
                DiagnosticsScreen(
                    uiState = readyState,
                    onRunAll = { ranAll = true },
                    onCancelAll = {},
                    onRunLanWan = {},
                    onRunDualStack = {},
                    onRunMultiRegion = {}
                )
            }
        }

        composeRule.onNodeWithTag("run_all_diagnostics_button").assertIsDisplayed().performClick()
        assertTrue(ranAll)
        composeRule.onNodeWithTag("diag_lan_wan_card").assertIsDisplayed()
        composeRule.onNodeWithTag("lan_wan_verdict_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("diag_dual_stack_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("nat_classification_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diag_multi_region_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun quickSettingsDialog_and_shareSheet_exposeProtocolSingleStreamAndCsv() {
        var capturedProtocol: HttpProtocolPreference? = null
        var capturedSingleStream: Boolean? = null

        composeRule.setContent {
            PulseNetTheme {
                QuickSettingsDialog(
                    initialRegion = ServerRegion.AUTO,
                    initialMode = TestMode.QUICK,
                    initialProtocolPreference = HttpProtocolPreference.AUTO_HTTP2,
                    initialSingleStreamEnabled = false,
                    onDismiss = {},
                    onApplyProProfile = { _, _, _, _, proto, singleStream ->
                        capturedProtocol = proto
                        capturedSingleStream = singleStream
                    }
                )
            }
        }

        composeRule.onNodeWithTag("dialog_protocol_force_http1_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("dialog_single_stream_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_dialog_apply").performClick()

        assertEquals(HttpProtocolPreference.FORCE_HTTP1_1, capturedProtocol)
        assertEquals(true, capturedSingleStream)
    }

    @Test
    fun shareReportBottomSheet_triggersCsvCallback() {
        var csvClicked = false
        composeRule.setContent {
            PulseNetTheme {
                ShareReportBottomSheet(
                    record = sampleRecord(),
                    unit = SpeedUnit.GBPS,
                    onDismiss = {},
                    onShareImage = {},
                    onShareJson = {},
                    onShareCsv = { csvClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("share_as_csv_option").performScrollTo().performClick()
        assertTrue(csvClicked)
        assertNotNull(SpeedMath.unitShortLabel(SpeedUnit.GBPS))
    }

    private fun sampleRecord(
        ispName: String = "PulseFiber",
        downloadMbps: Double = 460.0,
        uploadMbps: Double = 280.0,
        pingMs: Double = 14.0,
        jitterMs: Double = 1.8,
        bufferbloatGrade: BufferbloatGrade? = BufferbloatGrade.A,
        singleStreamDownloadMbps: Double? = null,
        p50DownloadMbps: Double? = null,
        p95DownloadMbps: Double? = null,
        p99DownloadMbps: Double? = null,
        peakDownloadMbps: Double? = null,
        rfc3550JitterMs: Double? = null,
        packetLossPercent: Double? = null,
        httpProtocol: String? = null,
        mosScore: Double? = null
    ): SpeedTestRecord = SpeedTestRecord(
        id = 1L,
        timestampMillis = 1_760_000_000_000L,
        networkType = "WIFI",
        wifiSsid = "PulseLab-6G",
        ispName = ispName,
        serverHost = "speed.cloudflare.com",
        edgeColo = "FRA • Frankfurt",
        pingMs = pingMs,
        jitterMs = jitterMs,
        loadedDownloadPingMs = pingMs + 6.0,
        loadedUploadPingMs = pingMs + 8.0,
        bufferbloatGrade = bufferbloatGrade,
        downloadMbps = downloadMbps,
        uploadMbps = uploadMbps,
        bytesTransferred = 128_000_000L,
        parallelStreams = 6,
        durationSeconds = 12,
        isBackgroundCheck = false,
        cappedByDataLimit = false,
        singleStreamDownloadMbps = singleStreamDownloadMbps,
        p50DownloadMbps = p50DownloadMbps,
        p95DownloadMbps = p95DownloadMbps,
        p99DownloadMbps = p99DownloadMbps,
        peakDownloadMbps = peakDownloadMbps,
        rfc3550JitterMs = rfc3550JitterMs,
        packetLossPercent = packetLossPercent,
        httpProtocol = httpProtocol,
        mosScore = mosScore
    )
}
