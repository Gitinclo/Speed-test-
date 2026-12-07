package com.example

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.IspEvidencePdfExporter
import com.example.data.export.SpeedTestShareExporter
import com.example.data.local.BillingAuditLedgerEntity
import com.example.data.local.IntegrationAuditLedgerEntity
import com.example.data.local.NetworkHealthLogEntity
import com.example.data.local.PulseNetDatabase
import com.example.data.local.SettingsRepository
import com.example.data.network.RotatingPayloadPool
import com.example.data.network.SpeedTestEngine
import com.example.data.network.UncompressibleUploadBody
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.HardwareTuningProfile
import com.example.domain.model.HttpProtocolPreference
import com.example.domain.model.NetworkDiagnosticError
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.EndpointValidationResult
import com.example.domain.security.SafePublicEndpointDns
import com.example.domain.security.SafePublicEndpointInterceptor
import com.example.domain.subscription.StateTransitionResult
import com.example.domain.subscription.SubscriptionStatus
import com.example.domain.subscription.SubscriptionTier
import com.example.ui.screens.SubscriptionPaywallScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.SubscriptionUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
class PulseNetHardeningAndMigrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    // =========================================================================
    // 1. Room Forward-Only Migration Tests (v1 -> v8, v2 -> v8, v3 -> v8, v4 -> v8, v5 -> v8, v6 -> v8)
    // =========================================================================

    @Test
    fun `room migrates v1 database cleanly to v5 preserving existing records and creating v2-v5 tables`() = runBlocking {
        val dbName = "test_mig_v1_v5_${UUID.randomUUID()}.db"
        createLegacyDatabase(dbName, version = 1) { db ->
            createV1SpeedTestTable(db)
            db.execSQL(
                """
                INSERT INTO speed_test_records (
                    timestampMillis, networkType, wifiSsid, ispName, serverHost, edgeColo,
                    pingMs, jitterMs, downloadMbps, uploadMbps, bytesTransferred,
                    parallelStreams, durationSeconds, isBackgroundCheck
                ) VALUES (
                    1700000001000, 'WIFI', 'LegacyLabWiFi', 'FiberISP', 'speed.cloudflare.com', 'SJC',
                    11.2, 1.8, 412.5, 198.4, 52000000, 6, 12, 0
                )
                """.trimIndent()
            )
        }

        val migrated = openMigratedV8Database(dbName)
        try {
            val records = migrated.speedTestDao().observeAll().first()
            assertEquals(1, records.size)
            val legacy = records.first()
            assertEquals("LegacyLabWiFi", legacy.wifiSsid)
            assertEquals(412.5, legacy.downloadMbps, 0.01)
            assertFalse(legacy.cappedByDataLimit)
            assertNull(legacy.bufferbloatGrade)
            assertNull(legacy.singleStreamDownloadMbps)

            // Verify v2 network_health_logs table works post-migration
            migrated.networkHealthDao().insert(
                NetworkHealthLogEntity(
                    timestampMillis = 1700000002000L,
                    isWifiConnected = true,
                    transportType = "WIFI",
                    wifiSsid = "LegacyLabWiFi",
                    rssiDbm = -54,
                    linkSpeedMbps = 866,
                    frequencyMhz = 5180,
                    downstreamBandwidthKbps = 500_000,
                    upstreamBandwidthKbps = 250_000,
                    isMetered = false,
                    isValidated = true,
                    pingMs = 10.5,
                    healthStatus = "HEALTHY",
                    notes = "Post v1->v5 migration probe"
                )
            )
            assertEquals(1, migrated.networkHealthDao().observeRecentLogs(10).first().size)

            // Verify v5 billing_audit_ledger table & indices work post-migration
            migrated.billingAuditLedgerDao().append(
                BillingAuditLedgerEntity(
                    idempotencyKey = "mig-key-1",
                    correlationId = "corr-1",
                    eventType = "PURCHASE_VERIFIED",
                    verdict = "APPLIED",
                    fromStatus = "FREE",
                    toStatus = "ACTIVE",
                    tier = "PRO_MONTHLY",
                    planVersion = "v2026.1",
                    amountMinor = 499L,
                    taxMinor = 0L,
                    currencyCode = "USD",
                    source = "PLAY_BILLING",
                    redactedTokenHash = "tok_1234",
                    redactedNote = "Verified after migration",
                    timestampMillis = 1700000003000L
                )
            )
            assertEquals(1, migrated.billingAuditLedgerDao().observeTotalCount().first())
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `room migrates v2, v3, and v4 databases cleanly to v5 without schema mismatch or data loss`() = runBlocking {
        // v2 -> v5
        val dbV2 = "test_mig_v2_v5_${UUID.randomUUID()}.db"
        createLegacyDatabase(dbV2, version = 2) { db ->
            createV1SpeedTestTable(db)
            PulseNetDatabase.MIGRATION_1_2.migrate(db)
            db.execSQL(
                """
                INSERT INTO network_health_logs (
                    timestampMillis, isWifiConnected, transportType, wifiSsid,
                    rssiDbm, linkSpeedMbps, frequencyMhz, downstreamBandwidthKbps,
                    upstreamBandwidthKbps, isMetered, isValidated, pingMs, healthStatus, notes
                ) VALUES (1700000100000, 1, 'WIFI', 'Office5G', -60, 1200, 5240, 600000, 300000, 0, 1, 12.0, 'HEALTHY', 'v2 row')
                """.trimIndent()
            )
        }
        val migratedV2 = openMigratedV8Database(dbV2)
        try {
            assertEquals("v2 row", migratedV2.networkHealthDao().observeLatestLog().first()?.notes)
        } finally {
            migratedV2.close()
            context.deleteDatabase(dbV2)
        }

        // v3 -> v5
        val dbV3 = "test_mig_v3_v5_${UUID.randomUUID()}.db"
        createLegacyDatabase(dbV3, version = 3) { db ->
            createV1SpeedTestTable(db)
            PulseNetDatabase.MIGRATION_1_2.migrate(db)
            PulseNetDatabase.MIGRATION_2_3.migrate(db)
            db.execSQL(
                """
                INSERT INTO speed_test_records (
                    timestampMillis, networkType, wifiSsid, ispName, serverHost, edgeColo,
                    pingMs, jitterMs, loadedDownloadPingMs, loadedUploadPingMs, bufferbloatGrade,
                    downloadMbps, uploadMbps, bytesTransferred, parallelStreams, durationSeconds,
                    isBackgroundCheck, cappedByDataLimit
                ) VALUES (
                    1700000200000, 'CELLULAR', NULL, '5GCarrier', 'speed.cloudflare.com', 'LAX',
                    22.0, 4.1, 35.0, 40.0, 'A', 280.0, 45.0, 40000000, 6, 12, 0, 1
                )
                """.trimIndent()
            )
        }
        val migratedV3 = openMigratedV8Database(dbV3)
        try {
            val row = migratedV3.speedTestDao().observeAll().first().single()
            assertEquals("A", row.bufferbloatGrade)
            assertTrue(row.cappedByDataLimit)
            assertEquals(35.0, row.loadedDownloadPingMs ?: 0.0, 0.01)
        } finally {
            migratedV3.close()
            context.deleteDatabase(dbV3)
        }

        // v4 -> v5
        val dbV4 = "test_mig_v4_v5_${UUID.randomUUID()}.db"
        createLegacyDatabase(dbV4, version = 4) { db ->
            createV1SpeedTestTable(db)
            PulseNetDatabase.MIGRATION_1_2.migrate(db)
            PulseNetDatabase.MIGRATION_2_3.migrate(db)
            PulseNetDatabase.MIGRATION_3_4.migrate(db)
            db.execSQL(
                """
                INSERT INTO speed_test_records (
                    timestampMillis, networkType, wifiSsid, ispName, serverHost, edgeColo,
                    pingMs, jitterMs, loadedDownloadPingMs, loadedUploadPingMs, bufferbloatGrade,
                    downloadMbps, uploadMbps, bytesTransferred, parallelStreams, durationSeconds,
                    isBackgroundCheck, cappedByDataLimit, singleStreamDownloadMbps, p50DownloadMbps,
                    p95DownloadMbps, p99DownloadMbps, peakDownloadMbps, rfc3550JitterMs,
                    packetLossPercent, httpProtocol, mosScore
                ) VALUES (
                    1700000300000, 'WIFI', 'Studio6E', 'SonicFiber', 'speed.cloudflare.com', 'SJC',
                    6.5, 0.8, 10.2, 11.4, 'A_PLUS', 940.0, 890.0, 95000000, 8, 15, 0, 0,
                    610.0, 935.0, 955.0, 962.0, 970.0, 0.7, 0.0, 'h2', 4.41
                )
                """.trimIndent()
            )
        }
        val migratedV4 = openMigratedV8Database(dbV4)
        try {
            val row = migratedV4.speedTestDao().observeAll().first().single()
            assertEquals(610.0, row.singleStreamDownloadMbps ?: 0.0, 0.01)
            assertEquals(4.41, row.mosScore ?: 0.0, 0.01)
            assertEquals("h2", row.httpProtocol)
            assertEquals(0, migratedV4.billingAuditLedgerDao().observeTotalCount().first())
        } finally {
            migratedV4.close()
            context.deleteDatabase(dbV4)
        }
    }

    @Test
    fun `room migrates v5 database cleanly to v6 creating history and health-log timestamp indices`() = runBlocking {
        val dbV5 = "test_mig_v5_v6_${UUID.randomUUID()}.db"
        createLegacyDatabase(dbV5, version = 5) { db ->
            createV1SpeedTestTable(db)
            PulseNetDatabase.MIGRATION_1_2.migrate(db)
            PulseNetDatabase.MIGRATION_2_3.migrate(db)
            PulseNetDatabase.MIGRATION_3_4.migrate(db)
            PulseNetDatabase.MIGRATION_4_5.migrate(db)
        }
        val migratedV6 = openMigratedV8Database(dbV5)
        try {
            // Trigger database open & verify all 3 v6 indices exist in sqlite_master
            assertEquals(0, migratedV6.speedTestDao().observeRecent(10).first().size)
            val indexNames = mutableSetOf<String>()
            migratedV6.openHelper.readableDatabase.query(
                "SELECT name FROM sqlite_master WHERE type = 'index'"
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    indexNames += cursor.getString(0)
                }
            }
            assertTrue(indexNames.contains("index_speed_test_records_timestampMillis"))
            assertTrue(indexNames.contains("index_speed_test_records_networkType_timestampMillis"))
            assertTrue(indexNames.contains("index_network_health_logs_timestampMillis"))
            assertTrue(indexNames.contains("index_billing_audit_ledger_timestampMillis"))
            assertTrue(indexNames.contains("index_billing_audit_ledger_idempotencyKey"))
            assertTrue(indexNames.contains("index_integration_audit_ledger_timestampMillis"))
            assertTrue(indexNames.contains("index_integration_audit_ledger_tenantId"))
            assertEquals(0, migratedV6.integrationAuditLedgerDao().count())
        } finally {
            migratedV6.close()
            context.deleteDatabase(dbV5)
        }
    }

    @Test
    fun `room migrates v6 database via MIGRATION_6_7 preserving records and creating indexed integration_audit_ledger`() = runBlocking {
        val dbV6 = "test_mig_v6_v8_${UUID.randomUUID()}.db"
        createLegacyDatabase(dbV6, version = 6) { db ->
            createV1SpeedTestTable(db)
            PulseNetDatabase.MIGRATION_1_2.migrate(db)
            PulseNetDatabase.MIGRATION_2_3.migrate(db)
            PulseNetDatabase.MIGRATION_3_4.migrate(db)
            PulseNetDatabase.MIGRATION_4_5.migrate(db)
            PulseNetDatabase.MIGRATION_5_6.migrate(db)
            db.execSQL(
                """
                INSERT INTO speed_test_records (
                    timestampMillis, networkType, wifiSsid, ispName, serverHost, edgeColo,
                    pingMs, jitterMs, loadedDownloadPingMs, loadedUploadPingMs, bufferbloatGrade,
                    downloadMbps, uploadMbps, bytesTransferred, parallelStreams, durationSeconds,
                    isBackgroundCheck, cappedByDataLimit, singleStreamDownloadMbps, p50DownloadMbps,
                    p95DownloadMbps, p99DownloadMbps, peakDownloadMbps, rfc3550JitterMs,
                    packetLossPercent, httpProtocol, mosScore
                ) VALUES (
                    1700000400000, 'WIFI', 'LabV6', 'FiberNet', 'speed.cloudflare.com', 'BOM',
                    9.8, 1.1, 14.2, 16.5, 'A', 620.0, 290.0, 80000000, 6, 12, 0, 0,
                    410.0, 615.0, 635.0, 642.0, 650.0, 0.9, 0.0, 'h2', 4.35
                )
                """.trimIndent()
            )
        }

        val migrated = openMigratedV8Database(dbV6)
        try {
            val records = migrated.speedTestDao().observeAll().first()
            assertEquals(1, records.size)
            assertEquals("LabV6", records.first().wifiSsid)
            assertEquals(620.0, records.first().downloadMbps, 0.01)

            // Verify MIGRATION_6_7 created integration_audit_ledger and accepts hash-chained entries
            migrated.integrationAuditLedgerDao().append(
                IntegrationAuditLedgerEntity(
                    tenantId = "tenant_v6_mig",
                    action = "WEBHOOK_DISPATCH",
                    actor = "system",
                    resourceId = "hook_01",
                    verdict = "ALLOWED",
                    redactedDetail = "Post v6->v7->v8 migration check",
                    timestampMillis = 1700000405000L,
                    prevEntryHash = "0".repeat(64),
                    entryHash = "a".repeat(64)
                )
            )
            assertEquals(1, migrated.integrationAuditLedgerDao().count())
            assertEquals("tenant_v6_mig", migrated.integrationAuditLedgerDao().getLatest()?.tenantId)

            val indexNames = mutableSetOf<String>()
            migrated.openHelper.readableDatabase.query(
                "SELECT name FROM sqlite_master WHERE type = 'index'"
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    indexNames += cursor.getString(0)
                }
            }
            assertTrue(indexNames.contains("index_integration_audit_ledger_timestampMillis"))
            assertTrue(indexNames.contains("index_integration_audit_ledger_tenantId"))
            assertTrue(indexNames.contains("index_test_decision_evaluations_overallScore"))
        } finally {
            migrated.close()
            context.deleteDatabase(dbV6)
        }
    }

    // =========================================================================
    // 2. Custom Endpoint SSRF, DNS Rebinding & Redirect Blocking
    // =========================================================================

    @Test
    fun `custom endpoint validator blocks loopback, private LAN, CGNAT, metadata, IPv6 ULA, obfuscated IPs, and unsafe schemes`() {
        val blockedUrls = listOf(
            "http://localhost:8080",
            "https://127.0.0.1/ping",
            "http://10.0.0.5:9000",
            "http://172.16.0.1",
            "http://192.168.1.50:8080",
            "http://100.64.1.1",
            "http://169.254.169.254/latest/meta-data",
            "http://[::1]:8080",
            "http://[fc00::1]",
            "http://[fe80::1]",
            "http://[::ffff:127.0.0.1]",
            "http://0x7f000001",
            "http://2130706433",
            "http://router.local",
            "http://service.internal",
            "file:///etc/passwd",
            "ftp://speed.example.com",
            "https://user:secret@speed.example.com"
        )
        blockedUrls.forEach { url ->
            val result = CustomEndpointValidator.validateUrl(url)
            assertTrue("Expected SSRF validator to block $url but got $result", result is EndpointValidationResult.Rejected)
        }

        val allowed = CustomEndpointValidator.validateUrl("https://speed.example.com:8443/")
        assertTrue(allowed is EndpointValidationResult.Allowed)
    }

    @Test
    fun `SafePublicEndpointDns rejects DNS responses containing private or link-local addresses`() {
        val fakeDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = listOf(
                InetAddress.getByAddress(
                    hostname,
                    byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte())
                )
            )
        }
        val safeDns = SafePublicEndpointDns(delegate = fakeDns)
        var threw = false
        try {
            safeDns.lookup("evil.example.com")
        } catch (e: IOException) {
            threw = true
            assertTrue(e.message.orEmpty().contains("Blocked restricted endpoint IP", ignoreCase = true))
        }
        assertTrue("Expected SafePublicEndpointDns to throw IOException on private IP", threw)
    }

    @Test
    fun `SafePublicEndpointInterceptor blocks 302 redirects pointing to cloud metadata IP`() {
        val redirectToMetadataInterceptor = Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(302)
                .message("Found")
                .header("Location", "http://169.254.169.254/latest/meta-data/")
                .body("".toResponseBody("text/plain".toMediaType()))
                .build()
        }
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor(SafePublicEndpointInterceptor())
            .addInterceptor(redirectToMetadataInterceptor)
            .build()

        var threw = false
        try {
            client.newCall(Request.Builder().url("https://speed.example.com/ping").build()).execute()
        } catch (e: IOException) {
            threw = true
            assertTrue(e.message.orEmpty().contains("Blocked unsafe redirect target", ignoreCase = true))
        }
        assertTrue("Expected SafePublicEndpointInterceptor to block unsafe redirect", threw)
    }

    @Test
    fun `redirect guard blocks HTTPS-to-HTTP downgrade and cross-host redirects while allowing same-host path`() {
        val origin = "https://speed.example.com/ping".toHttpUrl()

        val downgrade = CustomEndpointValidator.validateRedirectTarget(
            origin = origin,
            locationHeader = "http://speed.example.com/ping"
        )
        assertTrue(downgrade is EndpointValidationResult.Rejected)
        assertTrue((downgrade as EndpointValidationResult.Rejected).reason.contains("downgrade", ignoreCase = true))

        val crossHost = CustomEndpointValidator.validateRedirectTarget(
            origin = origin,
            locationHeader = "https://attacker.example.org/ping"
        )
        assertTrue(crossHost is EndpointValidationResult.Rejected)
        assertTrue((crossHost as EndpointValidationResult.Rejected).reason.contains("Cross-host", ignoreCase = true))

        val sameHostRelative = CustomEndpointValidator.validateRedirectTarget(
            origin = origin,
            locationHeader = "/v2/ping"
        )
        assertTrue(sameHostRelative is EndpointValidationResult.Allowed)

        // Verify OkHttp default client explicitly disables automatic SSL redirects
        val defaultClient = SpeedTestEngine.defaultOkHttpClient()
        assertFalse(defaultClient.followSslRedirects)
    }

    @Test
    fun `NetworkDiagnosticError maps transport exceptions cleanly to typed domain errors`() {
        val timeout = NetworkDiagnosticError.fromThrowable(SocketTimeoutException("read timed out"), "download")
        assertTrue(timeout is NetworkDiagnosticError.Timeout)
        assertEquals("NET_TIMEOUT", timeout.code)

        val blocked = NetworkDiagnosticError.fromThrowable(IOException("Blocked unsafe redirect target: Cross-host"))
        assertTrue(blocked is NetworkDiagnosticError.BlockedEndpoint)
        assertEquals("NET_ENDPOINT_BLOCKED", blocked.code)

        val unknownHost = NetworkDiagnosticError.fromThrowable(UnknownHostException("no dns"))
        assertTrue(unknownHost is NetworkDiagnosticError.ProbeFailed)
        assertEquals("NET_PROBE_FAILED", unknownHost.code)

        val cancelled = NetworkDiagnosticError.fromThrowable(CancellationException("cancelled"))
        assertTrue(cancelled is NetworkDiagnosticError.Cancelled)
        assertEquals("NET_CANCELLED", cancelled.code)
    }

    // =========================================================================
    // 3. Debug-Only Local Entitlement Preview Gating
    // =========================================================================

    @Test
    fun `SubscriptionRepository rejects all local preview simulations when allowLocalPreview is false`() = runBlocking {
        val dataStoreFile = File(context.cacheDir, "test_release_sub_${UUID.randomUUID()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create { dataStoreFile }
        val db = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = SubscriptionRepository(
                dataStore = dataStore,
                billingAuditDao = db.billingAuditLedgerDao(),
                allowLocalPreview = false
            )
            assertFalse(repo.isLocalPreviewEnabled)

            val previewRes = repo.activateLocalPreview(SubscriptionTier.PRO_ANNUAL)
            assertTrue(previewRes is StateTransitionResult.InvalidTransition)

            val simStatusRes = repo.simulateLocalStatus(SubscriptionStatus.GRACE_PERIOD)
            assertTrue(simStatusRes is StateTransitionResult.InvalidTransition)

            val staleRes = repo.simulateStaleOutOfOrderEvent()
            assertTrue(staleRes is StateTransitionResult.InvalidTransition)

            val dupRes = repo.simulateDuplicateIdempotencyReplay()
            assertTrue(dupRes is StateTransitionResult.InvalidTransition)

            // Entitlement remains FREE
            val state = repo.getCurrentEntitlement()
            assertEquals(SubscriptionTier.FREE, state.tier)
            assertFalse(state.hasProAccess())

            // Blocked attempts were recorded in immutable audit ledger
            val auditEntries = repo.observeAuditLedger(10).first()
            assertTrue(auditEntries.size >= 4)
        } finally {
            db.close()
            dataStoreFile.delete()
        }
    }

    @Test
    fun `SubscriptionPaywallScreen hides local entitlement tester card when isLocalPreviewEnabled is false`() {
        composeRule.setContent {
            PulseNetTheme {
                SubscriptionPaywallScreen(
                    uiState = SubscriptionUiState(),
                    snackbarHostState = SnackbarHostState(),
                    onBack = {},
                    onSelectTier = {},
                    onSubscribeClick = { _ -> },
                    onRestoreClick = {},
                    onActivateLocalPreviewTier = {},
                    onSimulateLocalStatus = {},
                    onClearStatusMessage = {},
                    isLocalPreviewEnabled = false
                )
            }
        }
        composeRule.onNodeWithTag("local_entitlement_tester_card").assertDoesNotExist()
    }

    @Test
    fun `SubscriptionPaywallScreen shows local entitlement tester card when isLocalPreviewEnabled is true`() {
        composeRule.setContent {
            PulseNetTheme {
                SubscriptionPaywallScreen(
                    uiState = SubscriptionUiState(),
                    snackbarHostState = SnackbarHostState(),
                    onBack = {},
                    onSelectTier = {},
                    onSubscribeClick = { _ -> },
                    onRestoreClick = {},
                    onActivateLocalPreviewTier = {},
                    onSimulateLocalStatus = {},
                    onClearStatusMessage = {},
                    isLocalPreviewEnabled = true
                )
            }
        }
        composeRule.onNodeWithTag("local_entitlement_tester_card")
            .performScrollTo()
            .assertIsDisplayed()
    }

    // =========================================================================
    // 4. Privacy Redaction in JSON, CSV, and PDF Exports
    // =========================================================================

    @Test
    fun `exports redact Wi-Fi SSID and IP or email strings by default and preserve when opt-out is chosen`() {
        val record = SpeedTestRecord(
            id = 42L,
            timestampMillis = 1712345678000L,
            networkType = "WIFI",
            wifiSsid = "MyPrivateHomeWiFi_5G",
            ispName = "FiberNet (client 203.0.113.42 / ops@isp.test)",
            serverHost = "speed.cloudflare.com",
            edgeColo = "SJC",
            pingMs = 9.4,
            jitterMs = 1.2,
            loadedDownloadPingMs = 18.0,
            loadedUploadPingMs = 21.0,
            bufferbloatGrade = BufferbloatGrade.A,
            downloadMbps = 512.4,
            uploadMbps = 240.8,
            bytesTransferred = 64_000_000L,
            parallelStreams = 6,
            durationSeconds = 12,
            isBackgroundCheck = false
        )

        val redactedJson = SpeedTestShareExporter.buildSummaryJson(
            record = record,
            unit = SpeedUnit.MBPS,
            serverRegion = ServerRegion.AUTO,
            testMode = TestMode.QUICK,
            redactSensitiveFields = true
        )
        assertFalse(redactedJson.contains("MyPrivateHomeWiFi_5G"))
        assertTrue(redactedJson.contains("SSID#"))
        assertFalse(redactedJson.contains("203.0.113.42"))
        assertFalse(redactedJson.contains("ops@isp.test"))

        val unredactedJson = SpeedTestShareExporter.buildSummaryJson(
            record = record,
            unit = SpeedUnit.MBPS,
            serverRegion = ServerRegion.AUTO,
            testMode = TestMode.QUICK,
            redactSensitiveFields = false
        )
        assertTrue(unredactedJson.contains("MyPrivateHomeWiFi_5G"))
        assertTrue(unredactedJson.contains("203.0.113.42"))

        val redactedCsv = SpeedTestShareExporter.buildHistoryCsv(
            records = listOf(record),
            redactSensitiveFields = true
        )
        assertFalse(redactedCsv.contains("MyPrivateHomeWiFi_5G"))
        assertTrue(redactedCsv.contains("SSID#"))

        val pdfFile = IspEvidencePdfExporter.writeSingleRunPdfFile(
            context = context,
            record = record,
            serverRegion = ServerRegion.AUTO,
            testMode = TestMode.QUICK,
            promisedDownloadMbps = 500.0,
            slaThresholdPercent = 70,
            redactSensitiveFields = true
        )
        assertTrue(pdfFile.exists() && pdfFile.length() > 100L)
        val header = pdfFile.readBytes().take(5).toByteArray().decodeToString()
        assertEquals("%PDF-", header)
        pdfFile.delete()
    }

    // =========================================================================
    // 5. RotatingPayloadPool, Isolated Single-Stream Pool & Hardware Profiles
    // =========================================================================

    @Test
    fun `RotatingPayloadPool rotates slabs and offsets and UncompressibleUploadBody writes exact length`() {
        val pool = RotatingPayloadPool(slotCount = 4, slotSizeBytes = 64 * 1024, seed = 42L)
        val s0 = pool.slabFor(streamIndex = 0, chunkIndex = 0)
        val s1 = pool.slabFor(streamIndex = 0, chunkIndex = 1)
        val s2 = pool.slabFor(streamIndex = 1, chunkIndex = 0)
        assertNotSame(s0, s1)
        assertNotSame(s0, s2)
        val off0 = pool.startOffsetFor(0, 0)
        val off1 = pool.startOffsetFor(0, 1)
        assertNotEquals(off0, off1)

        val counter = AtomicLong(0L)
        val body = UncompressibleUploadBody(
            payloadPool = pool,
            totalPayloadBytes = 150_000L,
            bytesCounter = counter,
            isActive = { true },
            streamIndex = 2,
            writeSliceBytes = 32 * 1024
        )
        val sink = Buffer()
        body.writeTo(sink)
        assertEquals(150_000L, sink.size)
        assertEquals(150_000L, counter.get())
    }

    @Test
    fun `SpeedTestEngine isolates single-stream OkHttp connection pool and dispatcher`() {
        val engine = SpeedTestEngine()
        val multiH2 = engine.clientForProtocol(HttpProtocolPreference.AUTO_HTTP2, isolatedSingleStream = false)
        val singleH2 = engine.clientForProtocol(HttpProtocolPreference.AUTO_HTTP2, isolatedSingleStream = true)
        assertNotSame(multiH2, singleH2)
        assertNotSame(multiH2.connectionPool, singleH2.connectionPool)
        assertEquals(1, singleH2.dispatcher.maxRequestsPerHost)

        val multiH1 = engine.clientForProtocol(HttpProtocolPreference.FORCE_HTTP1_1, isolatedSingleStream = false)
        val singleH1 = engine.clientForProtocol(HttpProtocolPreference.FORCE_HTTP1_1, isolatedSingleStream = true)
        assertNotSame(multiH1, singleH1)
        assertNotSame(multiH1.connectionPool, singleH1.connectionPool)
        assertEquals(1, singleH1.dispatcher.maxRequestsPerHost)
    }

    @Test
    fun `SettingsRepository persists hardwareTuningProfile and redactSensitiveExports`() = runBlocking {
        val file = File(context.cacheDir, "test_settings_hardening_${UUID.randomUUID()}.preferences_pb")
        val store = PreferenceDataStoreFactory.create { file }
        try {
            val repo = SettingsRepository(store)
            val defaults = repo.getCurrentSettings()
            assertTrue(defaults.redactSensitiveExports)
            assertEquals(HardwareTuningProfile.BALANCED, defaults.hardwareTuningProfile)

            repo.setHardwareTuningProfile(HardwareTuningProfile.FLAGSHIP_WIFI7)
            repo.setRedactSensitiveExports(false)

            val updated = repo.getCurrentSettings()
            assertEquals(HardwareTuningProfile.FLAGSHIP_WIFI7, updated.hardwareTuningProfile)
            assertEquals(HardwareTuningProfile.FLAGSHIP_WIFI7.recommendedStreams, updated.parallelStreams)
            assertFalse(updated.redactSensitiveExports)
        } finally {
            file.delete()
        }
    }

    // =========================================================================
    // Helpers for Legacy SQLite Schema Bootstrapping
    // =========================================================================

    private fun createLegacyDatabase(
        dbName: String,
        version: Int,
        onCreateSchema: (SupportSQLiteDatabase) -> Unit
    ) {
        context.deleteDatabase(dbName)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    onCreateSchema(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        helper.writableDatabase.close()
        helper.close()
    }

    private fun openMigratedV8Database(dbName: String): PulseNetDatabase {
        return Room.databaseBuilder(context, PulseNetDatabase::class.java, dbName)
            .addMigrations(
                PulseNetDatabase.MIGRATION_1_2,
                PulseNetDatabase.MIGRATION_2_3,
                PulseNetDatabase.MIGRATION_3_4,
                PulseNetDatabase.MIGRATION_4_5,
                PulseNetDatabase.MIGRATION_5_6,
                PulseNetDatabase.MIGRATION_6_7,
                PulseNetDatabase.MIGRATION_7_8
            )
            .allowMainThreadQueries()
            .build()
    }

    private fun createV1SpeedTestTable(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `speed_test_records` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `timestampMillis` INTEGER NOT NULL,
                `networkType` TEXT NOT NULL,
                `wifiSsid` TEXT,
                `ispName` TEXT NOT NULL,
                `serverHost` TEXT NOT NULL,
                `edgeColo` TEXT,
                `pingMs` REAL NOT NULL,
                `jitterMs` REAL NOT NULL,
                `downloadMbps` REAL NOT NULL,
                `uploadMbps` REAL NOT NULL,
                `bytesTransferred` INTEGER NOT NULL,
                `parallelStreams` INTEGER NOT NULL,
                `durationSeconds` INTEGER NOT NULL,
                `isBackgroundCheck` INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
}
