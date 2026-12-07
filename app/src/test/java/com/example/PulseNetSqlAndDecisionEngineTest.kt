package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiCopilotRepository
import com.example.data.ai.PRIMARY_MODEL_NAME
import com.example.data.local.DecisionEvaluationRepository
import com.example.data.local.PulseNetDatabase
import com.example.data.local.SpeedTestRecordEntity
import com.example.data.local.TestDecisionEvaluationEntity
import com.example.domain.ai.CalibratedRubricEvaluator
import com.example.domain.ai.CopilotChatMessage
import com.example.domain.ai.DecisionEvaluationParser
import com.example.domain.ai.DecisionScoringUiState
import com.example.domain.ai.DecisionTier
import com.example.domain.ai.EvaluationSource
import com.example.domain.ai.HistorySortOption
import com.example.domain.ai.HistoryVerdictFilter
import com.example.domain.ai.NetworkAdvisorVerdict
import com.example.domain.ai.NetworkDecisionEvaluation
import com.example.domain.ai.RedactedTelemetryContext
import com.example.domain.ai.TicketTone
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.SpeedTestRecord
import com.example.ui.components.DecisionVerdictCard
import com.example.ui.screens.HistoryScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.HistoryFilter
import com.example.ui.viewmodel.HistoryUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PulseNetSqlAndDecisionEngineTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `Room MIGRATION_7_8 preserves v7 records creates decision table with indices and enforces CASCADE delete`() = runTest {
        val dbName = "test_pulsenet_v7_to_v8.db"
        context.deleteDatabase(dbName)

        // Bootstrap a v7 SQLite schema matching PulseNetDatabase v7
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    // Exact v7 DDL from app/schemas/com.example.data.local.PulseNetDatabase/7.json
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `speed_test_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestampMillis` INTEGER NOT NULL, `networkType` TEXT NOT NULL, `wifiSsid` TEXT, `ispName` TEXT NOT NULL, `serverHost` TEXT NOT NULL, `edgeColo` TEXT, `pingMs` REAL NOT NULL, `jitterMs` REAL NOT NULL, `loadedDownloadPingMs` REAL, `loadedUploadPingMs` REAL, `bufferbloatGrade` TEXT, `downloadMbps` REAL NOT NULL, `uploadMbps` REAL NOT NULL, `bytesTransferred` INTEGER NOT NULL, `parallelStreams` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, `isBackgroundCheck` INTEGER NOT NULL, `cappedByDataLimit` INTEGER NOT NULL, `singleStreamDownloadMbps` REAL, `p50DownloadMbps` REAL, `p95DownloadMbps` REAL, `p99DownloadMbps` REAL, `peakDownloadMbps` REAL, `rfc3550JitterMs` REAL, `packetLossPercent` REAL, `httpProtocol` TEXT, `mosScore` REAL)"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_speed_test_records_timestampMillis` ON `speed_test_records` (`timestampMillis`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_speed_test_records_networkType_timestampMillis` ON `speed_test_records` (`networkType`, `timestampMillis`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `network_health_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestampMillis` INTEGER NOT NULL, `isWifiConnected` INTEGER NOT NULL, `transportType` TEXT NOT NULL, `wifiSsid` TEXT, `rssiDbm` INTEGER, `linkSpeedMbps` INTEGER, `frequencyMhz` INTEGER, `downstreamBandwidthKbps` INTEGER NOT NULL, `upstreamBandwidthKbps` INTEGER NOT NULL, `isMetered` INTEGER NOT NULL, `isValidated` INTEGER NOT NULL, `pingMs` REAL, `healthStatus` TEXT NOT NULL, `notes` TEXT NOT NULL)"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_health_logs_timestampMillis` ON `network_health_logs` (`timestampMillis`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `billing_audit_ledger` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `idempotencyKey` TEXT NOT NULL, `correlationId` TEXT NOT NULL, `eventType` TEXT NOT NULL, `verdict` TEXT NOT NULL, `fromStatus` TEXT NOT NULL, `toStatus` TEXT NOT NULL, `tier` TEXT NOT NULL, `planVersion` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `taxMinor` INTEGER NOT NULL, `currencyCode` TEXT NOT NULL, `source` TEXT NOT NULL, `redactedTokenHash` TEXT NOT NULL, `redactedNote` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL)"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_billing_audit_ledger_timestampMillis` ON `billing_audit_ledger` (`timestampMillis`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_billing_audit_ledger_idempotencyKey` ON `billing_audit_ledger` (`idempotencyKey`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `integration_audit_ledger` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tenantId` TEXT NOT NULL, `action` TEXT NOT NULL, `actor` TEXT NOT NULL, `resourceId` TEXT NOT NULL, `verdict` TEXT NOT NULL, `redactedDetail` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL, `prevEntryHash` TEXT NOT NULL, `entryHash` TEXT NOT NULL)"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_integration_audit_ledger_timestampMillis` ON `integration_audit_ledger` (`timestampMillis`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_integration_audit_ledger_tenantId` ON `integration_audit_ledger` (`tenantId`)")
                    db.execSQL(
                        """
                        INSERT INTO `speed_test_records` (
                            `id`, `timestampMillis`, `networkType`, `wifiSsid`, `ispName`,
                            `serverHost`, `edgeColo`, `pingMs`, `jitterMs`, `downloadMbps`,
                            `uploadMbps`, `bytesTransferred`, `parallelStreams`, `durationSeconds`,
                            `isBackgroundCheck`, `cappedByDataLimit`
                        ) VALUES (
                            101, 1750000000000, 'Wi-Fi', 'LegacyWifi', 'FiberISP',
                            'speed.cloudflare.com', 'BOM', 12.5, 1.4, 340.0, 180.0,
                            95000000, 6, 12, 0, 0
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        helper.writableDatabase.close()
        helper.close()

        val db = Room.databaseBuilder(context, PulseNetDatabase::class.java, dbName)
            .addMigrations(PulseNetDatabase.MIGRATION_7_8)
            .allowMainThreadQueries()
            .build()

        try {
            // 1. Existing v7 record survived migration
            val migratedRecords = db.speedTestDao().observeAll().first()
            assertEquals(1, migratedRecords.size)
            assertEquals(101L, migratedRecords.first().id)
            assertEquals(340.0, migratedRecords.first().downloadMbps, 0.01)

            // 2. Verify all 3 indices on test_decision_evaluations exist
            val indexNames = mutableSetOf<String>()
            db.openHelper.readableDatabase.query("PRAGMA index_list(`test_decision_evaluations`)").use { cursor ->
                val nameCol = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameCol >= 0) indexNames.add(cursor.getString(nameCol))
                }
            }
            assertTrue(indexNames.contains("index_test_decision_evaluations_overallScore"))
            assertTrue(indexNames.contains("index_test_decision_evaluations_tierGrade"))
            assertTrue(indexNames.contains("index_test_decision_evaluations_slaDisputeRecommended"))

            // 3. Insert child evaluation and verify ON DELETE CASCADE
            val eval = CalibratedRubricEvaluator.evaluate(migratedRecords.first().toDomain())
            db.testDecisionDao().upsert(TestDecisionEvaluationEntity.fromDomain(eval))
            assertNotNull(db.testDecisionDao().getByRecordId(101L))

            db.speedTestDao().deleteById(101L)
            assertNull(db.testDecisionDao().getByRecordId(101L))
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `TestDecisionEvaluationDao SQL join filters by verdict and sorts by score and download speed`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val fastId = db.speedTestDao().insert(
                SpeedTestRecordEntity(
                    timestampMillis = 1_750_000_001_000L,
                    networkType = "Wi-Fi",
                    wifiSsid = "GigabitFiber",
                    ispName = "ISP-A",
                    serverHost = "speed.cloudflare.com",
                    edgeColo = "BOM",
                    pingMs = 8.0,
                    jitterMs = 1.2,
                    downloadMbps = 520.0,
                    uploadMbps = 250.0,
                    bytesTransferred = 120_000_000L,
                    parallelStreams = 6,
                    durationSeconds = 10,
                    isBackgroundCheck = false,
                    bufferbloatGrade = BufferbloatGrade.A_PLUS.name,
                    packetLossPercent = 0.0
                )
            )
            val midId = db.speedTestDao().insert(
                SpeedTestRecordEntity(
                    timestampMillis = 1_750_000_002_000L,
                    networkType = "5G",
                    wifiSsid = null,
                    ispName = "ISP-B",
                    serverHost = "speed.cloudflare.com",
                    edgeColo = "DEL",
                    pingMs = 38.0,
                    jitterMs = 9.0,
                    downloadMbps = 115.0,
                    uploadMbps = 32.0,
                    bytesTransferred = 60_000_000L,
                    parallelStreams = 4,
                    durationSeconds = 10,
                    isBackgroundCheck = false,
                    bufferbloatGrade = BufferbloatGrade.B.name,
                    packetLossPercent = 0.4
                )
            )
            val badId = db.speedTestDao().insert(
                SpeedTestRecordEntity(
                    timestampMillis = 1_750_000_003_000L,
                    networkType = "Wi-Fi",
                    wifiSsid = "CongestedWifi",
                    ispName = "ISP-C",
                    serverHost = "speed.cloudflare.com",
                    edgeColo = "MAA",
                    pingMs = 142.0,
                    jitterMs = 34.0,
                    downloadMbps = 18.0,
                    uploadMbps = 3.2,
                    bytesTransferred = 15_000_000L,
                    parallelStreams = 4,
                    durationSeconds = 10,
                    isBackgroundCheck = false,
                    bufferbloatGrade = BufferbloatGrade.F.name,
                    packetLossPercent = 4.5
                )
            )

            val allRecords = db.speedTestDao().observeAll().first().map { it.toDomain() }
            val repo = DecisionEvaluationRepository(db.testDecisionDao())
            repo.ensureBaselineEvaluations(allRecords, promisedDownloadMbps = 100.0, slaThresholdPercent = 70)

            // Sort by HIGHEST_SCORE -> fastId > midId > badId
            val highest = repo.observeJoinedFilteredAndSorted(
                verdictFilter = HistoryVerdictFilter.ALL,
                sortOption = HistorySortOption.HIGHEST_SCORE,
                promisedDownloadMbps = 100.0,
                slaThresholdPercent = 70
            ).first()
            assertEquals(listOf(fastId, midId, badId), highest.map { it.record.id })

            // Sort by LOWEST_SCORE -> badId first
            val lowest = repo.observeJoinedFilteredAndSorted(
                verdictFilter = HistoryVerdictFilter.ALL,
                sortOption = HistorySortOption.LOWEST_SCORE,
                promisedDownloadMbps = 100.0,
                slaThresholdPercent = 70
            ).first()
            assertEquals(badId, lowest.first().record.id)

            // Sort by FASTEST_DOWNLOAD -> fastId first
            val fastest = repo.observeJoinedFilteredAndSorted(
                verdictFilter = HistoryVerdictFilter.ALL,
                sortOption = HistorySortOption.FASTEST_DOWNLOAD,
                promisedDownloadMbps = 100.0,
                slaThresholdPercent = 70
            ).first()
            assertEquals(listOf(fastId, midId, badId), fastest.map { it.record.id })

            // Filter SLA_DISPUTE -> only badId
            val slaOnly = repo.observeJoinedFilteredAndSorted(
                verdictFilter = HistoryVerdictFilter.SLA_DISPUTE,
                sortOption = HistorySortOption.NEWEST,
                promisedDownloadMbps = 100.0,
                slaThresholdPercent = 70
            ).first()
            assertEquals(listOf(badId), slaOnly.map { it.record.id })
            assertEquals(1, repo.observeSlaDisputeCount().first())

            // Filter GAMING_READY -> excludes badId
            val gamingOnly = repo.observeJoinedFilteredAndSorted(
                verdictFilter = HistoryVerdictFilter.GAMING_READY,
                sortOption = HistorySortOption.HIGHEST_SCORE,
                promisedDownloadMbps = 100.0,
                slaThresholdPercent = 70
            ).first()
            assertTrue(gamingOnly.any { it.record.id == fastId })
            assertFalse(gamingOnly.any { it.record.id == badId })
        } finally {
            db.close()
        }
    }

    @Test
    fun `CalibratedRubricEvaluator classifies fiber S-tier vs SLA breach F-tier accurately`() {
        val fiber = sampleRecord(
            id = 1L,
            downloadMbps = 480.0,
            uploadMbps = 220.0,
            pingMs = 9.0,
            jitterMs = 1.5,
            bloat = BufferbloatGrade.A_PLUS,
            packetLoss = 0.0
        )
        val fiberEval = CalibratedRubricEvaluator.evaluate(fiber, promisedDownloadMbps = 300.0, slaThresholdPercent = 70)
        assertEquals(DecisionTier.S, fiberEval.tierGrade)
        assertTrue(fiberEval.overallScore >= 92)
        assertTrue(fiberEval.gamingReady)
        assertTrue(fiberEval.videoCallReady)
        assertTrue(fiberEval.streaming4kReady)
        assertFalse(fiberEval.slaDisputeRecommended)

        val degraded = sampleRecord(
            id = 2L,
            downloadMbps = 14.0,
            uploadMbps = 2.5,
            pingMs = 135.0,
            jitterMs = 28.0,
            bloat = BufferbloatGrade.F,
            packetLoss = 4.2
        )
        val degradedEval = CalibratedRubricEvaluator.evaluate(degraded, promisedDownloadMbps = 100.0, slaThresholdPercent = 70)
        assertTrue(degradedEval.tierGrade == DecisionTier.F || degradedEval.tierGrade == DecisionTier.D)
        assertFalse(degradedEval.gamingReady)
        assertFalse(degradedEval.videoCallReady)
        assertFalse(degradedEval.streaming4kReady)
        assertTrue(degradedEval.slaDisputeRecommended)
    }

    @Test
    fun `DecisionEvaluationParser parses valid structured Gemini JSON and rejects malformed text`() {
        val validJson = """
            {
              "overallScore": 87,
              "tierGrade": "A",
              "category": "Balanced Fiber",
              "gamingReady": true,
              "videoCallReady": true,
              "streaming4kReady": true,
              "slaDisputeRecommended": false,
              "confidencePercent": 93,
              "summaryReason": "Low latency and stable throughput pass all checks.",
              "recommendedAction": "Keep SQM active during evening peak hours."
            }
        """.trimIndent()

        val parsed = DecisionEvaluationParser.parse(
            recordId = 77L,
            rawJson = validJson,
            modelUsed = PRIMARY_MODEL_NAME
        )
        assertEquals(77L, parsed.recordId)
        assertEquals(87, parsed.overallScore)
        assertEquals(DecisionTier.A, parsed.tierGrade)
        assertEquals(EvaluationSource.GEMINI_AI, parsed.evaluationSource)
        assertEquals(PRIMARY_MODEL_NAME, parsed.modelUsed)
        assertTrue(parsed.gamingReady)
        assertFalse(parsed.slaDisputeRecommended)

        var threw = false
        try {
            DecisionEvaluationParser.parse(77L, "not valid json ```", PRIMARY_MODEL_NAME)
        } catch (_: SerializationException) {
            threw = true
        }
        assertTrue("Expected SerializationException on malformed output", threw)
    }

    @Test
    fun `DecisionEvaluationRepository upgrades Room v8 row with redacted Gemini evaluation and surfaces real AI errors`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val insertedId = db.speedTestDao().insert(
                SpeedTestRecordEntity(
                    timestampMillis = 1_750_000_010_000L,
                    networkType = "Wi-Fi",
                    wifiSsid = "TopSecretOfficeSSID",
                    ispName = "CorpISP 198.51.100.22",
                    serverHost = "speed.cloudflare.com",
                    edgeColo = "BOM",
                    pingMs = 22.0,
                    jitterMs = 4.0,
                    downloadMbps = 42.0,
                    uploadMbps = 18.0,
                    bytesTransferred = 45_000_000L,
                    parallelStreams = 6,
                    durationSeconds = 10,
                    isBackgroundCheck = false,
                    bufferbloatGrade = BufferbloatGrade.D.name,
                    packetLossPercent = 1.5
                )
            )
            val record = db.speedTestDao().observeAll().first().first().toDomain()

            var capturedContext: RedactedTelemetryContext? = null
            var shouldFail = false
            val fakeAi = object : AiCopilotRepository {
                override suspend fun analyzeNetwork(context: RedactedTelemetryContext): NetworkAdvisorVerdict =
                    error("Unused")
                override suspend fun streamTroubleshootingReply(
                    context: RedactedTelemetryContext?,
                    history: List<CopilotChatMessage>,
                    userMessage: String,
                    onChunk: (String) -> Unit
                ): Pair<String, String> = error("Unused")
                override suspend fun streamIspTicketDraft(
                    context: RedactedTelemetryContext,
                    tone: TicketTone,
                    extraNotes: String,
                    onChunk: (String) -> Unit
                ): Pair<String, String> = error("Unused")
                override suspend fun streamVisionAnalysis(
                    bitmap: Bitmap,
                    userPrompt: String,
                    context: RedactedTelemetryContext?,
                    onChunk: (String) -> Unit
                ): Pair<String, String> = error("Unused")

                override suspend fun evaluateNetworkDecision(
                    recordId: Long,
                    context: RedactedTelemetryContext,
                    promisedDownloadMbps: Double,
                    slaThresholdPercent: Int
                ): NetworkDecisionEvaluation {
                    capturedContext = context
                    if (shouldFail) {
                        throw IllegalStateException("Firebase App Check token rejected (403)")
                    }
                    return NetworkDecisionEvaluation(
                        recordId = recordId,
                        overallScore = 51,
                        tierGrade = DecisionTier.D,
                        category = "ISP SLA Shortfall",
                        gamingReady = false,
                        videoCallReady = true,
                        streaming4kReady = true,
                        slaDisputeRecommended = true,
                        confidencePercent = 94,
                        summaryReason = "Measured 42 Mbps breaches the 70 Mbps SLA floor with Grade D bufferbloat.",
                        recommendedAction = "Draft an ISP SLA ticket with signed PDF evidence.",
                        evaluationSource = EvaluationSource.GEMINI_AI,
                        modelUsed = PRIMARY_MODEL_NAME,
                        evaluatedAtMillis = 1_750_000_020_000L
                    )
                }
            }

            val repo = DecisionEvaluationRepository(db.testDecisionDao(), fakeAi)
            val baseline = repo.ensureBaselineEvaluation(record, promisedDownloadMbps = 100.0, slaThresholdPercent = 70)
            assertEquals(EvaluationSource.LOCAL_CALIBRATED, baseline.evaluationSource)

            // Upgrade with Gemini AI -> asserts PII redaction + Room v8 persistence
            val upgraded = repo.evaluateWithGeminiAi(record, promisedDownloadMbps = 100.0, slaThresholdPercent = 70)
            assertEquals(EvaluationSource.GEMINI_AI, upgraded.evaluationSource)
            assertEquals(51, upgraded.overallScore)
            val promptSent = capturedContext?.promptPayload.orEmpty()
            assertFalse(promptSent.contains("TopSecretOfficeSSID"))
            assertFalse(promptSent.contains("198.51.100.22"))

            val stored = repo.getForRecord(insertedId)
            assertEquals(EvaluationSource.GEMINI_AI, stored?.evaluationSource)
            assertEquals(PRIMARY_MODEL_NAME, stored?.modelUsed)

            // Real AI failure must propagate transparently without silent fallback
            shouldFail = true
            var errorMessage = ""
            try {
                repo.evaluateWithGeminiAi(record)
            } catch (e: IllegalStateException) {
                errorMessage = e.message.orEmpty()
            }
            assertTrue(errorMessage.contains("App Check"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `DecisionVerdictCard displays score tier Yes-No pills SLA callout error banner and action callbacks`() {
        var aiClicked = false
        var ticketClicked = false

        val slaEval = NetworkDecisionEvaluation(
            recordId = 19L,
            overallScore = 44,
            tierGrade = DecisionTier.D,
            category = "ISP SLA Shortfall",
            gamingReady = false,
            videoCallReady = true,
            streaming4kReady = false,
            slaDisputeRecommended = true,
            confidencePercent = 91,
            summaryReason = "Download 28 Mbps is below your 70 Mbps SLA floor.",
            recommendedAction = "Export signed PDF evidence and open an ISP SLA support ticket.",
            evaluationSource = EvaluationSource.GEMINI_AI,
            modelUsed = PRIMARY_MODEL_NAME,
            evaluatedAtMillis = 1_750_000_000_000L
        )

        composeTestRule.setContent {
            PulseNetTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = androidx.compose.ui.Modifier.verticalScroll(
                        androidx.compose.foundation.rememberScrollState()
                    )
                ) {
                    DecisionVerdictCard(
                        evaluation = slaEval,
                        scoringState = DecisionScoringUiState.Error(19L, "Transient Gemini 503 error"),
                        onScoreWithGemini = { aiClicked = true },
                        onDraftIspTicket = { ticketClicked = true }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("decision_verdict_card").assertExists()
        composeTestRule.onNodeWithTag("decision_score_value").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("44").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("decision_tier_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("decision_pill_gaming").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("decision_pill_calls").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("decision_pill_4k").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("decision_pill_sla").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("decision_sla_callout_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("decision_ai_error_banner").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("decision_verify_ai_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("decision_draft_sla_ticket_button").performScrollTo().performClick()
        assertTrue(aiClicked)
        assertTrue(ticketClicked)
    }

    @Test
    fun `HistoryScreen verdict filter and score sort chips trigger callbacks cleanly`() {
        var selectedVerdict = HistoryVerdictFilter.ALL
        var selectedSort = HistorySortOption.NEWEST
        val rec = sampleRecord(
            id = 55L,
            downloadMbps = 32.0,
            uploadMbps = 8.0,
            pingMs = 68.0,
            jitterMs = 19.0,
            bloat = BufferbloatGrade.D,
            packetLoss = 2.0
        )
        val eval = CalibratedRubricEvaluator.evaluate(rec, promisedDownloadMbps = 100.0, slaThresholdPercent = 70)

        composeTestRule.setContent {
            PulseNetTheme {
                HistoryScreen(
                    uiState = HistoryUiState(
                        records = listOf(rec),
                        decisionsByRecordId = mapOf(rec.id to eval),
                        slaDisputeCount = 1,
                        selectedFilter = HistoryFilter.ALL,
                        selectedVerdictFilter = HistoryVerdictFilter.ALL,
                        selectedSort = HistorySortOption.NEWEST
                    ),
                    onSelectFilter = {},
                    onDeleteRecord = {},
                    onClearAll = {},
                    onNavigateToTest = {},
                    onSelectVerdictFilter = { selectedVerdict = it },
                    onSelectSort = { selectedSort = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("history_verdict_sla_dispute").performScrollTo().performClick()
        assertEquals(HistoryVerdictFilter.SLA_DISPUTE, selectedVerdict)

        composeTestRule.onNodeWithTag("history_sort_highest_score").performScrollTo().performClick()
        assertEquals(HistorySortOption.HIGHEST_SCORE, selectedSort)

        composeTestRule.onNodeWithTag("history_score_badge_55", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("history_sla_flag_55", useUnmergedTree = true).assertExists()
    }

    private fun sampleRecord(
        id: Long,
        downloadMbps: Double,
        uploadMbps: Double,
        pingMs: Double,
        jitterMs: Double,
        bloat: BufferbloatGrade,
        packetLoss: Double
    ) = SpeedTestRecord(
        id = id,
        timestampMillis = 1_750_000_000_000L + id,
        networkType = "Wi-Fi",
        wifiSsid = "HomeFiber",
        ispName = "FiberISP",
        serverHost = "speed.cloudflare.com",
        edgeColo = "BOM",
        pingMs = pingMs,
        jitterMs = jitterMs,
        downloadMbps = downloadMbps,
        uploadMbps = uploadMbps,
        bytesTransferred = 64_000_000L,
        parallelStreams = 6,
        durationSeconds = 10,
        isBackgroundCheck = false,
        loadedDownloadPingMs = pingMs + 25.0,
        loadedUploadPingMs = pingMs + 20.0,
        bufferbloatGrade = bloat,
        packetLossPercent = packetLoss
    )
}
