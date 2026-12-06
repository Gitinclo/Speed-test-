package com.example

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.IspEvidencePdfExporter
import com.example.data.local.SettingsRepository
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.TestMode
import com.example.domain.subscription.BillingEvent
import com.example.domain.subscription.BillingEventType
import com.example.domain.subscription.EntitlementSource
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.IspSlaAnalyzer
import com.example.domain.subscription.ProFeature
import com.example.domain.subscription.StateTransitionResult
import com.example.domain.subscription.SubscriptionStateMachine
import com.example.domain.subscription.SubscriptionStatus
import com.example.domain.subscription.SubscriptionTier
import com.example.domain.subscription.TimeOfDayWindow
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.SubscriptionPaywallScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.DiagnosticsUiState
import com.example.ui.viewmodel.SubscriptionUiState
import kotlinx.coroutines.test.runTest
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
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class PulseNetSubscriptionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun sampleRecord(
        id: Long = 1L,
        timestampMillis: Long = 1_700_000_000_000L,
        downloadMbps: Double = 180.0,
        uploadMbps: Double = 90.0,
        pingMs: Double = 14.0
    ) = SpeedTestRecord(
        id = id,
        timestampMillis = timestampMillis,
        networkType = "WIFI",
        wifiSsid = "PulseFiber-5G",
        ispName = "HyperFiber ISP",
        serverHost = "speed.cloudflare.com",
        edgeColo = "SIN",
        pingMs = pingMs,
        jitterMs = 2.1,
        loadedDownloadPingMs = 24.0,
        loadedUploadPingMs = 28.0,
        bufferbloatGrade = BufferbloatGrade.A,
        downloadMbps = downloadMbps,
        uploadMbps = uploadMbps,
        bytesTransferred = 42_000_000L,
        parallelStreams = 6,
        durationSeconds = 12,
        isBackgroundCheck = false,
        mosScore = 4.35
    )

    @Test
    fun subscriptionStateMachine_enforcesValidTransitions_andIdempotency() {
        val keys = mutableSetOf<String>()
        var state = EntitlementState()
        assertFalse(state.hasProAccess())

        // Invalid: FREE -> GRACE_PERIOD must be rejected
        val invalidJump = SubscriptionStateMachine.applyEvent(
            currentState = state,
            processedIdempotencyKeys = keys,
            event = BillingEvent(
                idempotencyKey = "evt-invalid-1",
                type = BillingEventType.ENTERED_GRACE_PERIOD,
                tier = SubscriptionTier.PRO_ANNUAL,
                source = EntitlementSource.GOOGLE_PLAY
            )
        )
        assertTrue(invalidJump is StateTransitionResult.InvalidTransition)

        // Valid: FREE -> ACTIVE (Pro Annual)
        val activateEvent = BillingEvent(
            idempotencyKey = "evt-activate-1",
            type = BillingEventType.PURCHASE_ACTIVATED,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 1_000L,
            expiresAtMillis = 10_000L
        )
        val activated = SubscriptionStateMachine.applyEvent(state, keys, activateEvent)
        assertTrue(activated is StateTransitionResult.Applied)
        state = (activated as StateTransitionResult.Applied).newState
        keys.add(activateEvent.idempotencyKey)
        assertTrue(state.hasProAccess(nowMillis = 2_000L))
        assertTrue(state.canUse(ProFeature.SCHEDULED_MONITORING, nowMillis = 2_000L))

        // Duplicate idempotency key must be ignored without changing state
        val duplicate = SubscriptionStateMachine.applyEvent(state, keys, activateEvent)
        assertTrue(duplicate is StateTransitionResult.DuplicateIgnored)

        // Valid: ACTIVE -> GRACE_PERIOD (Pro access retained during billing retry)
        val graceEvent = BillingEvent(
            idempotencyKey = "evt-grace-2",
            type = BillingEventType.ENTERED_GRACE_PERIOD,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 3_000L,
            expiresAtMillis = 10_000L
        )
        val graceRes = SubscriptionStateMachine.applyEvent(state, keys, graceEvent)
        assertTrue(graceRes is StateTransitionResult.Applied)
        state = (graceRes as StateTransitionResult.Applied).newState
        keys.add(graceEvent.idempotencyKey)
        assertTrue(state.hasProAccess(nowMillis = 4_000L))
        assertTrue(state.needsBillingAttention)

        // Valid: GRACE_PERIOD -> PAST_DUE (Pro access revoked)
        val pastDueEvent = BillingEvent(
            idempotencyKey = "evt-pastdue-3",
            type = BillingEventType.ENTERED_PAST_DUE,
            tier = SubscriptionTier.PRO_ANNUAL,
            source = EntitlementSource.GOOGLE_PLAY,
            occurredAtMillis = 5_000L
        )
        val pastDueRes = SubscriptionStateMachine.applyEvent(state, keys, pastDueEvent)
        assertTrue(pastDueRes is StateTransitionResult.Applied)
        state = (pastDueRes as StateTransitionResult.Applied).newState
        keys.add(pastDueEvent.idempotencyKey)
        assertFalse(state.hasProAccess(nowMillis = 6_000L))

        // Valid: CANCELED retains access until expiresAtMillis, then revokes
        val reactivate = SubscriptionStateMachine.applyEvent(
            state,
            keys,
            BillingEvent(
                idempotencyKey = "evt-renew-4",
                type = BillingEventType.RENEWED,
                tier = SubscriptionTier.PRO_MONTHLY,
                source = EntitlementSource.GOOGLE_PLAY,
                occurredAtMillis = 7_000L,
                expiresAtMillis = 20_000L
            )
        ) as StateTransitionResult.Applied
        state = reactivate.newState
        keys.add("evt-renew-4")

        val canceled = SubscriptionStateMachine.applyEvent(
            state,
            keys,
            BillingEvent(
                idempotencyKey = "evt-cancel-5",
                type = BillingEventType.CANCELED_END_OF_PERIOD,
                tier = SubscriptionTier.PRO_MONTHLY,
                source = EntitlementSource.GOOGLE_PLAY,
                occurredAtMillis = 8_000L,
                expiresAtMillis = 20_000L
            )
        ) as StateTransitionResult.Applied
        assertTrue(canceled.newState.hasProAccess(nowMillis = 15_000L))
        assertFalse(canceled.newState.hasProAccess(nowMillis = 25_000L))

        // Lifetime Pass is permanently removed and lifetime SKUs are always rejected
        assertTrue(SubscriptionTier.entries.none { it.name.contains("LIFETIME", ignoreCase = true) })
        assertNull(SubscriptionTier.fromProductId("pulsenet_lifetime_pass"))
        assertNull(SubscriptionTier.fromProductId("pulsenet_pro_lifetime"))
    }

    @Test
    fun subscriptionRepository_persistsLocalPreviewTiers_deduplicatesEvents_andResetsLegacyLifetime() = runTest {
        val ds = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(context.cacheDir, "test_sub_${UUID.randomUUID()}.preferences_pb") }
        )
        val repo = SubscriptionRepository(ds)

        assertFalse(repo.getCurrentEntitlement().hasProAccess())

        val annualRes = repo.activateLocalPreview(SubscriptionTier.PRO_ANNUAL)
        assertTrue(annualRes is StateTransitionResult.Applied)
        val afterAnnual = repo.getCurrentEntitlement()
        assertEquals(SubscriptionTier.PRO_ANNUAL, afterAnnual.tier)
        assertEquals(SubscriptionStatus.ACTIVE, afterAnnual.status)
        assertEquals(EntitlementSource.LOCAL_PREVIEW, afterAnnual.source)
        assertTrue(afterAnnual.hasProAccess())

        val monthlyRes = repo.activateLocalPreview(SubscriptionTier.PRO_MONTHLY)
        assertTrue(monthlyRes is StateTransitionResult.Applied)
        assertEquals(SubscriptionTier.PRO_MONTHLY, repo.getCurrentEntitlement().tier)

        val graceRes = repo.simulateLocalStatus(SubscriptionStatus.GRACE_PERIOD)
        assertTrue(graceRes is StateTransitionResult.Applied)
        assertEquals(SubscriptionStatus.GRACE_PERIOD, repo.getCurrentEntitlement().status)
        assertTrue(repo.getCurrentEntitlement().hasProAccess())

        val duplicateEvt = BillingEvent(
            idempotencyKey = "play:token-xyz:1",
            type = BillingEventType.PURCHASE_ACTIVATED,
            tier = SubscriptionTier.PRO_MONTHLY,
            source = EntitlementSource.GOOGLE_PLAY
        )
        assertTrue(repo.applyBillingEvent(duplicateEvt) is StateTransitionResult.Applied)
        assertTrue(repo.applyBillingEvent(duplicateEvt) is StateTransitionResult.DuplicateIgnored)

        // Legacy persisted LIFETIME_PASS entitlement must fail closed and reset to FREE
        ds.edit { prefs ->
            prefs[stringPreferencesKey("sub_tier")] = "LIFETIME_PASS"
            prefs[stringPreferencesKey("sub_status")] = "ACTIVE"
            prefs[stringPreferencesKey("sub_source")] = "GOOGLE_PLAY"
        }
        val legacyReset = repo.getCurrentEntitlement()
        assertEquals(SubscriptionTier.FREE, legacyReset.tier)
        assertEquals(SubscriptionStatus.FREE, legacyReset.status)
        assertEquals(EntitlementSource.NONE, legacyReset.source)
        assertFalse(legacyReset.hasProAccess())

        repo.resetToFree()
        assertEquals(SubscriptionTier.FREE, repo.getCurrentEntitlement().tier)
        assertFalse(repo.getCurrentEntitlement().hasProAccess())
    }

    @Test
    fun ispSlaAnalyzer_calculatesCompliance_breaches_andTimeOfDayBuckets() {
        val tz = TimeZone.getTimeZone("UTC")
        fun utcAtHour(hour: Int): Long = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 4, hour, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val records = listOf(
            sampleRecord(id = 1, timestampMillis = utcAtHour(2), downloadMbps = 110.0),   // Overnight PASS
            sampleRecord(id = 2, timestampMillis = utcAtHour(9), downloadMbps = 95.0),    // Morning PASS
            sampleRecord(id = 3, timestampMillis = utcAtHour(14), downloadMbps = 82.0),   // Afternoon PASS
            sampleRecord(id = 4, timestampMillis = utcAtHour(20), downloadMbps = 42.0)    // Evening Peak BREACH (< 70 Mbps)
        )

        val report = IspSlaAnalyzer.evaluate(
            records = records,
            promisedDownloadMbps = 100.0,
            thresholdPercent = 70,
            timeZone = tz
        )
        assertEquals(70.0, report.thresholdMbps, 0.01)
        assertEquals(4, report.totalTests)
        assertEquals(3, report.passingTests)
        assertEquals(1, report.breachCount)
        assertEquals(75.0, report.compliancePercent, 0.01)
        assertEquals(42.0, report.worstBreachRecord?.downloadMbps ?: 0.0, 0.01)

        val evening = report.timeOfDayBreakdown.first { it.window == TimeOfDayWindow.EVENING_PEAK }
        assertEquals(1, evening.sampleCount)
        assertEquals(1, evening.breachCount)
        assertEquals(42.0, evening.avgDownloadMbps, 0.01)
    }

    @Test
    fun ispEvidencePdfExporter_generatesValidPdfHeaderBytes() {
        val records = listOf(
            sampleRecord(id = 1, downloadMbps = 145.0, uploadMbps = 65.0),
            sampleRecord(id = 2, downloadMbps = 48.0, uploadMbps = 22.0)
        )
        val sla = IspSlaAnalyzer.evaluate(records, promisedDownloadMbps = 100.0, thresholdPercent = 70)

        val singlePdf = IspEvidencePdfExporter.writeSingleRunPdfFile(
            context = context,
            record = records.first(),
            serverRegion = ServerRegion.AUTO,
            testMode = TestMode.QUICK,
            promisedDownloadMbps = 100.0,
            slaThresholdPercent = 70
        )
        assertTrue(singlePdf.exists())
        assertTrue(singlePdf.length() > 100)
        val singleHeader = singlePdf.readBytes().take(5).toByteArray().toString(Charsets.US_ASCII)
        assertEquals("%PDF-", singleHeader)

        val historyPdf = IspEvidencePdfExporter.writeHistoryEvidencePdfFile(
            context = context,
            records = records,
            slaReport = sla
        )
        assertTrue(historyPdf.exists())
        assertTrue(historyPdf.length() > 100)
        val historyHeader = historyPdf.readBytes().take(5).toByteArray().toString(Charsets.US_ASCII)
        assertEquals("%PDF-", historyHeader)
    }

    @Test
    fun settingsRepository_persistsMonitoringGuardrails_andMonthlyDataRollover() = runTest {
        val ds = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(context.cacheDir, "test_mon_${UUID.randomUUID()}.preferences_pb") }
        )
        val repo = SettingsRepository(ds)

        repo.setMonitorIntervalMinutes(15)
        repo.setRequireBatteryNotLow(true)
        repo.setRequireChargingForBackground(true)
        repo.setMonthlyBackgroundDataCapMb(1000)
        repo.setIspPromisedDownloadMbps(300.0)
        repo.setSlaAlertThresholdPercent(80)
        repo.recordBackgroundDataUsage(bytesTransferred = 50_000_000L, currentMonthKey = "2026-12")
        repo.recordBackgroundDataUsage(bytesTransferred = 25_000_000L, currentMonthKey = "2026-12")

        val s1 = repo.getCurrentSettings()
        assertEquals(15, s1.effectiveMonitorMinutes)
        assertTrue(s1.requireBatteryNotLow)
        assertTrue(s1.requireChargingForBackground)
        assertEquals(1000, s1.monthlyBackgroundDataCapMb)
        assertEquals(75.0, s1.monthlyBackgroundUsedMb, 0.1)
        assertEquals(240.0, s1.effectiveSlaThresholdMbps, 0.1)

        // New calendar month resets monthly counter
        repo.recordBackgroundDataUsage(bytesTransferred = 10_000_000L, currentMonthKey = "2027-01")
        val s2 = repo.getCurrentSettings()
        assertEquals("2027-01", s2.monthlyUsageMonthKey)
        assertEquals(10.0, s2.monthlyBackgroundUsedMb, 0.1)
    }

    @Test
    fun paywallScreen_rendersPlanCards_featureMatrix_andLocalTester() {
        var selectedTier = SubscriptionTier.PRO_ANNUAL
        var activatedPreviewTier: SubscriptionTier? = null

        composeRule.setContent {
            PulseNetTheme {
                SubscriptionPaywallScreen(
                    uiState = SubscriptionUiState(selectedTier = selectedTier),
                    snackbarHostState = SnackbarHostState(),
                    onBack = {},
                    onSelectTier = { selectedTier = it },
                    onSubscribeClick = {},
                    onRestoreClick = {},
                    onActivateLocalPreviewTier = { activatedPreviewTier = it },
                    onSimulateLocalStatus = {},
                    onClearStatusMessage = {}
                )
            }
        }

        composeRule.onNodeWithTag("subscription_paywall_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("plan_card_pro_annual").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("plan_card_pro_monthly").performScrollTo().performClick()
        assertEquals(SubscriptionTier.PRO_MONTHLY, selectedTier)

        composeRule.onNodeWithTag("plan_card_lifetime_pass").assertDoesNotExist()
        composeRule.onNodeWithTag("paywall_feature_matrix").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("local_entitlement_tester_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("local_tier_lifetime_pass").assertDoesNotExist()
        composeRule.onNodeWithTag("local_tier_pro_annual").performScrollTo().performClick()
        assertEquals(SubscriptionTier.PRO_ANNUAL, activatedPreviewTier)
    }

    @Test
    fun diagnosticsScreen_showsProLocksWhenFree_andUnlocksWhenPro() {
        var unlockClicked = false

        composeRule.setContent {
            PulseNetTheme {
                DiagnosticsScreen(
                    uiState = DiagnosticsUiState(),
                    onRunAll = {},
                    onCancelAll = {},
                    onRunLanWan = {},
                    onRunDualStack = {},
                    onRunMultiRegion = {},
                    hasProAccess = false,
                    onUnlockPro = { unlockClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("diag_lan_wan_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diag_dual_stack_pro_lock").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diag_multi_region_pro_lock").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diag_dual_stack_pro_lock_button").performScrollTo().performClick()
        assertTrue(unlockClicked)
    }
}
