package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.SpeedTestExportPayload
import com.example.data.export.SpeedTestShareExporter
import com.example.data.local.SettingsRepository
import com.example.data.network.BackendEndpoints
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
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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
class ShareAndSettingsDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    private val sampleRecord = SpeedTestRecord(
        id = 42L,
        timestampMillis = 1_764_500_000_000L,
        networkType = "WIFI",
        wifiSsid = "StudioFiber5G",
        ispName = "Cloudflare Fiber",
        serverHost = "speed.cloudflare.com • FRA",
        edgeColo = "FRA • Frankfurt",
        pingMs = 11.4,
        jitterMs = 1.3,
        downloadMbps = 480.0,
        uploadMbps = 240.0,
        bytesTransferred = 512_000_000L,
        parallelStreams = 8,
        durationSeconds = 15,
        isBackgroundCheck = false
    )

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `share exporter builds valid json payload with mbps and mb per sec`() {
        val rawJson = SpeedTestShareExporter.buildSummaryJson(
            record = sampleRecord,
            unit = SpeedUnit.MBPS,
            serverRegion = ServerRegion.EU_CENTRAL,
            testMode = TestMode.THOROUGH
        )

        val parsed = Json.decodeFromString<SpeedTestExportPayload>(rawJson)
        assertEquals(480.0, parsed.downloadMbps, 0.01)
        assertEquals(240.0, parsed.uploadMbps, 0.01)
        assertEquals(60.0, parsed.downloadMBPerSec, 0.01)
        assertEquals(30.0, parsed.uploadMBPerSec, 0.01)
        assertEquals(11.4, parsed.pingMs, 0.01)
        assertEquals("Thorough", parsed.testMode)
        assertTrue(parsed.serverRegion.contains("FRA"))
        assertEquals("Cloudflare Fiber", parsed.ispName)
    }

    @Test
    fun `share exporter writes png and json files and creates fileprovider chooser intents`() {
        val jsonFile = SpeedTestShareExporter.writeJsonFile(
            context = context,
            record = sampleRecord,
            unit = SpeedUnit.MBPS,
            serverRegion = ServerRegion.EU_CENTRAL,
            testMode = TestMode.THOROUGH
        )
        assertTrue(jsonFile.exists())
        assertTrue(jsonFile.length() > 100L)
        assertTrue(jsonFile.name.endsWith(".json"))

        val imageFile = SpeedTestShareExporter.writeImageFile(
            context = context,
            record = sampleRecord,
            unit = SpeedUnit.MBPS,
            serverRegion = ServerRegion.EU_CENTRAL,
            testMode = TestMode.THOROUGH
        )
        assertTrue(imageFile.exists())
        assertTrue(imageFile.length() > 1_000L)
        assertTrue(imageFile.name.endsWith(".png"))

        val imageChooser = SpeedTestShareExporter.buildShareChooserIntent(
            context = context,
            file = imageFile,
            mimeType = "image/png",
            record = sampleRecord,
            unit = SpeedUnit.MBPS
        )
        assertEquals(Intent.ACTION_CHOOSER, imageChooser.action)
        assertTrue((imageChooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val targetSend = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            imageChooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            imageChooser.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        assertNotNull(targetSend)
        assertEquals(Intent.ACTION_SEND, targetSend!!.action)
        assertEquals("image/png", targetSend.type)
        assertTrue((targetSend.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            targetSend.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            targetSend.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        assertNotNull(streamUri)
        assertEquals("content", streamUri!!.scheme)
        assertEquals("${context.packageName}.fileprovider", streamUri.authority)

        val jsonChooser = SpeedTestShareExporter.buildShareChooserIntent(
            context = context,
            file = jsonFile,
            mimeType = "application/json",
            record = sampleRecord,
            unit = SpeedUnit.MB_PER_SEC
        )
        val jsonSend = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            jsonChooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            jsonChooser.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        assertEquals("application/json", jsonSend?.type)
        assertTrue(jsonSend?.getStringExtra(Intent.EXTRA_TEXT)?.contains("MB/s") == true)
    }

    @Test
    fun `backend endpoints append region routing parameters when non-auto region is chosen`() {
        val autoEndpoints = BackendEndpoints.resolve(UserSettings(serverRegion = ServerRegion.AUTO))
        assertEquals("speed.cloudflare.com", autoEndpoints.hostLabel)
        assertFalse(autoEndpoints.downloadUrl.contains("region="))

        val euEndpoints = BackendEndpoints.resolve(UserSettings(serverRegion = ServerRegion.EU_CENTRAL))
        assertEquals("speed.cloudflare.com • FRA", euEndpoints.hostLabel)
        assertTrue(euEndpoints.pingUrl.contains("&region=eu-central"))
        assertTrue(euEndpoints.downloadUrl.contains("&region=eu-central"))
        assertTrue(euEndpoints.uploadUrl.contains("?region=eu-central"))
    }

    @Test
    fun `settings repository persists server region and syncs streams and duration for test mode`() = runBlocking {
        val tempFile = File(context.cacheDir, "test_profile_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = { tempFile }
        )
        val repo = SettingsRepository(dataStore)

        repo.updateTestProfile(ServerRegion.EU_CENTRAL, TestMode.THOROUGH)
        val thoroughSettings = repo.getCurrentSettings()
        assertEquals(ServerRegion.EU_CENTRAL, thoroughSettings.serverRegion)
        assertEquals(TestMode.THOROUGH, thoroughSettings.testMode)
        assertEquals(8, thoroughSettings.parallelStreams)
        assertEquals(15, thoroughSettings.testDurationSeconds)

        repo.updateTestProfile(ServerRegion.AP_SOUTHEAST, TestMode.QUICK)
        val quickSettings = repo.getCurrentSettings()
        assertEquals(ServerRegion.AP_SOUTHEAST, quickSettings.serverRegion)
        assertEquals(TestMode.QUICK, quickSettings.testMode)
        assertEquals(4, quickSettings.parallelStreams)
        assertEquals(10, quickSettings.testDurationSeconds)
    }

    @Test
    fun `dashboard quick settings dialog updates region and test mode on apply`() {
        var appliedRegion: ServerRegion? = null
        var appliedMode: TestMode? = null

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
                    settings = UserSettings(
                        serverRegion = ServerRegion.AUTO,
                        testMode = TestMode.QUICK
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
                    onUpdateTestProfile = { region, mode ->
                        appliedRegion = region
                        appliedMode = mode
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_settings_dialog_button").performClick()
        composeRule.onNodeWithTag("quick_settings_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("mode_option_thorough").performClick()
        composeRule.onNodeWithTag("region_option_eu_central").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_dialog_apply").performClick()

        assertEquals(ServerRegion.EU_CENTRAL, appliedRegion)
        assertEquals(TestMode.THOROUGH, appliedMode)
    }

    @Test
    fun `dashboard share button opens format sheet with png and json export options`() {
        composeRule.setContent {
            PulseNetTheme {
                TestDashboardScreen(
                    uiState = SpeedTestUiState.Completed(
                        networkEnv = NetworkEnvironment(
                            transport = NetworkTransport.WIFI,
                            isConnected = true,
                            isMetered = false,
                            isValidated = true
                        ),
                        edgeMetadata = EdgeMetadata(
                            ispName = "Cloudflare Fiber",
                            edgeColo = "FRA",
                            city = "Frankfurt"
                        ),
                        record = sampleRecord,
                        downloadSamples = listOf(SpeedSample(1_000L, 480.0, false)),
                        uploadSamples = listOf(SpeedSample(1_000L, 240.0, false))
                    ),
                    settings = UserSettings(
                        serverRegion = ServerRegion.EU_CENTRAL,
                        testMode = TestMode.THOROUGH
                    ),
                    recentRecords = listOf(sampleRecord),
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
        composeRule.onNodeWithTag("share_result_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("share_report_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("share_as_image_option").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("share_as_json_option").performScrollTo().assertIsDisplayed()
    }
}
