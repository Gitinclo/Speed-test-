package com.example

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.BitmapDownscaler
import com.example.data.local.BillingAuditLedgerEntity
import com.example.data.local.IntegrationAuditLedgerEntity
import com.example.data.local.NetworkHealthLogEntity
import com.example.data.local.PulseNetDatabase
import com.example.data.network.CloudflareMetaDto
import com.example.data.network.SpeedTestEngine
import com.example.data.system.MemoryAndStorageOptimizer
import com.example.domain.diagnostics.DeviceRamTier
import com.example.domain.diagnostics.PlayMemoryPolicyEvaluator
import com.example.domain.diagnostics.PolicyComplianceGrade
import com.example.ui.components.MemoryAndStorageVitalsCard
import com.example.ui.theme.PulseNetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PulseNetMemoryAndStorageOptimizationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `PlayMemoryPolicyEvaluator classifies 4GB 6GB and 8GB tiers and grades accurately`() {
        val lean4Gb = PlayMemoryPolicyEvaluator.evaluate(
            deviceTotalRamMb = 4096.0,
            totalPssMb = 62.0,
            privateDirtyRssMb = 44.0,
            dalvikHeapUsedMb = 28.0,
            dalvikHeapMaxMb = 256.0,
            nativeHeapAllocatedMb = 14.0,
            retainedBitmapMb = 0.0,
            apkCodeSizeMb = 8.4,
            roomDatabaseBytes = 128 * 1024L,
            roomWalAndShmBytes = 32 * 1024L,
            dataStoreBytes = 12 * 1024L,
            shareCacheBytes = 512 * 1024L,
            shareCacheFileCount = 3
        )
        assertEquals(DeviceRamTier.RAM_4GB, lean4Gb.ram.ramTier)
        assertEquals(2048.0, lean4Gb.ram.foregroundLimitMb, 0.01)
        assertEquals(1024.0, lean4Gb.ram.backgroundLimitMb, 0.01)
        assertEquals(PolicyComplianceGrade.EXCEEDS_SPEC, lean4Gb.overallGrade)
        assertTrue(lean4Gb.ram.fgHeadroomPercent > 95.0)

        val tier6Gb = PlayMemoryPolicyEvaluator.evaluate(
            deviceTotalRamMb = 6144.0,
            totalPssMb = 1100.0,
            privateDirtyRssMb = 900.0,
            dalvikHeapUsedMb = 220.0,
            dalvikHeapMaxMb = 512.0,
            nativeHeapAllocatedMb = 300.0,
            retainedBitmapMb = 250.0, // Exceeds 200 MB BG Bitmap cap!
            apkCodeSizeMb = 12.0,
            roomDatabaseBytes = 256 * 1024L,
            roomWalAndShmBytes = 0L,
            dataStoreBytes = 10 * 1024L,
            shareCacheBytes = 1024 * 1024L,
            shareCacheFileCount = 4
        )
        assertEquals(DeviceRamTier.RAM_6GB, tier6Gb.ram.ramTier)
        assertEquals(PolicyComplianceGrade.VIOLATION, tier6Gb.ram.bitmapGrade)
        assertEquals(PolicyComplianceGrade.VIOLATION, tier6Gb.overallGrade)

        val tier8Gb = PlayMemoryPolicyEvaluator.evaluate(
            deviceTotalRamMb = 8192.0,
            totalPssMb = 2400.0, // Exceeds 2250 MB FG cap
            privateDirtyRssMb = 2300.0,
            dalvikHeapUsedMb = 300.0,
            dalvikHeapMaxMb = 512.0,
            nativeHeapAllocatedMb = 600.0,
            retainedBitmapMb = 0.0,
            apkCodeSizeMb = 9.0,
            roomDatabaseBytes = 64 * 1024L,
            roomWalAndShmBytes = 0L,
            dataStoreBytes = 8 * 1024L,
            shareCacheBytes = 0L,
            shareCacheFileCount = 0
        )
        assertEquals(DeviceRamTier.RAM_8GB_PLUS, tier8Gb.ram.ramTier)
        assertEquals(PolicyComplianceGrade.VIOLATION, tier8Gb.ram.ramGrade)
    }

    @Test
    fun `pruneShareCache enforces age count and byte caps deterministically`() {
        val tempRoot = kotlin.io.path.createTempDirectory("pulsenet_rom_cache_test_").toFile()
        try {
            val shareDir = File(tempRoot, MemoryAndStorageOptimizer.SHARE_SUBDIR).apply { mkdirs() }
            val now = 1_800_000_000_000L

            // 1. Stale file older than 7 days
            val staleFile = File(shareDir, "stale_report.png").apply {
                writeBytes(ByteArray(30 * 1024))
                setLastModified(now - TimeUnit.DAYS.toMillis(10))
            }

            // 2. Create 20 recent files (each 40 KB = 800 KB total), cap to max 5 files / 150 KB
            val recentFiles = (1..20).map { index ->
                File(shareDir, "recent_$index.png").apply {
                    writeBytes(ByteArray(40 * 1024))
                    setLastModified(now - (21 - index) * 1_000L)
                }
            }

            val result = MemoryAndStorageOptimizer.pruneShareCache(
                cacheDir = tempRoot,
                maxBytes = 150 * 1024L,
                maxFiles = 5,
                maxAgeDays = 7L,
                nowMillis = now
            )

            assertFalse("Stale file must be deleted", staleFile.exists())
            assertTrue("Remaining files must respect count cap", result.remainingFiles <= 5)
            assertTrue("Remaining bytes must respect byte cap", result.remainingBytes <= 150 * 1024L)
            assertTrue("Deleted count should include stale + overflow", result.deletedFiles >= 17)
            assertTrue("Newest file must be preserved", recentFiles.last().exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `onTrimMemory evicts initialized OkHttp pools without forcing lazy init`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            var engineInitCalls = 0
            val engine = SpeedTestEngine()

            // Case 1: Engine not initialized yet -> must NOT trigger lazy creation on trim
            val optimizerUninitialized = MemoryAndStorageOptimizer(
                context = context,
                databaseProvider = { db },
                speedTestEngineProvider = {
                    engineInitCalls++
                    engine
                },
                isSpeedTestEngineInitialized = { false }
            )
            val evictedWhenUninitialized = optimizerUninitialized.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
            assertEquals(0, evictedWhenUninitialized)
            assertEquals(0, engineInitCalls)

            // Case 2: Engine initialized -> evicts primary OkHttp pool cleanly
            val optimizerInitialized = MemoryAndStorageOptimizer(
                context = context,
                databaseProvider = { db },
                speedTestEngineProvider = {
                    engineInitCalls++
                    engine
                },
                isSpeedTestEngineInitialized = { true }
            )
            val evictedWhenInitialized = optimizerInitialized.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
            assertTrue("Should evict at least primary connection pool", evictedWhenInitialized >= 1)
            assertEquals(1, engineInitCalls)

            val snapshot = optimizerInitialized.captureVitalsReport()
            assertEquals("UI_HIDDEN (Background)", snapshot.ram.lastTrimLevelLabel)
            assertEquals(1, snapshot.ram.trimEventsHandled)
        } finally {
            db.close()
        }
    }

    @Test
    fun `compactRoomDatabase prunes excess health logs while preserving append-only audit ledgers`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            // Insert 80 health logs
            repeat(80) { i ->
                db.networkHealthDao().insert(
                    NetworkHealthLogEntity(
                        timestampMillis = 1_000_000L + i * 1_000L,
                        isWifiConnected = true,
                        transportType = "WIFI",
                        wifiSsid = null,
                        rssiDbm = -55,
                        linkSpeedMbps = 433,
                        frequencyMhz = 5180,
                        downstreamBandwidthKbps = 100_000,
                        upstreamBandwidthKbps = 50_000,
                        isMetered = false,
                        isValidated = true,
                        pingMs = 12.0,
                        healthStatus = "HEALTHY",
                        notes = "Probe $i"
                    )
                )
            }
            // Insert 1 billing audit entry + 1 integration audit entry
            db.billingAuditLedgerDao().append(
                BillingAuditLedgerEntity(
                    idempotencyKey = "idem_1",
                    correlationId = "corr_1",
                    eventType = "PURCHASE_VERIFIED",
                    verdict = "APPLIED",
                    fromStatus = "FREE",
                    toStatus = "ACTIVE",
                    tier = "PRO_MONTHLY",
                    planVersion = "v1",
                    amountMinor = 499,
                    taxMinor = 0,
                    currencyCode = "USD",
                    source = "PLAY_BILLING",
                    redactedTokenHash = "tok_123456789abc",
                    redactedNote = "Verified",
                    timestampMillis = 2_000_000L
                )
            )
            db.integrationAuditLedgerDao().append(
                IntegrationAuditLedgerEntity(
                    tenantId = "tenant_abc",
                    action = "API_KEY_ISSUED",
                    actor = "owner:tenant_abc",
                    resourceId = "key_1",
                    verdict = "ALLOWED",
                    redactedDetail = "Issued scoped key",
                    timestampMillis = 2_000_000L,
                    prevEntryHash = "GENESIS",
                    entryHash = "a".repeat(64)
                )
            )

            val optimizer = MemoryAndStorageOptimizer(
                context = context,
                databaseProvider = { db },
                speedTestEngineProvider = { SpeedTestEngine() },
                isSpeedTestEngineInitialized = { false }
            )

            val compaction = optimizer.compactRoomDatabase(maxHealthLogs = 50)
            assertEquals(30, compaction.prunedHealthLogs)
            assertEquals(50, db.networkHealthDao().observeRecentLogs(limit = 200).first().size)
            assertEquals(1, db.billingAuditLedgerDao().getTotalCount())
            assertEquals(1, db.integrationAuditLedgerDao().count())
        } finally {
            db.close()
        }
    }

    @Test
    fun `BitmapDownscaler caps resolution and recycles original bitmap when scaling`() {
        val huge = Bitmap.createBitmap(3000, 2000, Bitmap.Config.RGB_565)
        val scaled = BitmapDownscaler.downscaleBitmap(huge, maxEdgePx = 1000)
        try {
            assertEquals(1000, scaled.width)
            assertEquals(667, scaled.height)
            assertTrue("Original bitmap must be recycled after scaling", huge.isRecycled)
            assertFalse("Scaled bitmap must remain active until caller finishes", scaled.isRecycled)
        } finally {
            if (!scaled.isRecycled) scaled.recycle()
        }
    }

    @Test
    fun `CloudflareMetaDto decodes cleanly with kotlinx serialization without Moshi`() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        val payload = """
            {"clientIp":"203.0.113.42","httpProtocol":"HTTP/2","asn":13335,"asOrganization":"Cloudflare","colo":"BOM","country":"IN","city":"Mumbai","extraField":"ignored"}
        """.trimIndent()
        val dto = json.decodeFromString<CloudflareMetaDto>(payload)
        assertEquals("Cloudflare", dto.asOrganization)
        assertEquals("BOM", dto.colo)
        assertEquals(13335, dto.asn)
    }

    @Test
    fun `MemoryAndStorageVitalsCard renders EXCEEDS SPEC badge and wires action buttons`() {
        val sampleReport = PlayMemoryPolicyEvaluator.evaluate(
            deviceTotalRamMb = 4096.0,
            totalPssMb = 54.2,
            privateDirtyRssMb = 40.0,
            dalvikHeapUsedMb = 22.0,
            dalvikHeapMaxMb = 256.0,
            nativeHeapAllocatedMb = 12.0,
            retainedBitmapMb = 0.0,
            apkCodeSizeMb = 7.9,
            roomDatabaseBytes = 96 * 1024L,
            roomWalAndShmBytes = 16 * 1024L,
            dataStoreBytes = 8 * 1024L,
            shareCacheBytes = 128 * 1024L,
            shareCacheFileCount = 2
        )
        var refreshed = false
        var optimized = false

        composeRule.setContent {
            PulseNetTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    MemoryAndStorageVitalsCard(
                        report = sampleReport,
                        isOptimizing = false,
                        lastOptimizationMessage = "Evicted 1 socket pool(s) • Reclaimed 256.0 KB",
                        onRefresh = { refreshed = true },
                        onOptimizeNow = { optimized = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("diag_ram_rom_vitals_card").assertIsDisplayed()
        composeRule.onNodeWithTag("diag_ram_rom_grade_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("diag_ram_rom_status_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diag_ram_rom_refresh_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("diag_ram_rom_optimize_button").performScrollTo().performClick()

        assertTrue(refreshed)
        assertTrue(optimized)
    }
}
