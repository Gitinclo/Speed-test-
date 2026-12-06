package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.integrations.IntegrationsRepository
import com.example.data.local.PulseNetDatabase
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.integrations.DataResidencyRegion
import com.example.domain.integrations.IntegrationActionResult
import com.example.domain.integrations.IntegrationAuditVerdict
import com.example.domain.integrations.IntegrationPlanTier
import com.example.domain.integrations.IntegrationScope
import com.example.domain.integrations.IntegrationSecurityCodec
import com.example.domain.integrations.MonthlyMeteredUsage
import com.example.domain.integrations.WebhookEventType
import com.example.domain.security.TelemetryIntegritySigner
import com.example.domain.subscription.SubscriptionTier
import com.example.ui.screens.IntegrationsConsoleScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.IntegrationsTab
import com.example.ui.viewmodel.IntegrationsUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class PulseNetIntegrationsSecurityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun buildSigner(): TelemetryIntegritySigner =
        TelemetryIntegritySigner(keyBytesProvider = { ByteArray(32) { idx -> (idx * 7 + 3).toByte() } })

    @Test
    fun webhookSigning_verifiesHmac_andRejectsTamperingStaleTimestampsAndReplays() {
        val secret = IntegrationSecurityCodec.generateWebhookSigningSecret()
        val now = 1_765_000_000_000L
        val payload = """{"event":"speedtest.completed","downloadMbps":250.5}"""

        val env = IntegrationSecurityCodec.signWebhookPayload(
            deliveryId = "dlv_001",
            idempotencyKey = "idem_unique_1",
            tenantId = "tenant_abc",
            eventType = WebhookEventType.SPEEDTEST_COMPLETED,
            payloadJson = payload,
            signingSecret = secret,
            timestampMillis = now
        )

        // Valid within 5-minute replay window
        val ok = IntegrationSecurityCodec.verifyWebhookSignature(
            signatureHeader = env.signatureHeader,
            idempotencyKey = env.idempotencyKey,
            tenantId = env.tenantId,
            eventType = env.eventType,
            payloadJson = payload,
            signingSecret = secret,
            nowMillis = now + 30_000L
        )
        assertTrue(ok.valid)

        // Tampered payload rejected
        val tampered = IntegrationSecurityCodec.verifyWebhookSignature(
            signatureHeader = env.signatureHeader,
            idempotencyKey = env.idempotencyKey,
            tenantId = env.tenantId,
            eventType = env.eventType,
            payloadJson = payload.replace("250.5", "999.9"),
            signingSecret = secret,
            nowMillis = now + 30_000L
        )
        assertFalse(tampered.valid)

        // Stale timestamp (> 5 min) rejected
        val stale = IntegrationSecurityCodec.verifyWebhookSignature(
            signatureHeader = env.signatureHeader,
            idempotencyKey = env.idempotencyKey,
            tenantId = env.tenantId,
            eventType = env.eventType,
            payloadJson = payload,
            signingSecret = secret,
            nowMillis = now + IntegrationSecurityCodec.REPLAY_WINDOW_MILLIS + 1_000L
        )
        assertFalse(stale.valid)

        // Duplicate idempotency key replay rejected
        val replay = IntegrationSecurityCodec.verifyWebhookSignature(
            signatureHeader = env.signatureHeader,
            idempotencyKey = env.idempotencyKey,
            tenantId = env.tenantId,
            eventType = env.eventType,
            payloadJson = payload,
            signingSecret = secret,
            seenIdempotencyKeys = setOf(env.idempotencyKey),
            nowMillis = now + 30_000L
        )
        assertFalse(replay.valid)
    }

    @Test
    fun repository_enforcesTierGates_encryptedVault_scopedKeys_metering_andAuditHashChain() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val subDs = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(context.cacheDir, "sub_int_${UUID.randomUUID()}.preferences_pb") }
            )
            val intDs = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(context.cacheDir, "int_vault_${UUID.randomUUID()}.preferences_pb") }
            )
            val subRepo = SubscriptionRepository(subDs, db.billingAuditLedgerDao())
            val repo = IntegrationsRepository(
                dataStore = intDs,
                auditLedgerDao = db.integrationAuditLedgerDao(),
                subscriptionRepository = subRepo,
                integritySigner = buildSigner()
            )

            // 1. Starter blocks non-HTTPS & private metadata URLs
            assertTrue(
                repo.createWebhook("Bad HTTP", "http://hooks.example.com/a", setOf(WebhookEventType.SPEEDTEST_COMPLETED))
                    is IntegrationActionResult.Blocked
            )
            assertTrue(
                repo.createWebhook("SSRF Meta", "https://169.254.169.254/latest", setOf(WebhookEventType.SPEEDTEST_COMPLETED))
                    is IntegrationActionResult.Blocked
            )

            // 2. Starter creates 1 encrypted webhook; 2nd webhook is tier-gated
            val wh1 = repo.createWebhook("Primary Ops", "https://hooks.example.com/pulsenet", setOf(WebhookEventType.SPEEDTEST_COMPLETED))
            assertTrue(wh1 is IntegrationActionResult.Success)
            val createdWh = (wh1 as IntegrationActionResult.Success).data
            assertTrue(createdWh.plainSigningSecret.startsWith("whsec_"))
            // Stored envelope must NOT contain plaintext signing secret
            assertFalse(createdWh.record.encryptedSecretEnvelope.ciphertextBase64.contains(createdWh.plainSigningSecret))

            val wh2Blocked = repo.createWebhook("Second Hook", "https://hooks.example.com/second", setOf(WebhookEventType.SLA_BREACH_DETECTED))
            assertTrue(wh2Blocked is IntegrationActionResult.Blocked)
            assertEquals(IntegrationAuditVerdict.QUOTA_BLOCKED, (wh2Blocked as IntegrationActionResult.Blocked).verdict)

            // 3. Signed test webhook decrypts vault secret, verifies HMAC, increments monthly meter, and blocks replay
            val testRes = repo.sendSignedTestWebhook(createdWh.record.webhookId, dispatchOverNetwork = false)
            assertTrue(testRes is IntegrationActionResult.Success)
            val delivery = (testRes as IntegrationActionResult.Success).data
            assertTrue(delivery.signatureVerified)
            assertEquals(1, repo.getCurrentMonthlyUsage().webhookDeliveries)

            val replayCheck = repo.verifyReplayRejection(delivery.envelope!!, createdWh.record.webhookId)
            assertFalse(replayCheck.valid)

            // 4. Scoped API key: Starter blocks write scope, allows read scope, stores hash only, enforces revocation
            val writeDenied = repo.issueScopedApiKey("Writer", setOf(IntegrationScope.TELEMETRY_WRITE), ttlHours = 12)
            assertTrue(writeDenied is IntegrationActionResult.Blocked)

            val readIssued = repo.issueScopedApiKey("Reader", setOf(IntegrationScope.TELEMETRY_READ), ttlHours = 720)
            assertTrue(readIssued is IntegrationActionResult.Success)
            val keyBundle = (readIssued as IntegrationActionResult.Success).data
            // TTL must be clamped to Starter's 24h cap
            assertEquals(24L * 60L * 60L * 1000L, keyBundle.record.expiresAtMillis - keyBundle.record.createdAtMillis)
            assertTrue(
                repo.authorizeScopedApiKey(keyBundle.plainSecretKey, IntegrationScope.TELEMETRY_READ)
                    is IntegrationActionResult.Success
            )
            assertTrue(
                repo.authorizeScopedApiKey(keyBundle.plainSecretKey, IntegrationScope.AUDIT_READ)
                    is IntegrationActionResult.Blocked
            )
            assertTrue(
                repo.authorizeScopedApiKey(keyBundle.plainSecretKey, IntegrationScope.TELEMETRY_READ, expectedTenantId = "tenant_other")
                    is IntegrationActionResult.Blocked
            )

            repo.revokeApiKey(keyBundle.record.keyId)
            assertTrue(
                repo.authorizeScopedApiKey(keyBundle.plainSecretKey, IntegrationScope.TELEMETRY_READ)
                    is IntegrationActionResult.Blocked
            )

            // 5. Enterprise tier unlocks CMEK & custom data residency + overage continuation
            val cmekBlockedOnStarter = repo.updateComplianceSettings(
                region = DataResidencyRegion.EUROPE_WEST1,
                cmekKeyId = "projects/acme/locations/europe-west1/keyRings/main/cryptoKeys/k1",
                overageOptInEnabled = true
            )
            assertTrue(cmekBlockedOnStarter is IntegrationActionResult.Blocked)

            subRepo.activateLocalPreview(SubscriptionTier.ENTERPRISE_MONTHLY)
            assertEquals(IntegrationPlanTier.ENTERPRISE, repo.currentPlanTier())
            val cmekAllowed = repo.updateComplianceSettings(
                region = DataResidencyRegion.EUROPE_WEST1,
                cmekKeyId = "projects/acme/locations/europe-west1/keyRings/main/cryptoKeys/k1",
                overageOptInEnabled = true
            )
            assertTrue(cmekAllowed is IntegrationActionResult.Success)

            // 6. Verify unbroken SHA-256 hash chain across all recorded audit entries
            val auditEntries = repo.auditLedger.first()
            assertTrue(auditEntries.size >= 6)
            assertTrue(repo.verifyAuditChainIntegrity())
        } finally {
            db.close()
        }
    }

    @Test
    fun monthlyMeteredUsage_calculatesExactMinorUnitOverage() {
        val usage = MonthlyMeteredUsage(
            monthKey = "2026-12",
            planTier = IntegrationPlanTier.PRO,
            webhookDeliveries = 10_250,
            overageOptInEnabled = true
        )
        assertTrue(usage.isQuotaExceeded)
        assertEquals(250, usage.overageEvents)
        // 250 overage events = 3 blocks of 100 * 15 cents = 45 cents ($0.45)
        assertEquals(45L, usage.estimatedOverageCost.amountMinor)
    }

    @Test
    fun integrationsConsoleScreen_rendersAllTabsAndPrimaryActions() {
        var activeTab = IntegrationsTab.OVERVIEW

        composeRule.setContent {
            PulseNetTheme {
                IntegrationsConsoleScreen(
                    uiState = IntegrationsUiState(
                        tenantId = "tenant_test123",
                        selectedTab = activeTab,
                        planTier = IntegrationPlanTier.PRO
                    ),
                    onBack = {},
                    onOpenPaywall = {},
                    onSelectTab = { activeTab = it },
                    onCreateWebhook = { _, _, _, _ -> },
                    onToggleWebhook = { _, _ -> },
                    onDeleteWebhook = {},
                    onSendSignedTestWebhook = { _, _ -> },
                    onTestReplayDefense = {},
                    onIssueScopedApiKey = { _, _, _ -> },
                    onRevokeApiKey = {},
                    onUpdateComplianceSettings = { _, _, _ -> },
                    onSetAuditFilter = {},
                    onDismissOneTimeSecret = {},
                    onClearBanner = {}
                )
            }
        }

        composeRule.onNodeWithTag("integrations_console_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("integrations_chain_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("integrations_quota_card").assertIsDisplayed()
        composeRule.onNodeWithTag("integrations_tab_webhooks").performClick()
        assertEquals(IntegrationsTab.WEBHOOKS, activeTab)
    }
}
