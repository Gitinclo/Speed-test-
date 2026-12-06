package com.example

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.APP_CHECK_DEBUG_SECRET_KEY
import com.example.data.ai.APP_CHECK_DEBUG_STORE_PREFIX
import com.example.data.ai.BitmapDownscaler
import com.example.data.ai.FALLBACK_MODEL_NAME
import com.example.data.ai.PRIMARY_MODEL_NAME
import com.example.data.ai.isTransientAiFailure
import com.example.data.ai.isTransientServerErrorMessage
import com.example.data.ai.persistAppCheckDebugSecret
import com.example.domain.ai.AdvisorActionStep
import com.example.domain.ai.AdvisorUiState
import com.example.domain.ai.AdvisorVerdictParser
import com.example.domain.ai.CopilotMode
import com.example.domain.ai.NetworkAdvisorVerdict
import com.example.domain.ai.RedactedTelemetryContext
import com.example.domain.ai.StreamTextUiState
import com.example.domain.ai.TelemetryAiRedactor
import com.example.domain.diagnostics.BottleneckVerdict
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.DualStackNatResult
import com.example.domain.diagnostics.LanWanDiagnosticResult
import com.example.domain.diagnostics.NatClassification
import com.example.domain.diagnostics.StackPreference
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.SpeedTestRecord
import com.example.ui.screens.AiCopilotScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.AiCopilotUiState
import com.example.ui.viewmodel.DiagnosticsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiCopilotAndRedactorTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `TelemetryAiRedactor scrubs SSIDs IPv4 IPv6 emails credentials and local hosts`() {
        val raw = """
            Connected to MyHomeFiber5G with router 192.168.1.1 and public 203.0.113.42.
            IPv6 gateway is 2001:db8:85a3::8a2e:370:7334 on myrouter.local.
            Proxy https://admin:secret123@proxy.example.com and contact user@example.org.
            ssid=OfficeGuestWiFi
        """.trimIndent()

        val scrubbed = TelemetryAiRedactor.scrubText(raw, knownSsids = listOf("MyHomeFiber5G"))

        assertFalse(scrubbed.text.contains("MyHomeFiber5G"))
        assertFalse(scrubbed.text.contains("OfficeGuestWiFi"))
        assertFalse(scrubbed.text.contains("192.168.1.1"))
        assertFalse(scrubbed.text.contains("203.0.113.42"))
        assertFalse(scrubbed.text.contains("2001:db8:85a3::8a2e:370:7334"))
        assertFalse(scrubbed.text.contains("myrouter.local"))
        assertFalse(scrubbed.text.contains("admin:secret123"))
        assertFalse(scrubbed.text.contains("user@example.org"))
        assertTrue(scrubbed.text.contains("[REDACTED_SSID]"))
        assertTrue(scrubbed.text.contains("[REDACTED_IP]"))
        assertTrue(scrubbed.text.contains("[REDACTED_IPV6]"))
        assertTrue(scrubbed.text.contains("[REDACTED_EMAIL]"))
        assertTrue(scrubbed.text.contains("[REDACTED_CREDS]"))
        assertTrue(scrubbed.redactedCount >= 7)
    }

    @Test
    fun `TelemetryAiRedactor buildFromRecord redacts Wi-Fi SSID and preserves SLA metrics`() {
        val record = SpeedTestRecord(
            id = 42L,
            timestampMillis = 1_750_000_000_000L,
            downloadMbps = 48.5,
            uploadMbps = 18.2,
            pingMs = 24.0,
            jitterMs = 6.5,
            networkType = "Wi-Fi",
            wifiSsid = "SecretPenthouse5G",
            ispName = "FiberISP 203.0.113.9",
            serverHost = "speed.cloudflare.com",
            edgeColo = "BOM",
            parallelStreams = 6,
            durationSeconds = 12,
            bytesTransferred = 75_000_000L,
            isBackgroundCheck = false,
            loadedDownloadPingMs = 148.0,
            loadedUploadPingMs = 112.0,
            bufferbloatGrade = BufferbloatGrade.D
        )

        val ctx = TelemetryAiRedactor.buildFromRecord(
            record = record,
            promisedDownloadMbps = 100.0,
            slaThresholdPercent = 70
        )

        assertFalse(ctx.promptPayload.contains("SecretPenthouse5G"))
        assertFalse(ctx.promptPayload.contains("203.0.113.9"))
        assertFalse(ctx.summaryLine.contains("SecretPenthouse5G"))
        assertTrue(ctx.promptPayload.contains("48.50 Mbps"))
        assertTrue(ctx.promptPayload.contains("SLA BREACH"))
        assertTrue(ctx.promptPayload.contains("Bufferbloat Grade: D"))
        assertTrue(ctx.redactedFieldCount >= 2)
    }

    @Test
    fun `TelemetryAiRedactor buildFromDiagnostics strips LAN gateway and public IPs`() {
        val diagState = DiagnosticsUiState(
            lanWan = DiagnosticModuleState.Ready(
                LanWanDiagnosticResult(
                    gatewayIp = "192.168.50.1",
                    gatewayRttMs = 4.2,
                    wanRttMs = 38.5,
                    wifiBandLabel = "5 GHz",
                    wifiRssiDbm = -76,
                    wifiLinkSpeedMbps = 325,
                    verdict = BottleneckVerdict.LOCAL_WIFI_OR_ROUTER,
                    explanation = "Weak Wi-Fi signal near gateway 192.168.50.1",
                    recommendation = "Move closer to the router or switch channels.",
                    measuredAtMillis = 1_750_000_000_000L
                )
            ),
            dualStackNat = DiagnosticModuleState.Ready(
                DualStackNatResult(
                    ipv4Reachable = true,
                    ipv4RttMs = 28.0,
                    ipv4ResolvedHost = "1.1.1.1",
                    ipv6Reachable = false,
                    ipv6RttMs = null,
                    ipv6ResolvedHost = null,
                    rttDeltaMs = null,
                    stackPreference = StackPreference.IPV4_ONLY,
                    localIpv4 = "100.64.12.9",
                    localIpv6 = "fe80::1",
                    publicIp = "198.51.100.77",
                    natClassification = NatClassification.CGNAT,
                    measuredAtMillis = 1_750_000_000_000L
                )
            )
        )

        val ctx = TelemetryAiRedactor.buildFromDiagnostics(
            diagState = diagState,
            latestRecord = null
        )

        assertFalse(ctx.promptPayload.contains("192.168.50.1"))
        assertFalse(ctx.promptPayload.contains("100.64.12.9"))
        assertFalse(ctx.promptPayload.contains("198.51.100.77"))
        assertTrue(ctx.promptPayload.contains("CGNAT"))
        assertTrue(ctx.promptPayload.contains("5 GHz"))
        assertTrue(ctx.hasDiagnosticsData)
        assertTrue(ctx.redactedFieldCount >= 3)
    }

    @Test
    fun `AdvisorVerdictParser parses raw schema JSON cleanly`() {
        val rawJson = """
            {
              "healthGrade": "C",
              "headline": "Moderate Router Bufferbloat Under Load",
              "primaryBottleneck": "Router Queue Bloat",
              "summary": "Idle latency is healthy at 18 ms, but download saturation pushes latency above 140 ms.",
              "estimatedImpact": "Enabling SQM/FQ-CoDel can cut loaded ping spikes by over 70%.",
              "actionSteps": [
                {
                  "title": "Enable SQM / QoS",
                  "detail": "Set router download/upload shaper to 90% of measured throughput.",
                  "priority": "HIGH"
                },
                {
                  "title": "Switch to 5 GHz Channel 36",
                  "detail": "Avoid congested DFS or overlapping 2.4 GHz channels.",
                  "priority": "MEDIUM"
                }
              ]
            }
        """.trimIndent()

        val verdict = AdvisorVerdictParser.parse(rawJson, PRIMARY_MODEL_NAME)

        assertEquals("C", verdict.healthGrade)
        assertEquals("Moderate Router Bufferbloat Under Load", verdict.headline)
        assertEquals("Router Queue Bloat", verdict.primaryBottleneck)
        assertEquals(2, verdict.actionSteps.size)
        assertEquals("HIGH", verdict.actionSteps.first().priority)
        assertEquals(PRIMARY_MODEL_NAME, verdict.modelUsed)
    }

    @Test
    fun `Transient failover classifier retries 503 and 429 but never fails over on 403 or App Check`() {
        assertTrue(isTransientServerErrorMessage("HTTP 503 service unavailable"))
        assertTrue(isTransientServerErrorMessage("HTTP 429 Too Many Requests: quota exceeded"))
        assertTrue(isTransientServerErrorMessage("Model overloaded due to high demand"))
        assertFalse(isTransientServerErrorMessage("HTTP 403 App Check token is invalid"))
        assertFalse(isTransientServerErrorMessage("HTTP 400 Invalid argument"))
        assertFalse(isTransientAiFailure(IllegalArgumentException("Bad input")))
        assertEquals("gemini-4-hydrogen", PRIMARY_MODEL_NAME)
        assertEquals("gemini-3.5-flash-lite", FALLBACK_MODEL_NAME)
    }

    @Test
    fun `App Check debug secret persists synchronously via commit`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val persistenceKey = "test-persistence-key"
        val token = "debug-token-1234-abcd"

        val committed = persistAppCheckDebugSecret(
            context = context,
            persistenceKey = persistenceKey,
            debugToken = token
        )

        assertTrue(committed)
        val prefs = context.getSharedPreferences(
            "$APP_CHECK_DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        assertEquals(token, prefs.getString(APP_CHECK_DEBUG_SECRET_KEY, null))
    }

    @Test
    fun `BitmapDownscaler computes safe power-of-two sample size for high-res router photos`() {
        assertEquals(1, BitmapDownscaler.computeInSampleSize(1200, 900, 1536))
        assertEquals(2, BitmapDownscaler.computeInSampleSize(4032, 3024, 1536))
        assertEquals(4, BitmapDownscaler.computeInSampleSize(8000, 6000, 1536))
    }

    @Test
    fun `AiCopilotScreen renders privacy banner structured verdict and mode tabs`() {
        var selectedMode = CopilotMode.ADVISOR
        var followUpAsked = ""

        val sampleVerdict = NetworkAdvisorVerdict(
            healthGrade = "B",
            headline = "Strong Fiber Throughput With Minor Jitter",
            primaryBottleneck = "Wi-Fi Channel Overlap",
            summary = "Measured speeds meet your plan, with slight jitter spikes on 5 GHz.",
            estimatedImpact = "Cleaner video calls and tighter gaming ping.",
            actionSteps = listOf(
                AdvisorActionStep(
                    title = "Lock 80 MHz Channel 36",
                    detail = "Prevents auto-channel hops during peak evening traffic.",
                    priority = "HIGH"
                )
            ),
            modelUsed = PRIMARY_MODEL_NAME
        )

        val state = AiCopilotUiState(
            selectedMode = CopilotMode.ADVISOR,
            activeContext = RedactedTelemetryContext(
                sourceLabel = "Latest Speed Test",
                summaryLine = "Wi-Fi • ↓240.0 / ↑115.0 Mbps • 14 ms ping",
                promptPayload = "Download Speed: 240.00 Mbps",
                redactedFieldCount = 2,
                redactedCategories = listOf("Wi-Fi SSID", "IP Addresses"),
                hasSpeedTestData = true
            ),
            advisorState = AdvisorUiState.Success(sampleVerdict)
        )

        composeTestRule.setContent {
            PulseNetTheme {
                AiCopilotScreen(
                    uiState = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectMode = { selectedMode = it },
                    onRunAdvisor = {},
                    onSendChat = { followUpAsked = it },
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

        composeTestRule.onNodeWithTag("copilot_privacy_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("copilot_advisor_verdict_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Strong Fiber Throughput With Minor Jitter").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("copilot_advisor_followup_button").performScrollTo().performClick()
        assertEquals(CopilotMode.CHAT, selectedMode)
        assertTrue(followUpAsked.contains("Wi-Fi Channel Overlap"))

        composeTestRule.onNodeWithTag("copilot_mode_isp_ticket").performScrollTo().performClick()
        assertEquals(CopilotMode.ISP_TICKET, selectedMode)
    }

    @Test
    fun `AiCopilotScreen renders ISP ticket copy and share controls on success`() {
        var copiedText = ""
        val state = AiCopilotUiState(
            selectedMode = CopilotMode.ISP_TICKET,
            ticketState = StreamTextUiState.Success(
                text = "Subject: SLA Shortfall Notice\nMeasured Download: 42 Mbps vs 100 Mbps subscribed.",
                modelUsed = PRIMARY_MODEL_NAME
            )
        )

        composeTestRule.setContent {
            PulseNetTheme {
                AiCopilotScreen(
                    uiState = state,
                    snackbarHostState = remember { SnackbarHostState() },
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

        composeTestRule.onNodeWithTag("copilot_ticket_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("copilot_stream_output_box").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("copilot_copy_ticket_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("copilot_share_ticket_button").performScrollTo().assertIsDisplayed()
        assertTrue(copiedText.isEmpty())
    }

    @Test
    fun `DiagnosticsScreen displays AI Diagnostics Copilot card and fires handoff callback`() {
        var aiTriggered = false

        composeTestRule.setContent {
            PulseNetTheme {
                DiagnosticsScreen(
                    uiState = DiagnosticsUiState(),
                    onRunAll = {},
                    onCancelAll = {},
                    onRunLanWan = {},
                    onRunDualStack = {},
                    onRunMultiRegion = {},
                    onAiAnalyzeDiagnostics = { aiTriggered = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("diag_ai_copilot_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("diag_ai_analyze_button").performClick()
        assertTrue(aiTriggered)
    }

    @Test
    fun `IspEvidencePdfExporter writeAiCopilotPdfFile produces signed PDF with 64-hex HMAC seal`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (file, digest) = com.example.data.export.IspEvidencePdfExporter.writeAiCopilotPdfFile(
            context = context,
            reportTitle = "PulseNet AI Audit (Grade B): Fiber Symmetric Check",
            reportCategory = "AI_COPILOT_AUDIT",
            downloadMbps = 212.5,
            uploadMbps = 88.4,
            latencyMs = 15.2,
            healthGrade = "B",
            summaryMarkdown = "Primary Bottleneck: None.\n1. [HIGH] Keep SQM enabled on router.",
            redactedMode = true
        )

        assertTrue(file.exists())
        assertTrue(file.length() > 120L)
        assertEquals(64, digest.hmacSignatureHex.length)
        assertEquals("A", com.example.data.firebase.FirestorePdfVaultRepository.normalizeGradeForFirestore("A+"))
        assertEquals("C", com.example.data.firebase.FirestorePdfVaultRepository.normalizeGradeForFirestore("c"))
    }

    @Test
    fun `buildFirestoreErrorJson formats structured JSON with operationType and path`() {
        val json = com.example.data.firebase.buildFirestoreErrorJson(
            exception = IllegalStateException("PERMISSION_DENIED: Missing or insufficient permissions"),
            operationType = com.example.data.firebase.OperationType.CREATE,
            path = "users/alice_uid/pdf_reports/pdf_123"
        )
        val parsed = org.json.JSONObject(json)
        assertEquals("create", parsed.getString("operationType"))
        assertEquals("users/alice_uid/pdf_reports/pdf_123", parsed.getString("path"))
        assertTrue(parsed.has("authInfo"))
    }

    @Test
    fun `AiCopilotScreen PdfEvidenceCloudVaultCard renders Google Sign-In and synced Firestore PDF reports`() {
        var exportClicked = false
        var reExportedId = ""
        var deletedId = ""

        val sampleCloudReport = com.example.data.firebase.CloudPdfEvidenceReport(
            id = "pdf_rep_01",
            userId = "uid_alice_01",
            reportTitle = "PulseNet AI Audit (Grade A): Clean Fiber Link",
            reportCategory = "AI_COPILOT_AUDIT",
            downloadMbps = 310.4,
            uploadMbps = 140.2,
            latencyMs = 11.8,
            healthGrade = "A",
            summaryMarkdown = "Grade A link with zero packet loss.",
            integrityHmacHex = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90",
            redactedMode = true
        )

        val state = AiCopilotUiState(
            selectedMode = CopilotMode.ADVISOR,
            vaultUser = com.example.data.firebase.GoogleVaultUser(
                uid = "uid_alice_01",
                displayName = "Alice Network Engineer",
                email = "alice@pulsenet.example"
            ),
            vaultReports = listOf(sampleCloudReport),
            vaultStatusMessage = "Signed PDF evidence record saved to Firebase Cloud Vault."
        )

        composeTestRule.setContent {
            PulseNetTheme {
                AiCopilotScreen(
                    uiState = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectMode = {},
                    onRunAdvisor = {},
                    onSendChat = {},
                    onResetChat = {},
                    onSelectTicketTone = {},
                    onUpdateTicketNotes = {},
                    onGenerateTicket = {},
                    onSelectVisionImage = {},
                    onUpdateVisionPrompt = {},
                    onAnalyzePhoto = {},
                    onExportPdfNow = { exportClicked = true },
                    onReExportCloudReportPdf = { _, rep -> reExportedId = rep.id },
                    onDeleteCloudReport = { id -> deletedId = id }
                )
            }
        }

        composeTestRule.onNodeWithTag("pdf_evidence_cloud_vault_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("copilot_export_pdf_button").performScrollTo().performClick()
        assertTrue(exportClicked)

        composeTestRule.onNodeWithTag("pdf_vault_signed_in_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("cloud_pdf_report_item_pdf_rep_01").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("cloud_pdf_reexport_pdf_rep_01").performScrollTo().performClick()
        assertEquals("pdf_rep_01", reExportedId)

        composeTestRule.onNodeWithTag("cloud_pdf_delete_pdf_rep_01").performScrollTo().performClick()
        assertEquals("pdf_rep_01", deletedId)
    }
}

