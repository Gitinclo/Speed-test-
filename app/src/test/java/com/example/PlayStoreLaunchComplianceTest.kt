package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.cloud.CloudApiResult
import com.example.data.cloud.CloudControlPlaneClient
import com.example.data.system.MemoryAndStorageOptimizer
import com.example.domain.ai.DecisionTier
import com.example.domain.ai.EvaluationSource
import com.example.domain.ai.NetworkDecisionEvaluation
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.domain.model.SpeedTestUiState
import com.example.domain.model.UserSettings
import com.example.domain.security.TelemetryIntegritySigner
import com.example.ui.components.AppInfoAndLegalCard
import com.example.ui.components.DecisionVerdictCard
import com.example.ui.components.PrivacyAndDataSafetyControls
import com.example.ui.screens.AiCopilotScreen
import com.example.ui.screens.SubscriptionPaywallScreen
import com.example.ui.screens.TestDashboardScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.AiCopilotUiState
import com.example.ui.viewmodel.DataDeletionRequest
import com.example.ui.viewmodel.DataDeletionUiState
import com.example.ui.viewmodel.SubscriptionUiState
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PlayStoreLaunchComplianceTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun cloudControlPlaneClient_deleteDeviceData_signsDeleteRequestAndRejectsNonHttps() = runBlocking {
        val signer = TelemetryIntegritySigner.forEphemeralKey(ByteArray(32) { 0x3C })
        var capturedMethod: String? = null
        var capturedPath: String? = null
        var capturedKeyId: String? = null
        var capturedSignature: String? = null

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                capturedMethod = req.method
                capturedPath = req.url.encodedPath
                capturedKeyId = req.header(CloudControlPlaneClient.HEADER_KEY_ID)
                capturedSignature = req.header(CloudControlPlaneClient.HEADER_SIGNATURE)
                val body = """
                    {
                      "deleted": true,
                      "keyId": "${signer.keyFingerprint()}",
                      "deletedTelemetryCount": 7,
                      "deletedDecisionCount": 3,
                      "deviceKeyRevoked": true,
                      "deletedAtIso": "2026-12-07T18:00:00.000Z",
                      "region": "asia-south1 (Mumbai)"
                    }
                """.trimIndent()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = CloudControlPlaneClient(
            okHttpClient = fakeClient,
            signer = signer,
            allowLoopbackForTests = true
        )

        val result = client.deleteDeviceData(
            baseUrl = "http://127.0.0.1:8080",
            nowMillis = 1_765_800_000_000L
        )
        assertTrue(result is CloudApiResult.Success)
        val data = (result as CloudApiResult.Success).data
        assertEquals("DELETE", capturedMethod)
        assertEquals("/v1/devices/data", capturedPath)
        assertEquals(signer.keyFingerprint(), capturedKeyId)
        assertFalse(capturedSignature.isNullOrBlank())
        assertTrue(data.deleted)
        assertEquals(7, data.deletedTelemetryCount)
        assertEquals(3, data.deletedDecisionCount)
        assertTrue(data.deviceKeyRevoked)

        // Production mode rejects non-HTTPS & private endpoints
        val prodClient = CloudControlPlaneClient(okHttpClient = fakeClient, signer = signer)
        val blocked = prodClient.deleteDeviceData("http://pulsenet.example.com")
        assertTrue(blocked is CloudApiResult.Failure)
    }

    @Test
    fun paywallReleaseMode_hidesDebugSimulatorsAndDisplaysGooglePlayTerms() {
        composeRule.setContent {
            PulseNetTheme {
                SubscriptionPaywallScreen(
                    uiState = SubscriptionUiState(),
                    snackbarHostState = SnackbarHostState(),
                    onBack = {},
                    onSelectTier = {},
                    onSubscribeClick = {},
                    onRestoreClick = {},
                    onActivateLocalPreviewTier = {},
                    onSimulateLocalStatus = {},
                    onClearStatusMessage = {},
                    isLocalPreviewEnabled = false
                )
            }
        }

        // Release builds MUST hide local entitlement tester and debug guardrail simulator panel
        composeRule.onNodeWithTag("local_entitlement_tester_card").assertDoesNotExist()
        composeRule.onNodeWithTag("guardrail_status_panel").assertDoesNotExist()

        // Release paywall MUST display recurring billing terms and Manage in Google Play button
        composeRule.onNodeWithTag("paywall_billing_terms_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("paywall_manage_play_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun privacyAndDataSafetyControls_expandsSummaryAndExecutesTwoStepDeletion() {
        var submittedRequest: DataDeletionRequest? = null

        composeRule.setContent {
            PulseNetTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PrivacyAndDataSafetyControls(
                        signedInEmail = "tester@example.com",
                        hasControlPlaneUrl = true,
                        deletionState = DataDeletionUiState.Idle,
                        onExecuteDataDeletion = { submittedRequest = it },
                        onClearDeletionState = {}
                    )
                    AppInfoAndLegalCard(versionName = "1.0.0", versionCode = 1)
                }
            }
        }

        // Expand Google Play Data Safety summary
        composeRule.onNodeWithTag("settings_data_safety_toggle").performClick()
        composeRule.onNodeWithTag("settings_data_safety_details").assertIsDisplayed()

        // Verify App Info & Legal card shows version
        composeRule.onNodeWithTag("settings_app_info_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_app_version_text").assertIsDisplayed()

        // Open two-step Delete My Data dialog and confirm
        composeRule.onNodeWithTag("settings_delete_my_data_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("delete_my_data_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_option_signout").performScrollTo().performClick()
        composeRule.onNodeWithTag("delete_confirm_button").performClick()

        val req = submittedRequest
        assertNotNull(req)
        assertTrue(req?.deleteLocalTelemetry == true)
        assertTrue(req?.deleteFirebaseVault == true)
        assertTrue(req?.deleteCloudControlPlane == true)
        assertTrue(req?.signOutGoogleAfterDelete == true)
    }

    @Test
    fun dashboardLocationRationaleDialog_displaysBeforeLaunchingPermissionPrompt() {
        val wifiHiddenEnv = NetworkEnvironment(
            transport = NetworkTransport.WIFI,
            wifiSsid = null,
            isMetered = false,
            isConnected = true
        )

        composeRule.setContent {
            PulseNetTheme {
                TestDashboardScreen(
                    uiState = SpeedTestUiState.Idle(networkEnv = wifiHiddenEnv),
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

        composeRule.onNodeWithTag("reveal_wifi_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("location_rationale_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("location_rationale_continue_button").assertIsDisplayed()
        composeRule.onNodeWithTag("location_rationale_cancel_button").performClick()
        composeRule.onNodeWithTag("location_rationale_dialog").assertDoesNotExist()
    }

    @Test
    fun decisionVerdictCard_rendersGeminiAiAdvisoryFootnote() {
        val geminiEvaluation = NetworkDecisionEvaluation(
            recordId = 42L,
            overallScore = 91,
            tierGrade = DecisionTier.S,
            category = "Symmetric Gigabit Fiber",
            gamingReady = true,
            videoCallReady = true,
            streaming4kReady = true,
            slaDisputeRecommended = false,
            confidencePercent = 94,
            summaryReason = "Low jitter and strong throughput across streams.",
            recommendedAction = "No remediation needed.",
            evaluationSource = EvaluationSource.GEMINI_AI,
            modelUsed = "gemini-2.5-flash",
            evaluatedAtMillis = 1_765_800_000_000L
        )

        composeRule.setContent {
            PulseNetTheme {
                DecisionVerdictCard(evaluation = geminiEvaluation)
            }
        }

        composeRule.onNodeWithTag("decision_ai_advisory_footnote").assertIsDisplayed()
    }

    @Test
    fun aiCopilotScreen_rendersGenerativeAiAdvisoryDisclosure() {
        composeRule.setContent {
            PulseNetTheme {
                AiCopilotScreen(
                    uiState = AiCopilotUiState(),
                    snackbarHostState = SnackbarHostState(),
                    onSelectMode = {},
                    onRunAdvisor = {},
                    onSendChat = {},
                    onResetChat = {},
                    onSelectTicketTone = {},
                    onUpdateTicketNotes = {},
                    onGenerateTicket = {},
                    onSelectVisionImage = {},
                    onUpdateVisionPrompt = {},
                    onAnalyzePhoto = {}
                )
            }
        }

        composeRule.onNodeWithTag("copilot_advisory_banner").assertIsDisplayed()
    }

    @Test
    fun memoryAndStorageOptimizer_clearShareCache_removesAllExportedFiles() {
        val tempCache = Files.createTempDirectory("pulsenet_cache_test").toFile()
        try {
            val shareDir = File(tempCache, MemoryAndStorageOptimizer.SHARE_SUBDIR).apply { mkdirs() }
            File(shareDir, "report_1.pdf").writeText("pdf-data")
            File(shareDir, "card_1.png").writeText("png-data")

            val deleted = MemoryAndStorageOptimizer.clearShareCache(tempCache)
            assertEquals(2, deleted)
            assertTrue(shareDir.listFiles().orEmpty().isEmpty())
        } finally {
            tempCache.deleteRecursively()
        }
    }
}
