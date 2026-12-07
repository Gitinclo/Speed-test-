package com.example

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.HistoryRepository
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.PulseNetDatabase
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.EdgeMetadata
import com.example.domain.model.HealthStatus
import com.example.domain.model.LastSessionSummary
import com.example.domain.model.LastSessionSummaryCalculator
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkHealthLog
import com.example.domain.model.NetworkTransport
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedTestUiState
import com.example.domain.model.SpeedUnit
import com.example.domain.model.UserSettings
import com.example.ui.components.LastSessionSummaryWidget
import com.example.ui.screens.TestDashboardScreen
import com.example.ui.theme.PulseNetTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LastSessionSummaryWidgetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: PulseNetDatabase
    private lateinit var historyRepository: HistoryRepository
    private lateinit var networkHealthRepository: NetworkHealthRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        historyRepository = HistoryRepository(database.speedTestDao())
        networkHealthRepository = NetworkHealthRepository(database.networkHealthDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `calculator handles empty health logs and computes mixed uptime metrics accurately`() {
        val emptySummary = LastSessionSummaryCalculator.compute(
            latestRecord = null,
            healthLogs = emptyList()
        )
        assertFalse(emptySummary.hasAnyData)
        assertNull(emptySummary.uptime.uptimePercent)
        assertEquals(0, emptySummary.uptime.totalChecksCount)
        assertTrue(emptySummary.uptime.recentTimelineStatuses.isEmpty())

        val baseTs = 1_765_000_000_000L
        val logs = listOf(
            sampleHealthLog(
                timestampMillis = baseTs - 4 * 3_600_000L,
                status = HealthStatus.OFFLINE,
                pingMs = null
            ),
            sampleHealthLog(
                timestampMillis = baseTs - 3 * 3_600_000L,
                status = HealthStatus.HEALTHY,
                pingMs = 14.0
            ),
            sampleHealthLog(
                timestampMillis = baseTs - 2 * 3_600_000L,
                status = HealthStatus.DEGRADED,
                pingMs = 68.0
            ),
            sampleHealthLog(
                timestampMillis = baseTs,
                status = HealthStatus.HEALTHY,
                pingMs = 12.0
            )
        )

        val summary = LastSessionSummaryCalculator.compute(
            latestRecord = sampleSpeedRecord(baseTs),
            healthLogs = logs.shuffled()
        )

        assertTrue(summary.hasAnyData)
        assertEquals(75.0, summary.uptime.uptimePercent ?: 0.0, 0.001)
        assertEquals(4, summary.uptime.totalChecksCount)
        assertEquals(3, summary.uptime.onlineChecksCount)
        assertEquals(2, summary.uptime.healthyChecksCount)
        assertEquals(3, summary.uptime.consecutiveOnlineChecks)
        assertEquals(3 * 3_600_000L, summary.uptime.continuousUptimeMillis)
        assertEquals(HealthStatus.HEALTHY, summary.uptime.latestHealthStatus)
        assertEquals(
            listOf(
                HealthStatus.OFFLINE,
                HealthStatus.HEALTHY,
                HealthStatus.DEGRADED,
                HealthStatus.HEALTHY
            ),
            summary.uptime.recentTimelineStatuses
        )

        assertEquals("0m", LastSessionSummaryCalculator.formatDurationCompact(0L))
        assertEquals("45s", LastSessionSummaryCalculator.formatDurationCompact(45_000L))
        assertEquals("25m", LastSessionSummaryCalculator.formatDurationCompact(25 * 60_000L))
        assertEquals("3h 0m", LastSessionSummaryCalculator.formatDurationCompact(3 * 3_600_000L))
        assertEquals("1d 2h", LastSessionSummaryCalculator.formatDurationCompact(26 * 3_600_000L))
    }

    @Test
    fun `room database repositories feed latest speed test and uptime logs into LastSessionSummary`() = runBlocking {
        val t1 = 1_765_100_000_000L
        val t2 = t1 + 90 * 60_000L

        historyRepository.saveRecord(
            sampleSpeedRecord(timestampMillis = t1, downloadMbps = 180.0, uploadMbps = 55.0, pingMs = 22.0)
        )
        historyRepository.saveRecord(
            sampleSpeedRecord(timestampMillis = t2, downloadMbps = 482.6, uploadMbps = 194.2, pingMs = 11.4)
        )

        networkHealthRepository.logHealth(
            sampleHealthLog(timestampMillis = t1, status = HealthStatus.HEALTHY, pingMs = 15.0)
        )
        networkHealthRepository.logHealth(
            sampleHealthLog(timestampMillis = t2, status = HealthStatus.HEALTHY, pingMs = 11.4)
        )

        val summary = combine(
            historyRepository.observeLatestRecord(),
            networkHealthRepository.observeRecentLogs(limit = 100)
        ) { latest, logs ->
            LastSessionSummaryCalculator.compute(latest, logs)
        }.first()

        assertEquals(482.6, summary.latestRecord?.downloadMbps ?: 0.0, 0.001)
        assertEquals(194.2, summary.latestRecord?.uploadMbps ?: 0.0, 0.001)
        assertEquals(100.0, summary.uptime.uptimePercent ?: 0.0, 0.001)
        assertEquals(2, summary.uptime.onlineChecksCount)
        assertEquals(2, summary.uptime.totalChecksCount)
        assertEquals(90 * 60_000L, summary.uptime.continuousUptimeMillis)
        assertEquals(HealthStatus.HEALTHY, summary.uptime.latestHealthStatus)
    }

    @Test
    fun `widget displays Room-backed speed metrics uptime bar and triggers history callback`() {
        var historyOpened = false
        val baseTs = 1_765_200_000_000L
        val summary = LastSessionSummaryCalculator.compute(
            latestRecord = sampleSpeedRecord(
                timestampMillis = baseTs,
                downloadMbps = 412.5,
                uploadMbps = 168.3,
                pingMs = 12.0
            ),
            healthLogs = listOf(
                sampleHealthLog(
                    timestampMillis = baseTs - 2 * 3_600_000L,
                    status = HealthStatus.HEALTHY,
                    pingMs = 14.0
                ),
                sampleHealthLog(
                    timestampMillis = baseTs,
                    status = HealthStatus.HEALTHY,
                    pingMs = 12.0
                )
            )
        )

        composeRule.setContent {
            PulseNetTheme {
                LastSessionSummaryWidget(
                    summary = summary,
                    speedUnit = SpeedUnit.MBPS,
                    onOpenHistory = { historyOpened = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("last_session_summary_widget").assertIsDisplayed()
        composeRule.onNodeWithTag("last_session_download_metric").assertIsDisplayed()
        composeRule.onNodeWithTag("last_session_upload_metric").assertIsDisplayed()
        composeRule.onNodeWithTag("last_session_ping_metric").assertIsDisplayed()
        composeRule.onNodeWithTag("last_session_uptime_percent").assertTextContains("100.0%")
        composeRule.onNodeWithTag("last_session_uptime_checks").assertTextContains("2/2 online", substring = true)
        composeRule.onNodeWithTag("last_session_uptime_streak").assertIsDisplayed()
        composeRule.onNodeWithTag("last_session_uptime_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("last_session_history_button").performClick()

        assertTrue(historyOpened)
    }

    @Test
    fun `widget displays honest empty states and dashboard embeds LastSessionSummaryWidget`() {
        var healthCheckClicked = false

        composeRule.setContent {
            PulseNetTheme {
                TestDashboardScreen(
                    uiState = SpeedTestUiState.Idle(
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
                        )
                    ),
                    settings = UserSettings(),
                    recentRecords = emptyList(),
                    showMeteredWarning = false,
                    snackbarHostState = SnackbarHostState(),
                    onToggleUnit = {},
                    onStartClick = {},
                    onAbortClick = {},
                    onConfirmMetered = {},
                    onDismissMetered = {},
                    onRefreshNetwork = {},
                    lastSessionSummary = LastSessionSummary(),
                    onRunHealthCheck = { healthCheckClicked = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("last_session_summary_widget").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("last_session_empty_speed_state").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("last_session_uptime_empty_state").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("last_session_check_uptime_button").performScrollTo().performClick()

        assertTrue(healthCheckClicked)
    }

    private fun sampleHealthLog(
        timestampMillis: Long,
        status: HealthStatus,
        pingMs: Double?
    ): NetworkHealthLog = NetworkHealthLog(
        timestampMillis = timestampMillis,
        isWifiConnected = status != HealthStatus.OFFLINE,
        transportType = if (status == HealthStatus.OFFLINE) "NONE" else "WIFI",
        wifiSsid = if (status == HealthStatus.OFFLINE) null else "StudioFiber",
        rssiDbm = if (status == HealthStatus.OFFLINE) null else -54,
        linkSpeedMbps = if (status == HealthStatus.OFFLINE) null else 866,
        frequencyMhz = if (status == HealthStatus.OFFLINE) null else 5180,
        downstreamBandwidthKbps = if (status == HealthStatus.OFFLINE) 0 else 500_000,
        upstreamBandwidthKbps = if (status == HealthStatus.OFFLINE) 0 else 250_000,
        isMetered = status == HealthStatus.METERED_FALLBACK,
        isValidated = status == HealthStatus.HEALTHY,
        pingMs = pingMs,
        healthStatus = status,
        notes = "Probe ${status.name}"
    )

    private fun sampleSpeedRecord(
        timestampMillis: Long,
        downloadMbps: Double = 350.0,
        uploadMbps: Double = 140.0,
        pingMs: Double = 13.0
    ): SpeedTestRecord = SpeedTestRecord(
        timestampMillis = timestampMillis,
        networkType = "WIFI",
        wifiSsid = "StudioFiber",
        ispName = "PulseFiber",
        serverHost = "speed.cloudflare.com",
        edgeColo = "BOM",
        pingMs = pingMs,
        jitterMs = 1.4,
        downloadMbps = downloadMbps,
        uploadMbps = uploadMbps,
        loadedDownloadPingMs = 19.0,
        loadedUploadPingMs = 24.0,
        bufferbloatGrade = BufferbloatGrade.A,
        bytesTransferred = 320_000_000L,
        parallelStreams = 6,
        durationSeconds = 12,
        isBackgroundCheck = false
    )
}
