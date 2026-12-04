package com.example

import android.content.Context
import androidx.compose.material3.SnackbarHostState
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
import com.example.data.network.SpeedTestEngine
import com.example.domain.math.SpeedMath
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.EdgeMetadata
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedTestUiState
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.domain.model.UserSettings
import com.example.ui.screens.TestDashboardScreen
import com.example.ui.theme.PulseNetTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BufferbloatAndPrivacyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: PulseNetDatabase
    private lateinit var historyRepository: HistoryRepository

    @Before
    fun setup() {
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
    fun `bufferbloat grading classifies latency deltas from A plus through F`() {
        assertEquals(BufferbloatGrade.A_PLUS, SpeedMath.computeBufferbloatGrade(12.0, 14.0, 15.0))
        assertEquals(BufferbloatGrade.A, SpeedMath.computeBufferbloatGrade(12.0, 32.0, 22.0))
        assertEquals(BufferbloatGrade.B, SpeedMath.computeBufferbloatGrade(12.0, 58.0, 30.0))
        assertEquals(BufferbloatGrade.C, SpeedMath.computeBufferbloatGrade(12.0, 40.0, 150.0))
        assertEquals(BufferbloatGrade.D, SpeedMath.computeBufferbloatGrade(12.0, 290.0, 110.0))
        assertEquals(BufferbloatGrade.F, SpeedMath.computeBufferbloatGrade(12.0, 500.0, 60.0))
    }

    @Test
    fun `trimmed mean rejects warm-up ramp and extreme burst outliers`() {
        val samples = listOf(
            SpeedSample(300L, 15.0, isWarmUp = true),
            SpeedSample(800L, 45.0, isWarmUp = true),
            SpeedSample(1_600L, 50.0, isWarmUp = false),
            SpeedSample(2_000L, 200.0, isWarmUp = false),
            SpeedSample(2_400L, 202.0, isWarmUp = false),
            SpeedSample(2_800L, 198.0, isWarmUp = false),
            SpeedSample(3_200L, 201.0, isWarmUp = false),
            SpeedSample(3_600L, 199.0, isWarmUp = false),
            SpeedSample(4_000L, 200.0, isWarmUp = false),
            SpeedSample(4_400L, 200.0, isWarmUp = false),
            SpeedSample(4_800L, 200.0, isWarmUp = false),
            SpeedSample(5_200L, 950.0, isWarmUp = false)
        )
        val trimmed = SpeedMath.calculateTrimmedMeanMbps(samples)
        assertNotNull(trimmed)
        assertEquals(200.0, trimmed!!, 1.0)
    }

    @Test
    fun `engine sends anti-cache headers probes loaded latency and enforces byte data cap`() = runBlocking {
        val payload = ByteArray(128 * 1024) { 0x3C }
        val seenUrls = Collections.synchronizedList(mutableListOf<String>())
        val pingHits = AtomicInteger(0)

        val mockClient = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .addInterceptor { chain ->
                val req = chain.request()
                val urlStr = req.url.toString()
                seenUrls.add(urlStr)
                assertTrue(req.header("Cache-Control")?.contains("no-store") == true)
                assertEquals("identity", req.header("Accept-Encoding"))
                assertTrue("Expected cache-buster query param", urlStr.contains("cb="))

                if (urlStr.contains("/ping")) {
                    pingHits.incrementAndGet()
                    Thread.sleep(15L)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_2)
                        .code(200)
                        .message("OK")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    Thread.sleep(25L)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_2)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                }
            }
            .build()

        val engine = SpeedTestEngine(okHttpClient = mockClient)

        // 1. Verify loaded latency probe executes alongside active multi-stream download
        val loadedOutcome = engine.measureDownload(
            downloadUrl = "https://speed.example.test/download?region=eu-central",
            parallelStreams = 2,
            durationSeconds = 1,
            warmUpMillis = 150L,
            loadedPingUrl = "https://speed.example.test/ping"
        )
        assertTrue("Expected concurrent loaded ping probes", pingHits.get() >= 1)
        assertNotNull("Expected measured loaded latency", loadedOutcome.loadedLatencyMs)
        assertTrue(loadedOutcome.loadedLatencyMs!! >= 10.0)
        assertFalse(loadedOutcome.cappedByDataLimit)

        // 2. Verify active byte data cap stops transfer early
        val cappedOutcome = engine.measureDownload(
            downloadUrl = "https://speed.example.test/download",
            parallelStreams = 2,
            durationSeconds = 5,
            warmUpMillis = 100L,
            maxBytes = 256L * 1024L
        )
        assertTrue("Expected transfer to honor data cap", cappedOutcome.cappedByDataLimit)
        assertTrue(cappedOutcome.totalBytes >= 256L * 1024L)
        assertTrue("Expected unique cache-buster URLs", seenUrls.toSet().size >= 3)
    }

    @Test
    fun `room and json export preserve loaded latency bufferbloat grade and data cap flags`() = runBlocking {
        val record = SpeedTestRecord(
            timestampMillis = 1_764_900_000_000L,
            networkType = "WIFI",
            wifiSsid = "Fiber6E",
            ispName = "Cloudflare Fiber",
            serverHost = "speed.cloudflare.com • FRA",
            edgeColo = "FRA • Frankfurt",
            pingMs = 11.0,
            jitterMs = 1.1,
            loadedDownloadPingMs = 26.0,
            loadedUploadPingMs = 34.0,
            bufferbloatGrade = BufferbloatGrade.A,
            downloadMbps = 520.0,
            uploadMbps = 310.0,
            bytesTransferred = 150_000_000L,
            parallelStreams = 6,
            durationSeconds = 12,
            isBackgroundCheck = false,
            cappedByDataLimit = true
        )
        historyRepository.saveRecord(record)
        val persisted = historyRepository.observeAllRecords().first().first()
        assertEquals(26.0, persisted.loadedDownloadPingMs!!, 0.01)
        assertEquals(34.0, persisted.loadedUploadPingMs!!, 0.01)
        assertEquals(BufferbloatGrade.A, persisted.bufferbloatGrade)
        assertTrue(persisted.cappedByDataLimit)

        val json = SpeedTestShareExporter.buildSummaryJson(
            record = persisted,
            unit = SpeedUnit.MBPS,
            serverRegion = ServerRegion.EU_CENTRAL,
            testMode = TestMode.THOROUGH
        )
        val parsed = Json.decodeFromString<SpeedTestExportPayload>(json)
        assertEquals("A", parsed.bufferbloatGrade)
        assertEquals(26.0, parsed.loadedDownloadPingMs!!, 0.01)
        assertEquals(34.0, parsed.loadedUploadPingMs!!, 0.01)
        assertTrue(parsed.cappedByDataLimit)
    }

    @Test
    fun `settings repository persists data cap and private one-off opt-out`() = runBlocking {
        val tempFile = File(context.cacheDir, "privacy_cap_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = { tempFile }
        )
        val repo = SettingsRepository(dataStore)
        repo.updateTestProfile(
            region = ServerRegion.US_EAST,
            mode = TestMode.QUICK,
            dataCapMb = 150,
            saveHistoryEnabled = false
        )
        val updated = repo.getCurrentSettings()
        assertEquals(150, updated.dataCapMb)
        assertFalse(updated.saveHistoryEnabled)
        assertEquals(10, updated.testMode.pingProbes)
    }

    @Test
    fun `dashboard renders lifecycle bar bufferbloat card vpn signal metrics and private mode dialog`() {
        var capturedCap = -1
        var capturedSaveHistory = true

        val completedRecord = SpeedTestRecord(
            id = 0L,
            timestampMillis = 1_764_950_000_000L,
            networkType = "WIFI",
            wifiSsid = "Studio6E",
            ispName = "Cloudflare Fiber",
            serverHost = "speed.cloudflare.com",
            edgeColo = "IAD • Ashburn",
            pingMs = 10.0,
            jitterMs = 0.9,
            loadedDownloadPingMs = 14.0,
            loadedUploadPingMs = 13.0,
            bufferbloatGrade = BufferbloatGrade.A_PLUS,
            downloadMbps = 610.0,
            uploadMbps = 420.0,
            bytesTransferred = 150_000_000L,
            parallelStreams = 4,
            durationSeconds = 10,
            isBackgroundCheck = false,
            cappedByDataLimit = true
        )

        composeRule.setContent {
            PulseNetTheme {
                TestDashboardScreen(
                    uiState = SpeedTestUiState.Completed(
                        networkEnv = NetworkEnvironment(
                            transport = NetworkTransport.WIFI,
                            isConnected = true,
                            isMetered = false,
                            isValidated = true,
                            isVpn = true,
                            wifiSsid = "Studio6E",
                            wifiRssiDbm = -54,
                            wifiLinkSpeedMbps = 866,
                            wifiFrequencyMhz = 5180,
                            hasLocationPermission = true
                        ),
                        edgeMetadata = EdgeMetadata(
                            ispName = "Cloudflare Fiber",
                            edgeColo = "IAD",
                            city = "Ashburn"
                        ),
                        record = completedRecord,
                        downloadSamples = listOf(SpeedSample(1_000L, 610.0, false)),
                        uploadSamples = listOf(SpeedSample(1_000L, 420.0, false)),
                        savedToHistory = false
                    ),
                    settings = UserSettings(
                        serverRegion = ServerRegion.US_EAST,
                        testMode = TestMode.QUICK,
                        dataCapMb = 150,
                        saveHistoryEnabled = false
                    ),
                    recentRecords = emptyList(),
                    showMeteredWarning = false,
                    snackbarHostState = SnackbarHostState(),
                    onToggleUnit = {},
                    onStartClick = {},
                    onAbortClick = {},
                    onConfirmMetered = {},
                    onDismissMetered = {},
                    onRefreshNetwork = {},
                    onUpdateExtendedProfile = { _, _, capMb, saveHistory ->
                        capturedCap = capMb
                        capturedSaveHistory = saveHistory
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vpn_active_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("wifi_signal_metrics").assertIsDisplayed()
        composeRule.onNodeWithTag("test_lifecycle_bar").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("bufferbloat_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("bufferbloat_grade_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("session_profile_strip").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("private_mode_badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("data_cap_hit_badge", useUnmergedTree = true).assertIsDisplayed()

        // Open Quick Settings Dialog, pick 300 MB cap, toggle off private mode (so saveHistory = true), Apply
        composeRule.onNodeWithTag("open_settings_dialog_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("quick_settings_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("dialog_cap_300").performScrollTo().performClick()
        composeRule.onNodeWithTag("dialog_private_mode_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_dialog_apply").performClick()

        assertEquals(300, capturedCap)
        assertTrue(capturedSaveHistory)
    }
}
