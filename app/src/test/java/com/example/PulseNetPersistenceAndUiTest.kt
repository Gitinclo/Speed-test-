package com.example

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.HistoryRepository
import com.example.data.local.PulseNetDatabase
import com.example.data.local.SettingsRepository
import com.example.data.local.pulseNetDataStore
import com.example.domain.model.BackendMode
import com.example.domain.model.EdgeMetadata
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedTestUiState
import com.example.domain.model.SpeedUnit
import com.example.domain.model.UserSettings
import com.example.ui.screens.TestDashboardScreen
import com.example.ui.theme.PulseNetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PulseNetPersistenceAndUiTest {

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
    fun `room history repository saves queries and deletes records`() = runBlocking {
        val sample = SpeedTestRecord(
            timestampMillis = 1_764_000_000_000L,
            networkType = "WIFI",
            wifiSsid = "StudioFiber",
            ispName = "Example Fiber",
            serverHost = "speed.cloudflare.com",
            edgeColo = "BOM • Mumbai",
            pingMs = 14.2,
            jitterMs = 1.6,
            downloadMbps = 320.5,
            uploadMbps = 112.4,
            bytesTransferred = 450_000_000L,
            parallelStreams = 6,
            durationSeconds = 12,
            isBackgroundCheck = false
        )
        val id = historyRepository.saveRecord(sample)
        val list = historyRepository.observeAllRecords().first()
        assertEquals(1, list.size)
        assertEquals("StudioFiber", list.first().wifiSsid)
        assertEquals(320.5, list.first().downloadMbps, 0.001)

        historyRepository.deleteRecord(id)
        val afterDelete = historyRepository.observeAllRecords().first()
        assertTrue(afterDelete.isEmpty())
    }

    @Test
    fun `settings repository defaults protect cellular data caps`() = runBlocking {
        val settingsRepo = SettingsRepository(context.pulseNetDataStore)
        val defaults = settingsRepo.getCurrentSettings()
        assertEquals(SpeedUnit.MBPS, defaults.speedUnit)
        assertEquals(BackendMode.CLOUDFLARE, defaults.backendMode)
        assertTrue(defaults.wifiOnlyBackground)
        assertEquals(6, defaults.parallelStreams)
        assertEquals(12, defaults.testDurationSeconds)
    }

    @Test
    fun `dashboard renders gauge network card and triggers unit toggle`() {
        var unitToggled = false
        var startClicked = false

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
                            ispName = "Cloudflare Fiber",
                            edgeColo = "BOM",
                            city = "Mumbai"
                        )
                    ),
                    settings = UserSettings(),
                    recentRecords = emptyList(),
                    showMeteredWarning = false,
                    snackbarHostState = SnackbarHostState(),
                    onToggleUnit = { unitToggled = true },
                    onStartClick = { startClicked = true },
                    onAbortClick = {},
                    onConfirmMetered = {},
                    onDismissMetered = {},
                    onRefreshNetwork = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("speedometer_gauge").assertIsDisplayed()
        composeRule.onNodeWithTag("network_context_card").assertIsDisplayed()
        composeRule.onNodeWithTag("realtime_bandwidth_chart").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("unit_toggle_pill").performScrollTo().performClick()
        composeRule.onNodeWithTag("start_test_button").performScrollTo().assertIsDisplayed().performClick()

        assertTrue(unitToggled)
        assertTrue(startClicked)
    }

    @Test
    fun `dashboard renders dual-series realtime bandwidth chart during active upload session`() {
        val downSamples = listOf(
            com.example.domain.model.SpeedSample(500L, 120.0, true),
            com.example.domain.model.SpeedSample(2_000L, 285.4, false),
            com.example.domain.model.SpeedSample(6_000L, 312.8, false)
        )
        val upSamples = listOf(
            com.example.domain.model.SpeedSample(500L, 48.0, true),
            com.example.domain.model.SpeedSample(2_500L, 114.2, false)
        )

        composeRule.setContent {
            PulseNetTheme {
                TestDashboardScreen(
                    uiState = SpeedTestUiState.TestingUpload(
                        networkEnv = NetworkEnvironment(
                            transport = NetworkTransport.WIFI,
                            isConnected = true,
                            isMetered = false,
                            isValidated = true
                        ),
                        edgeMetadata = EdgeMetadata(
                            ispName = "Cloudflare Fiber",
                            edgeColo = "BOM",
                            city = "Mumbai"
                        ),
                        progress = 0.45f,
                        liveSpeedMbps = 114.2,
                        downloadMbps = 312.8,
                        pingMs = 13.4,
                        jitterMs = 1.2,
                        samples = upSamples,
                        downloadSamples = downSamples,
                        bytesTransferred = 95_000_000L,
                        isWarmUp = false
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
                    onRefreshNetwork = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("circular_speed_gauge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("realtime_bandwidth_chart").performScrollTo().assertIsDisplayed()
        assertEquals(500.0, com.example.ui.components.computeNiceAxisMax(312.8), 0.001)
        assertEquals(
            285.4,
            com.example.ui.components.nearestSampleValue(
                downSamples.map { it.elapsedMs to it.mbps },
                2_100L
            )!!,
            0.001
        )
    }
}
