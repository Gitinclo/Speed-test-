package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.cloud.CloudApiResult
import com.example.data.cloud.CloudControlPlaneClient
import com.example.data.cloud.CloudSyncPreferencesRepository
import com.example.domain.cloud.CloudSyncPreferences
import com.example.domain.cloud.CloudSyncStatus
import com.example.domain.cloud.IndiaCloudCostEstimator
import com.example.domain.cloud.IndiaTaxProfile
import com.example.domain.cloud.RbiMandateBand
import com.example.domain.model.SpeedTestRecord
import com.example.domain.security.TelemetryIntegritySigner
import com.example.domain.subscription.QuotaDecision
import com.example.ui.components.CloudControlPlanePanel
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.CloudSyncUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class CloudControlPlaneAndIndiaBillingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun indiaCloudCostEstimator_computesAllThreeTaxProfilesAndRbiThreshold() {
        val b2cIntra = IndiaCloudCostEstimator.estimateMonthly(
            taxProfile = IndiaTaxProfile.INDIVIDUAL_B2C_OIDAR,
            intraStateGst = true,
            estimatedMonthlySpeedTestGb = 1_000
        )
        assertEquals(850L, b2cIntra.subtotalInr)
        assertEquals(153L, b2cIntra.totalGstInr)
        assertEquals(76L, b2cIntra.cgstInr)
        assertEquals(77L, b2cIntra.sgstInr)
        assertEquals(0L, b2cIntra.igstInr)
        assertEquals(1003L, b2cIntra.totalInvoiceInr)
        assertEquals(1003L, b2cIntra.effectiveNetCostInr)
        assertEquals(RbiMandateBand.AUTO_PAY_ELIGIBLE, b2cIntra.rbiMandateBand)
        assertTrue(b2cIntra.cloudflareEdgeSavingsInr > 10_000L)

        val b2bInter = IndiaCloudCostEstimator.estimateMonthly(
            taxProfile = IndiaTaxProfile.BUSINESS_B2B_GST_ITC,
            intraStateGst = false,
            estimatedMonthlySpeedTestGb = 1_000
        )
        assertEquals(0L, b2bInter.cgstInr)
        assertEquals(0L, b2bInter.sgstInr)
        assertEquals(153L, b2bInter.igstInr)
        assertEquals(1003L, b2bInter.totalInvoiceInr)
        // ITC recoverable => effective net cost equals subtotal
        assertEquals(850L, b2bInter.effectiveNetCostInr)

        val sez = IndiaCloudCostEstimator.estimateMonthly(
            taxProfile = IndiaTaxProfile.SEZ_ZERO_RATED,
            intraStateGst = false,
            estimatedMonthlySpeedTestGb = 1_000
        )
        assertEquals(0L, sez.totalGstInr)
        assertEquals(850L, sez.totalInvoiceInr)
        assertEquals(850L, sez.effectiveNetCostInr)

        // Heavy control-plane overage crosses RBI 15,000 INR e-mandate threshold
        val highSpend = IndiaCloudCostEstimator.estimateMonthly(
            taxProfile = IndiaTaxProfile.BUSINESS_B2B_GST_ITC,
            intraStateGst = false,
            estimatedMonthlySpeedTestGb = 1_000,
            controlPlaneApiEgressGb = 2_500.0
        )
        assertTrue(highSpend.totalInvoiceInr > IndiaCloudCostEstimator.RBI_E_MANDATE_AFA_FREE_CEILING_INR)
        assertEquals(RbiMandateBand.MANUAL_AFA_REQUIRED, highSpend.rbiMandateBand)
    }

    @Test
    fun cloudControlPlaneClient_enforcesHttpsAndBlocksPrivateTargets() {
        val signer = TelemetryIntegritySigner.forEphemeralKey(ByteArray(32) { 0x42 })
        val client = CloudControlPlaneClient(okHttpClient = OkHttpClient(), signer = signer)

        assertFalse(client.validateControlPlaneUrl("http://pulsenet.example.com").isAllowed)
        assertFalse(client.validateControlPlaneUrl("https://127.0.0.1:8443").isAllowed)
        assertFalse(client.validateControlPlaneUrl("https://169.254.169.254").isAllowed)
        assertFalse(client.validateControlPlaneUrl("https://192.168.1.50").isAllowed)
        assertTrue(client.validateControlPlaneUrl("https://pulsenet-api-asia-south1.run.app/").isAllowed)
    }

    @Test
    fun cloudControlPlaneClient_signsTelemetrySyncRedactsPiiAndHandles429() = runBlocking {
        val signer = TelemetryIntegritySigner.forEphemeralKey(ByteArray(32) { 0x2A })
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .build()
        val client = CloudControlPlaneClient(
            okHttpClient = okHttp,
            signer = signer,
            allowLoopbackForTests = true
        )

        var capturedHeaders = mapOf<String, String>()
        var capturedBody = ""
        val server = ServerSocket(0)
        val port = server.localPort
        val worker = thread(start = true) {
            // Request 1: 200 OK sync response
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val reqLine = reader.readLine().orEmpty()
                val hdrs = mutableMapOf<String, String>()
                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        val k = line.substring(0, idx).trim().lowercase()
                        val v = line.substring(idx + 1).trim()
                        hdrs[k] = v
                        if (k == "content-length") contentLength = v.toIntOrNull() ?: 0
                    }
                }
                val buf = CharArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = reader.read(buf, read, contentLength - read)
                    if (n <= 0) break
                    read += n
                }
                capturedHeaders = hdrs + ("_request_line" to reqLine)
                capturedBody = String(buf, 0, read)
                val jsonReply = """{"acceptedCount":1,"deduplicatedCount":0,"serverWatermarkMillis":1733300000000,"region":"asia-south1 (Mumbai)","remainingWindowQuota":119}"""
                val rawResp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${jsonReply.toByteArray().size}\r\nConnection: close\r\n\r\n$jsonReply"
                sock.getOutputStream().write(rawResp.toByteArray())
                sock.getOutputStream().flush()
            }
            // Request 2: 429 Rate Limited response
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val jsonReply = """{"error":"rate_limited"}"""
                val rawResp = "HTTP/1.1 429 Too Many Requests\r\nRetry-After: 45\r\nContent-Type: application/json\r\nContent-Length: ${jsonReply.toByteArray().size}\r\nConnection: close\r\n\r\n$jsonReply"
                sock.getOutputStream().write(rawResp.toByteArray())
                sock.getOutputStream().flush()
            }
        }

        try {
            val sampleRecord = SpeedTestRecord(
                timestampMillis = 1733300000000L,
                networkType = "Wi-Fi",
                wifiSsid = "HomeSecretWifi_5G",
                ispName = "Airtel Fiber",
                serverHost = "speed.cloudflare.com",
                edgeColo = "BOM",
                pingMs = 14.2,
                jitterMs = 1.9,
                downloadMbps = 312.5,
                uploadMbps = 148.2,
                bytesTransferred = 96_400_000L,
                parallelStreams = 6,
                durationSeconds = 12,
                isBackgroundCheck = false
            )
            val syncResult = client.syncTelemetryBatch(
                baseUrl = "http://127.0.0.1:$port",
                records = listOf(sampleRecord),
                redactSensitive = true,
                encryptPayload = false
            )
            assertTrue(syncResult is CloudApiResult.Success)
            val ok = syncResult as CloudApiResult.Success
            assertEquals(1, ok.data.acceptedCount)
            assertEquals("asia-south1 (Mumbai)", ok.data.region)
            assertTrue(capturedHeaders.containsKey(CloudControlPlaneClient.HEADER_SIGNATURE.lowercase()))
            assertTrue(capturedHeaders.containsKey(CloudControlPlaneClient.HEADER_KEY_ID.lowercase()))
            assertTrue(capturedHeaders.containsKey(CloudControlPlaneClient.HEADER_BODY_SHA256.lowercase()))
            // Verify raw Wi-Fi SSID was hashed before sending over the wire
            assertFalse(capturedBody.contains("HomeSecretWifi_5G"))
            assertTrue(capturedBody.contains("SSID#"))

            val rateLimited = client.fetchQuotaStatus("http://127.0.0.1:$port")
            assertTrue(rateLimited is CloudApiResult.RateLimited)
            assertEquals(45, (rateLimited as CloudApiResult.RateLimited).retryAfterSeconds)
        } finally {
            server.close()
            worker.join(2000)
        }
    }

    @Test
    fun cloudSyncPreferencesRepository_persistsWatermarksAndEnforcesDailyQuota() = runBlocking {
        val tempFile = File.createTempFile("pulsenet_cloud_sync_${UUID.randomUUID()}", ".preferences_pb")
        tempFile.deleteOnExit()
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { tempFile }
        )
        val repo = CloudSyncPreferencesRepository(dataStore = dataStore, dailySyncCallLimit = 2)

        assertTrue(repo.tryConsumeDailySyncCall(nowMillis = 1_700_000_000_000L) is QuotaDecision.Allowed)
        assertTrue(repo.tryConsumeDailySyncCall(nowMillis = 1_700_000_001_000L) is QuotaDecision.Allowed)
        assertTrue(repo.tryConsumeDailySyncCall(nowMillis = 1_700_000_002_000L) is QuotaDecision.Blocked)

        repo.setIndiaTaxProfile(IndiaTaxProfile.SEZ_ZERO_RATED)
        repo.recordSyncSuccess(
            acceptedCount = 5,
            newWatermarkMillis = 1_700_000_005_000L,
            bytesSent = 2048L,
            bytesReceived = 512L,
            serverRegion = "asia-south1 (Mumbai)"
        )
        val snapshot = repo.getPreferences(nowMillis = 1_700_000_005_000L)
        assertEquals(IndiaTaxProfile.SEZ_ZERO_RATED, snapshot.selectedTaxProfile)
        assertEquals(5, snapshot.totalRecordsSynced)
        assertEquals(2560L, snapshot.totalControlPlaneBytes)
        assertEquals(2, snapshot.dailySyncCallsUsed)
    }

    @Test
    fun cloudControlPlanePanel_rendersTaxProfilesEdgeSavingsAndSyncActions() {
        var selectedProfile = IndiaTaxProfile.INDIVIDUAL_B2C_OIDAR
        var syncClicked = false

        composeRule.setContent {
            PulseNetTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CloudControlPlanePanel(
                        state = CloudSyncUiState(
                            preferences = CloudSyncPreferences(
                                cloudSyncEnabled = true,
                                controlPlaneBaseUrl = "https://pulsenet-api-asia-south1.run.app",
                                selectedTaxProfile = selectedProfile,
                                estimatedMonthlySpeedTestGb = 1000
                            ),
                            status = CloudSyncStatus.READY,
                            deviceKeyFingerprint = "a1b2c3d4e5f6",
                            costEstimate = IndiaCloudCostEstimator.estimateMonthly(
                                taxProfile = selectedProfile,
                                intraStateGst = true,
                                estimatedMonthlySpeedTestGb = 1000
                            )
                        ),
                        onToggleCloudSync = {},
                        onSaveControlPlaneUrl = {},
                        onSyncNow = { syncClicked = true },
                        onVerifyEntitlement = {},
                        onSelectTaxProfile = { selectedProfile = it },
                        onSetIntraStateGst = {},
                        onSetEstimatedMonthlyGb = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("cloud_control_plane_panel").assertExists()
        composeRule.onNodeWithTag("cloud_edge_routing_strip").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cloud_sync_now_button").performScrollTo().performClick()
        assertTrue(syncClicked)
        composeRule.onNodeWithText("Sync Now").assertIsDisplayed()

        composeRule.onNodeWithTag("cloud_india_gst_card").performScrollTo()
        composeRule.onNodeWithTag("india_tax_chip_business_b2b_gst_itc").performScrollTo().performClick()
        assertEquals(IndiaTaxProfile.BUSINESS_B2B_GST_ITC, selectedProfile)
        composeRule.onNodeWithTag("rbi_mandate_status_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun cloudControlPlaneClient_rejectsMalformedBillingSignatureAndSignsTelemetryReads() = runBlocking {
        val signer = TelemetryIntegritySigner.forEphemeralKey(ByteArray(32) { 0x5C })
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .build()
        val client = CloudControlPlaneClient(
            okHttpClient = okHttp,
            signer = signer,
            allowLoopbackForTests = true
        )

        var capturedGetHeaders = mapOf<String, String>()
        val server = ServerSocket(0)
        val port = server.localPort
        val validHex64 = "a".repeat(64)
        val worker = thread(start = true) {
            // Request 1: verified=true with malformed serverSignatureHex -> must be rejected by client
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.lowercase().startsWith("content-length:")) {
                        contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    }
                }
                if (contentLength > 0) reader.read(CharArray(contentLength))
                val badSigReply = """{"verified":true,"authoritativeTier":"PRO_ANNUAL","authoritativeStatus":"ACTIVE","serverEventId":"evt_1","serverTimestampMillis":1733300000000,"serverSignatureHex":"not-valid-hex","region":"asia-south1 (Mumbai)"}"""
                val rawResp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${badSigReply.toByteArray().size}\r\nConnection: close\r\n\r\n$badSigReply"
                sock.getOutputStream().write(rawResp.toByteArray())
                sock.getOutputStream().flush()
            }
            // Request 2: verified=true with valid 64-char hex serverSignatureHex -> accepted
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.lowercase().startsWith("content-length:")) {
                        contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    }
                }
                if (contentLength > 0) reader.read(CharArray(contentLength))
                val goodSigReply = """{"verified":true,"authoritativeTier":"PRO_ANNUAL","authoritativeStatus":"ACTIVE","serverEventId":"evt_2","serverTimestampMillis":1733300001000,"serverSignatureHex":"$validHex64","region":"asia-south1 (Mumbai)"}"""
                val rawResp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${goodSigReply.toByteArray().size}\r\nConnection: close\r\n\r\n$goodSigReply"
                sock.getOutputStream().write(rawResp.toByteArray())
                sock.getOutputStream().flush()
            }
            // Request 3: signed GET /v1/sync/telemetry
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val reqLine = reader.readLine().orEmpty()
                val hdrs = mutableMapOf<String, String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        hdrs[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                }
                capturedGetHeaders = hdrs + ("_request_line" to reqLine)
                val fetchReply = """{"region":"asia-south1 (Mumbai)","records":[{"recordTimestampMillis":1733300000000,"downloadMbps":250.0,"uploadMbps":120.0,"pingMs":11.5,"jitterMs":1.2,"networkType":"Wi-Fi","redactedNetworkLabel":"SSID#abc123","serverRegion":"BOM","dataUsedMb":50.0}]}"""
                val rawResp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${fetchReply.toByteArray().size}\r\nConnection: close\r\n\r\n$fetchReply"
                sock.getOutputStream().write(rawResp.toByteArray())
                sock.getOutputStream().flush()
            }
        }

        try {
            val badResult = client.verifyBillingEntitlement(
                baseUrl = "http://127.0.0.1:$port",
                packageName = "com.aistudio.pulsenet.kxwrmq",
                currentTier = "FREE",
                currentStatus = "FREE",
                rawPurchaseToken = "token-001"
            )
            assertTrue(badResult is CloudApiResult.Failure)

            val goodResult = client.verifyBillingEntitlement(
                baseUrl = "http://127.0.0.1:$port",
                packageName = "com.aistudio.pulsenet.kxwrmq",
                currentTier = "FREE",
                currentStatus = "FREE",
                rawPurchaseToken = "token-001"
            )
            assertTrue(goodResult is CloudApiResult.Success)
            assertEquals(validHex64, (goodResult as CloudApiResult.Success).data.serverSignatureHex)

            val fetchResult = client.fetchSyncedTelemetry(
                baseUrl = "http://127.0.0.1:$port",
                sinceMillis = 0L,
                limit = 20
            )
            assertTrue(fetchResult is CloudApiResult.Success)
            val fetched = (fetchResult as CloudApiResult.Success).data
            assertEquals(1, fetched.records.size)
            assertTrue(capturedGetHeaders.containsKey(CloudControlPlaneClient.HEADER_KEY_ID.lowercase()))
            assertTrue(capturedGetHeaders.containsKey(CloudControlPlaneClient.HEADER_TIMESTAMP.lowercase()))
            assertTrue(capturedGetHeaders.containsKey(CloudControlPlaneClient.HEADER_NONCE.lowercase()))
            assertTrue(capturedGetHeaders.containsKey(CloudControlPlaneClient.HEADER_BODY_SHA256.lowercase()))
            assertTrue(capturedGetHeaders.containsKey(CloudControlPlaneClient.HEADER_SIGNATURE.lowercase()))
        } finally {
            server.close()
            worker.join(2000)
        }
    }
}
