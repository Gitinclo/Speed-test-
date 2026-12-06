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
import com.example.data.export.IspEvidencePdfExporter
import com.example.data.local.PulseNetDatabase
import com.example.data.subscription.GuardrailQuotaRepository
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.TestMode
import com.example.domain.model.UserSettings
import com.example.domain.security.PiiRedactor
import com.example.domain.security.TelemetryIntegritySigner
import com.example.domain.subscription.AuditVerdict
import com.example.domain.subscription.BillingAuditRecord
import com.example.domain.subscription.BillingEvent
import com.example.domain.subscription.BillingEventType
import com.example.domain.subscription.BillingFinancialMath
import com.example.domain.subscription.DoubleSubscriptionCheckResult
import com.example.domain.subscription.EntitlementSource
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.GuardrailHealthSnapshot
import com.example.domain.subscription.IspSlaAnalyzer
import com.example.domain.subscription.MoneyMinorUnits
import com.example.domain.subscription.StateTransitionResult
import com.example.domain.subscription.SubscriptionStateMachine
import com.example.domain.subscription.SubscriptionStatus
import com.example.domain.subscription.SubscriptionTier
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SubscriptionPaywallScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.SubscriptionUiState
import com.example.ui.viewmodel.VerificationBannerState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class PulseNetGuardrailsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun sampleRecord(
        timestampMillis: Long = 1_700_000_000_000L,
        downloadMbps: Double = 140.0,
        uploadMbps: Double = 70.0,
        pingMs: Double = 15.0
    ) = SpeedTestRecord(
        id = 1L,
        timestampMillis = timestampMillis,
        networkType = "WIFI",
        wifiSsid = "HomeOffice5G",
        ispName = "MetroFiber",
        serverHost = "speed.cloudflare.com",
        edgeColo = "SIN",
        pingMs = pingMs,
        jitterMs = 1.8,
        loadedDownloadPingMs = 22.0,
        loadedUploadPingMs = 26.0,
        bufferbloatGrade = BufferbloatGrade.A,
        downloadMbps = downloadMbps,
        uploadMbps = uploadMbps,
        bytesTransferred = 35_000_000L,
        parallelStreams = 6,
        durationSeconds = 12,
        isBackgroundCheck = false,
        mosScore = 4.38
    )

    @Test
    fun nineStateMachine_enforcesMonotonicOrdering_revocationOverride_andOfflineGrace() {
        assertEquals(9, SubscriptionStatus.entries.size)
        val keys = mutableSetOf<String>()
        var state = EntitlementState()

        // 1. NONE (FREE) -> TRIALING
        val trialStart = BillingEvent(
            idempotencyKey = "evt-trial-1",
            type = BillingEventType.TRIAL_STARTED,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 10_000L,
            expiresAtMillis = 50_000L
        )
        val r1 = SubscriptionStateMachine.applyEvent(state, keys, trialStart) as StateTransitionResult.Applied
        state = r1.newState
        keys.add(trialStart.idempotencyKey)
        assertEquals(SubscriptionStatus.TRIALING, state.status)
        assertTrue(state.hasProAccess(nowMillis = 20_000L))
        assertFalse(state.hasProAccess(nowMillis = 60_000L)) // Past trial expiration

        // 2. TRIALING -> ACTIVE -> PAUSED -> ACTIVE (Resumed)
        val activate = BillingEvent(
            idempotencyKey = "evt-active-2",
            type = BillingEventType.PURCHASE_ACTIVATED,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 30_000L,
            expiresAtMillis = 900_000_000L
        )
        state = (SubscriptionStateMachine.applyEvent(state, keys, activate) as StateTransitionResult.Applied).newState
        keys.add(activate.idempotencyKey)
        assertTrue(state.hasProAccess(nowMillis = 35_000L))

        val pause = BillingEvent(
            idempotencyKey = "evt-pause-3",
            type = BillingEventType.PAUSED_BY_USER,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 40_000L
        )
        state = (SubscriptionStateMachine.applyEvent(state, keys, pause) as StateTransitionResult.Applied).newState
        keys.add(pause.idempotencyKey)
        assertEquals(SubscriptionStatus.PAUSED, state.status)
        assertFalse(state.hasProAccess(nowMillis = 45_000L))

        val resume = BillingEvent(
            idempotencyKey = "evt-resume-4",
            type = BillingEventType.RESUMED_FROM_PAUSE,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 50_000L,
            expiresAtMillis = 900_000_000L
        )
        state = (SubscriptionStateMachine.applyEvent(state, keys, resume) as StateTransitionResult.Applied).newState
        keys.add(resume.idempotencyKey)
        assertEquals(SubscriptionStatus.ACTIVE, state.status)
        assertTrue(state.hasProAccess(nowMillis = 55_000L))

        // 3. Monotonic clock rejects older out-of-order event (occurredAtMillis < 50_000L)
        val stalePastDue = BillingEvent(
            idempotencyKey = "evt-stale-5",
            type = BillingEventType.ENTERED_PAST_DUE,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 25_000L
        )
        val staleResult = SubscriptionStateMachine.applyEvent(state, keys, stalePastDue)
        assertTrue(staleResult is StateTransitionResult.StaleIgnored)
        assertEquals(SubscriptionStatus.ACTIVE, state.status)

        // 4. 72-hour offline grace lock on recurring plans
        val seventyThreeHoursLater = 50_000L + (73L * 60L * 60L * 1000L)
        assertTrue(state.isOfflineGraceExpired(nowMillis = seventyThreeHoursLater))
        assertFalse(state.hasProAccess(nowMillis = seventyThreeHoursLater))

        // All paid tiers are recurring and enforce 72h offline grace; lifetime SKUs are rejected
        assertEquals(
            listOf(SubscriptionTier.PRO_ANNUAL, SubscriptionTier.PRO_MONTHLY, SubscriptionTier.ENTERPRISE_MONTHLY),
            SubscriptionTier.paidTiers
        )
        assertNull(SubscriptionTier.fromProductId("pulsenet_lifetime_pass"))
        assertNull(SubscriptionTier.fromProductId("pulsenet_pro_lifetime"))
        val monthlyState = EntitlementState(
            tier = SubscriptionTier.PRO_MONTHLY,
            status = SubscriptionStatus.ACTIVE,
            source = EntitlementSource.GOOGLE_PLAY,
            lastVerifiedAtMillis = 50_000L
        )
        assertTrue(monthlyState.isOfflineGraceExpired(nowMillis = seventyThreeHoursLater))
        assertFalse(monthlyState.hasProAccess(nowMillis = seventyThreeHoursLater))

        // 5. Immediate REVOKED_REFUND override works even if timestamp is older
        val refund = BillingEvent(
            idempotencyKey = "evt-refund-6",
            type = BillingEventType.REVOKED_REFUND,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 49_000L,
            note = "Play Store refund processed"
        )
        val revoked = SubscriptionStateMachine.applyEvent(state, keys, refund) as StateTransitionResult.Applied
        assertEquals(SubscriptionStatus.REVOKED, revoked.newState.status)
        assertFalse(revoked.newState.hasProAccess(nowMillis = 55_000L))
    }

    @Test
    fun doubleSubscriptionGuard_andExpirationSweeper_behaveDeterministically() {
        val activeMonthly = EntitlementState(
            tier = SubscriptionTier.PRO_MONTHLY,
            status = SubscriptionStatus.ACTIVE,
            source = EntitlementSource.GOOGLE_PLAY,
            lastVerifiedAtMillis = 10_000L
        )
        // Same tier blocked
        assertTrue(
            SubscriptionStateMachine.checkDoubleSubscription(activeMonthly, SubscriptionTier.PRO_MONTHLY, 15_000L)
                is DoubleSubscriptionCheckResult.Blocked
        )
        // Upgrade Monthly -> Annual allowed
        assertTrue(
            SubscriptionStateMachine.checkDoubleSubscription(activeMonthly, SubscriptionTier.PRO_ANNUAL, 15_000L)
                is DoubleSubscriptionCheckResult.Allowed
        )
        // Active Pro Annual blocks duplicate Pro Annual purchase
        val activeAnnual = EntitlementState(
            tier = SubscriptionTier.PRO_ANNUAL,
            status = SubscriptionStatus.ACTIVE,
            source = EntitlementSource.GOOGLE_PLAY,
            lastVerifiedAtMillis = 10_000L
        )
        assertTrue(
            SubscriptionStateMachine.checkDoubleSubscription(activeAnnual, SubscriptionTier.PRO_ANNUAL, 15_000L)
                is DoubleSubscriptionCheckResult.Blocked
        )

        // Expiration Sweeper reconciles expired TRIALING window
        val expiredTrial = EntitlementState(
            tier = SubscriptionTier.PRO_ANNUAL,
            status = SubscriptionStatus.TRIALING,
            source = EntitlementSource.GOOGLE_PLAY,
            expiresAtMillis = 50_000L,
            lastUpdatedMillis = 10_000L
        )
        assertNull(SubscriptionStateMachine.evaluateExpirationSweep(expiredTrial, nowMillis = 49_999L))
        val sweepEvent = SubscriptionStateMachine.evaluateExpirationSweep(expiredTrial, nowMillis = 50_001L)
        assertNotNull(sweepEvent)
        assertEquals(BillingEventType.EXPIRED, sweepEvent!!.type)
        assertEquals(EntitlementSource.EXPIRATION_SWEEPER, sweepEvent.source)
    }

    @Test
    fun minorUnitMoney_andBigDecimalTaxProration_avoidFloatingPointDrift() {
        // USD 2-decimal from Play micros ($29.99 = 29_990_000 micros)
        val usd = MoneyMinorUnits.fromMicros(29_990_000L, "usd")
        assertEquals(2999L, usd.amountMinor)
        assertEquals("USD", usd.normalizedCurrency)
        assertEquals(2, usd.fractionDigits)

        // JPY 0-decimal from Play micros (¥4500 = 4_500_000_000 micros)
        val jpy = MoneyMinorUnits.fromMicros(4_500_000_000L, "JPY")
        assertEquals(4500L, jpy.amountMinor)
        assertEquals(0, jpy.fractionDigits)

        // Exact 18% GST on INR 2999.00 (299900 paise -> 53982 paise tax -> 353882 paise total)
        val inr = MoneyMinorUnits(299_900L, "INR")
        val gst = BillingFinancialMath.calculateTax(inr, taxRateBasisPoints = 1800)
        assertEquals(53_982L, gst.taxAmount.amountMinor)
        assertEquals(353_882L, gst.total.amountMinor)

        // Mid-cycle upgrade proration: 15 of 30 days remaining on $3.99 Monthly -> $29.99 Annual
        // 399 * 15 / 30 = 199.5 -> HALF_EVEN rounds to 200 cents ($2.00) credit -> $27.99 net due
        val quote = BillingFinancialMath.calculateUpgradeProration(
            fromTier = SubscriptionTier.PRO_MONTHLY,
            toTier = SubscriptionTier.PRO_ANNUAL,
            remainingDays = 15,
            totalPeriodDays = 30
        )
        assertEquals(200L, quote.unusedCredit.amountMinor)
        assertEquals(2799L, quote.netDueNow.amountMinor)
    }

    @Test
    fun piiRedactor_andRoomV5AuditLedger_persistImmutableRedactedEntries_andClawback() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val ds = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(context.cacheDir, "test_guard_sub_${UUID.randomUUID()}.preferences_pb") }
        )
        var clawbackTriggeredCount = 0
        val repo = SubscriptionRepository(
            dataStore = ds,
            billingAuditDao = db.billingAuditLedgerDao(),
            onProAccessLost = { clawbackTriggeredCount++ }
        )

        val sensitiveRaw = "User alice.smith@company.com from 203.0.113.42 purchaseToken=secretPlayToken12345"
        val redacted = PiiRedactor.redactText(sensitiveRaw)
        assertFalse(redacted.contains("alice.smith@company.com"))
        assertFalse(redacted.contains("203.0.113.42"))
        assertFalse(redacted.contains("secretPlayToken12345"))
        assertTrue(redacted.contains("a***@company.com"))
        assertTrue(redacted.contains("203.0.*.*"))
        assertTrue(redacted.contains("tok_"))

        // Apply activation with sensitive token/note -> ledger must redact before persisting
        val evt = BillingEvent(
            idempotencyKey = "play:evt-1",
            type = BillingEventType.PURCHASE_ACTIVATED,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 100_000L,
            expiresAtMillis = 200_000L,
            purchaseToken = "raw_google_play_token_999",
            amountMinor = 2999L,
            currencyCode = "USD",
            note = "Receipt for bob@example.com at 10.20.30.40"
        )
        assertTrue(repo.applyBillingEvent(evt) is StateTransitionResult.Applied)
        // Duplicate replay logs DUPLICATE_IGNORED
        assertTrue(repo.applyBillingEvent(evt) is StateTransitionResult.DuplicateIgnored)
        // Stale older event logs STALE_REJECTED
        val staleEvt = BillingEvent(
            idempotencyKey = "play:evt-stale",
            type = BillingEventType.ENTERED_PAST_DUE,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 50_000L
        )
        assertTrue(repo.applyBillingEvent(staleEvt) is StateTransitionResult.StaleIgnored)
        // Refund revocation logs APPLIED -> REVOKED and fires background clawback
        val revokeEvt = BillingEvent(
            idempotencyKey = "play:evt-revoke",
            type = BillingEventType.REVOKED_REFUND,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 110_000L
        )
        assertTrue(repo.applyBillingEvent(revokeEvt) is StateTransitionResult.Applied)
        assertEquals(1, clawbackTriggeredCount)

        val entries = db.billingAuditLedgerDao().getRecent(limit = 20)
        assertEquals(4, entries.size)
        val verdicts = entries.map { it.verdict }.toSet()
        assertTrue(AuditVerdict.APPLIED.name in verdicts)
        assertTrue(AuditVerdict.DUPLICATE_IGNORED.name in verdicts)
        assertTrue(AuditVerdict.STALE_REJECTED.name in verdicts)

        val activationRow = entries.first { it.idempotencyKey == "play:evt-1" && it.verdict == AuditVerdict.APPLIED.name }
        assertFalse(activationRow.redactedNote.contains("bob@example.com"))
        assertFalse(activationRow.redactedNote.contains("10.20.30.40"))
        assertTrue(activationRow.redactedTokenHash.startsWith("tok_"))
        assertNotEquals("raw_google_play_token_999", activationRow.redactedTokenHash)

        db.close()
    }

    @Test
    fun quotaRepository_enforcesDailyBackgroundCap_andRollingHourlyExportLimit() = runTest {
        val ds = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(context.cacheDir, "test_quota_${UUID.randomUUID()}.preferences_pb") }
        )
        val repo = GuardrailQuotaRepository(
            dataStore = ds,
            dailyBackgroundRunCap = 3,
            hourlyExportLimit = 2
        )

        val day1 = 1_764_806_400_000L // UTC day 1
        assertTrue(repo.tryConsumeDailyBackgroundRun(day1) is com.example.domain.subscription.QuotaDecision.Allowed)
        assertTrue(repo.tryConsumeDailyBackgroundRun(day1 + 1_000L) is com.example.domain.subscription.QuotaDecision.Allowed)
        assertTrue(repo.tryConsumeDailyBackgroundRun(day1 + 2_000L) is com.example.domain.subscription.QuotaDecision.Allowed)
        val blocked4th = repo.tryConsumeDailyBackgroundRun(day1 + 3_000L)
        assertTrue(blocked4th is com.example.domain.subscription.QuotaDecision.Blocked)

        // Next UTC day resets daily run cap
        val day2 = day1 + (24L * 60L * 60L * 1000L)
        assertTrue(repo.tryConsumeDailyBackgroundRun(day2) is com.example.domain.subscription.QuotaDecision.Allowed)

        // Rolling hourly export rate limiter: allow 2, block 3rd within hour, allow after 61m
        assertTrue(repo.tryConsumeExportQuota(day1) is com.example.domain.subscription.QuotaDecision.Allowed)
        assertTrue(repo.tryConsumeExportQuota(day1 + 60_000L) is com.example.domain.subscription.QuotaDecision.Allowed)
        val blockedExport = repo.tryConsumeExportQuota(day1 + 120_000L)
        assertTrue(blockedExport is com.example.domain.subscription.QuotaDecision.Blocked)
        assertTrue((blockedExport as com.example.domain.subscription.QuotaDecision.Blocked).retryAfterSeconds > 0)

        val afterOneHour = day1 + (61L * 60L * 1000L)
        assertTrue(repo.tryConsumeExportQuota(afterOneHour) is com.example.domain.subscription.QuotaDecision.Allowed)
    }

    @Test
    fun telemetryIntegritySigner_signsAndDetectsTampering_andEmbedsSealInPdf() {
        val signer = TelemetryIntegritySigner.forEphemeralKey(ByteArray(32) { idx -> (idx + 7).toByte() })
        val records = listOf(
            sampleRecord(timestampMillis = 1_700_000_000_000L, downloadMbps = 180.0),
            sampleRecord(timestampMillis = 1_700_000_060_000L, downloadMbps = 55.0)
        )
        val sla = IspSlaAnalyzer.evaluate(records, promisedDownloadMbps = 100.0, thresholdPercent = 70)
        val digest = signer.signSlaReport(records, sla, signedAtUtcMillis = 1_700_000_120_000L)

        assertTrue(signer.verifySlaReport(records, sla, digest))

        // Tampering with even 1 Mbps invalidates signature immediately
        val tamperedRecords = listOf(
            records[0].copy(downloadMbps = 181.0),
            records[1]
        )
        assertFalse(signer.verifySlaReport(tamperedRecords, sla, digest))

        // Exported PDF embeds cryptographic seal text (verified on fallback PDF 1.4 or native stream)
        val pdfFile = IspEvidencePdfExporter.writeHistoryEvidencePdfFile(
            context = context,
            records = records,
            slaReport = sla,
            signer = signer
        )
        assertTrue(pdfFile.exists())
        val rawText = pdfFile.readBytes().toString(Charsets.US_ASCII)
        assertTrue(rawText.startsWith("%PDF-"))
        assertTrue(rawText.contains("INTEGRITY SEAL") && rawText.contains("HMAC-SHA256"))
        assertTrue(rawText.contains("PAYLOAD SHA-256"))
        assertTrue(rawText.contains(signer.keyFingerprint()))
    }

    @Test
    fun guardrailStatusPanel_rendersInPaywallAndSettings_andTriggersActions() {
        var sweepClicked = false
        var staleClicked = false
        var dupClicked = false

        val sampleAudit = listOf(
            BillingAuditRecord(
                id = 1L,
                idempotencyKey = "play:test-1",
                correlationId = "corr_12345678",
                eventType = "PURCHASE_ACTIVATED",
                verdict = AuditVerdict.APPLIED,
                fromStatus = "NONE",
                toStatus = "ACTIVE",
                tier = "PRO_ANNUAL",
                planVersion = "plan_v1",
                amountMinor = 2999L,
                taxMinor = 0L,
                currencyCode = "USD",
                source = "LOCAL_PREVIEW",
                redactedTokenHash = "tok_abcdef123456",
                redactedNote = "Verified activation",
                timestampMillis = 1_700_000_000_000L
            )
        )
        val health = GuardrailHealthSnapshot(
            dailyBackgroundRunsUsed = 12,
            dailyBackgroundRunsLimit = 96,
            exportsUsedLastHour = 2,
            exportsLimitPerHour = 10,
            totalAuditEntries = 1,
            signingKeyFingerprint = "a1b2c3d4e5f6"
        )

        composeRule.setContent {
            PulseNetTheme {
                SubscriptionPaywallScreen(
                    uiState = SubscriptionUiState(
                        entitlement = EntitlementState(
                            tier = SubscriptionTier.PRO_ANNUAL,
                            status = SubscriptionStatus.ACTIVE,
                            source = EntitlementSource.LOCAL_PREVIEW,
                            lastVerifiedAtMillis = System.currentTimeMillis()
                        ),
                        guardrailHealth = health,
                        auditLedger = sampleAudit
                    ),
                    snackbarHostState = SnackbarHostState(),
                    onBack = {},
                    onSelectTier = {},
                    onSubscribeClick = {},
                    onRestoreClick = {},
                    onActivateLocalPreviewTier = {},
                    onSimulateLocalStatus = {},
                    onClearStatusMessage = {},
                    onRunSweeperNow = { sweepClicked = true },
                    onTestStaleEvent = { staleClicked = true },
                    onTestDuplicateReplay = { dupClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("guardrail_status_panel").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guardrail_tile_lifecycle").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guardrail_tile_offline_grace").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guardrail_tile_daily_quota").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guardrail_tile_export_quota").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guardrail_run_sweeper_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("guardrail_test_stale_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("guardrail_test_duplicate_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("audit_ledger_row_applied").performScrollTo().assertIsDisplayed()

        assertTrue(sweepClicked)
        assertTrue(staleClicked)
        assertTrue(dupClicked)
    }

    @Test
    fun settingsScreen_rendersGuardrailStatusPanel() {
        composeRule.setContent {
            PulseNetTheme {
                SettingsScreen(
                    settings = UserSettings(),
                    verificationState = VerificationBannerState.Idle,
                    entitlement = EntitlementState(
                        tier = SubscriptionTier.PRO_MONTHLY,
                        status = SubscriptionStatus.TRIALING,
                        source = EntitlementSource.LOCAL_PREVIEW,
                        expiresAtMillis = System.currentTimeMillis() + 86_400_000L,
                        lastVerifiedAtMillis = System.currentTimeMillis()
                    ),
                    guardrailHealth = GuardrailHealthSnapshot(
                        dailyBackgroundRunsUsed = 4,
                        exportsUsedLastHour = 1,
                        signingKeyFingerprint = "998877665544"
                    ),
                    onSetBackendMode = {},
                    onSetCustomUrl = {},
                    onVerifyCustomServer = {},
                    onSetParallelStreams = {},
                    onSetTestDuration = {},
                    onSetSpeedUnit = {},
                    onSetMonitorIntervalHours = {},
                    onSetWifiOnlyBackground = {},
                    onSetNotifyOnSlowSpeed = {}
                )
            }
        }

        composeRule.onNodeWithTag("guardrail_status_panel").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guardrail_security_strip").performScrollTo().assertIsDisplayed()
    }
}
