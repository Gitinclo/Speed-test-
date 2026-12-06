package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.domain.cloud.CloudSyncPreferences
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.PqcScanTarget
import com.example.domain.diagnostics.QuantumReadinessGrade
import com.example.domain.diagnostics.TlsPqcReadinessEvaluator
import com.example.domain.security.DeviceKeyVault
import com.example.domain.security.DeviceKeyVaultMetadata
import com.example.domain.security.HybridTlsTransportPolicy
import com.example.domain.security.KeyProtectionTier
import com.example.domain.security.KeyWrappingEngine
import com.example.domain.security.PayloadEnvelopeCipher
import com.example.ui.components.CloudControlPlanePanel
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.CloudSyncUiState
import com.example.ui.viewmodel.DiagnosticsUiState
import okhttp3.CipherSuite
import okhttp3.TlsVersion
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.GeneralSecurityException
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PostQuantumEncryptionAndVaultTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun payloadEnvelopeCipher_roundTripAndTamperAndAadMismatchRejection() {
        val masterKey = ByteArray(32) { idx -> (idx * 7 + 13).toByte() }
        val keyId = DeviceKeyVault.computeFingerprint(masterKey)
        val aad = PayloadEnvelopeCipher.buildTelemetryAad(
            keyId = keyId,
            timestampMillis = 1_760_000_000_000L,
            nonce = "nonce-pqc-001",
            method = "POST",
            path = "/v1/sync/telemetry"
        )
        val plaintext = """[{"recordTimestampMillis":1760000000000,"downloadMbps":412.5}]"""

        val envelope = PayloadEnvelopeCipher.encryptJson(
            plaintextJson = plaintext,
            masterDeviceKey = masterKey,
            keyId = keyId,
            aad = aad
        )

        assertEquals(PayloadEnvelopeCipher.ENVELOPE_VERSION, envelope.version)
        assertFalse(envelope.ciphertextBase64.contains("412.5"))

        val decrypted = PayloadEnvelopeCipher.decryptToJson(
            envelope = envelope,
            masterDeviceKey = masterKey,
            keyId = keyId,
            aad = aad
        )
        assertEquals(plaintext, decrypted)

        // Tampered auth tag must fail closed
        val badTagBytes = Base64.getDecoder().decode(envelope.authTagBase64).also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        val tamperedTagEnvelope = envelope.copy(authTagBase64 = Base64.getEncoder().encodeToString(badTagBytes))
        var tagFailed = false
        try {
            PayloadEnvelopeCipher.decryptToJson(tamperedTagEnvelope, masterKey, keyId, aad)
        } catch (_: GeneralSecurityException) {
            tagFailed = true
        }
        assertTrue("Tampered GCM tag must fail decryption", tagFailed)

        // Mismatched AAD (replayed against another nonce/path) must fail closed
        val wrongAad = PayloadEnvelopeCipher.buildTelemetryAad(
            keyId = keyId,
            timestampMillis = 1_760_000_000_000L,
            nonce = "nonce-pqc-999",
            method = "POST",
            path = "/v1/sync/telemetry"
        )
        var aadFailed = false
        try {
            PayloadEnvelopeCipher.decryptToJson(envelope, masterKey, keyId, wrongAad)
        } catch (_: GeneralSecurityException) {
            aadFailed = true
        }
        assertTrue("Mismatched AAD must fail decryption", aadFailed)
    }

    @Test
    fun deviceKeyVault_migratesLegacyPlaintextKeyAndRotatesWithEpochIncrement() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_vault_migration_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val legacyKey = ByteArray(32) { idx -> (idx + 1).toByte() }
        val legacyB64 = Base64.getEncoder().encodeToString(legacyKey)
        prefs.edit().putString(DeviceKeyVault.LEGACY_KEY_SIGNING_SECRET_B64, legacyB64).commit()

        val fakeHardwareEngine = object : KeyWrappingEngine {
            override val protectionTier: KeyProtectionTier = KeyProtectionTier.STRONGBOX
            override fun wrap(plaintextKey: ByteArray): String =
                "hw:" + Base64.getEncoder().encodeToString(plaintextKey.reversedArray())

            override fun unwrap(wrappedPayload: String): ByteArray =
                Base64.getDecoder().decode(wrappedPayload.removePrefix("hw:")).reversedArray()
        }

        val vault = DeviceKeyVault(prefs = prefs, wrappingEngine = fakeHardwareEngine)
        val loaded = vault.getOrCreateMasterKeyBytes(nowMillis = 1_760_000_001_000L)

        assertArrayEquals("Migration must preserve original 32-byte key", legacyKey, loaded)
        assertNull(
            "Legacy plaintext key must be scrubbed after migration",
            prefs.getString(DeviceKeyVault.LEGACY_KEY_SIGNING_SECRET_B64, null)
        )
        assertTrue(prefs.getString(DeviceKeyVault.KEY_WRAPPED_V2, "").orEmpty().startsWith("hw:"))

        val metaBefore = vault.getMetadata()
        assertEquals(KeyProtectionTier.STRONGBOX, metaBefore.protectionTier)
        assertEquals(1, metaBefore.keyEpoch)
        assertTrue(metaBefore.migratedFromLegacyPlaintext)

        val metaAfter = vault.rotateKey(nowMillis = 1_760_000_099_000L)
        assertEquals(2, metaAfter.keyEpoch)
        assertEquals(1_760_000_099_000L, metaAfter.rotatedAtMillis)
        assertNotEquals(metaBefore.keyFingerprint, metaAfter.keyFingerprint)
    }

    @Test
    fun tlsPqcReadinessEvaluator_scoresQuantumReadyHybridTransitionAndLegacyAtRisk() {
        val (traceKex, traceTls) = TlsPqcReadinessEvaluator.parseCloudflareTrace(
            "fl=21f\nh=speed.cloudflare.com\ntls=TLSv1.3\nkex=X25519MLKEM768\n"
        )
        assertEquals("X25519MLKEM768", traceKex)
        assertEquals("TLSv1.3", traceTls)

        val quantumReady = TlsPqcReadinessEvaluator.evaluate(
            targetLabel = "Cloudflare Edge",
            targetHost = "speed.cloudflare.com",
            targetUrl = "https://speed.cloudflare.com/cdn-cgi/trace",
            tlsProtocol = "TLSv1.3",
            cipherSuite = "TLS_AES_256_GCM_SHA384",
            keyExchangeGroup = "X25519MLKEM768",
            kexEvidenceSource = "Cloudflare Live Trace",
            certificateKeyAlgorithm = "ECDSA P-256",
            certificateKeyBits = 256,
            certificateDaysRemaining = 60,
            payloadEnvelopeEncryptionActive = true,
            handshakeLatencyMs = 24.0
        )
        assertEquals(100, quantumReady.readinessScore)
        assertEquals(QuantumReadinessGrade.QUANTUM_READY, quantumReady.grade)
        assertEquals(128, quantumReady.symmetricEffectiveQuantumBits)
        assertTrue(quantumReady.isHybridPqcKeyExchange)

        val hybridTransition = TlsPqcReadinessEvaluator.evaluate(
            targetLabel = "Control Plane",
            targetHost = "cp.example.com",
            targetUrl = "https://cp.example.com/v1/security/crypto-posture",
            tlsProtocol = "TLSv1.3",
            cipherSuite = "TLS_AES_128_GCM_SHA256",
            keyExchangeGroup = "X25519",
            kexEvidenceSource = "Android TLS Handshake",
            certificateKeyAlgorithm = "RSA-2048",
            certificateKeyBits = 2048,
            certificateDaysRemaining = 45,
            payloadEnvelopeEncryptionActive = true,
            handshakeLatencyMs = 31.0
        )
        assertEquals(QuantumReadinessGrade.HYBRID_TRANSITION, hybridTransition.grade)
        assertEquals(64, hybridTransition.symmetricEffectiveQuantumBits)
        assertFalse(hybridTransition.isHybridPqcKeyExchange)

        val legacyAtRisk = TlsPqcReadinessEvaluator.evaluate(
            targetLabel = "Custom Server",
            targetHost = "legacy.example.com",
            targetUrl = "https://legacy.example.com",
            tlsProtocol = "TLSv1.2",
            cipherSuite = "TLS_RSA_WITH_AES_128_CBC_SHA",
            keyExchangeGroup = "RSA",
            kexEvidenceSource = "Android TLS Handshake",
            certificateKeyAlgorithm = "RSA-2048",
            certificateKeyBits = 2048,
            certificateDaysRemaining = 5,
            payloadEnvelopeEncryptionActive = false,
            handshakeLatencyMs = 95.0
        )
        assertEquals(QuantumReadinessGrade.LEGACY_AT_RISK, legacyAtRisk.grade)
        assertTrue(legacyAtRisk.readinessScore < 55)
    }

    @Test
    fun hybridTlsTransportPolicy_prioritizesTls13With256BitAeadAndSafeTls12Fallback() {
        val specs = HybridTlsTransportPolicy.connectionSpecs()
        assertEquals(2, specs.size)
        assertEquals(listOf(TlsVersion.TLS_1_3), specs[0].tlsVersions)
        assertEquals(CipherSuite.TLS_AES_256_GCM_SHA384, specs[0].cipherSuites?.firstOrNull())
        assertEquals(listOf(TlsVersion.TLS_1_2), specs[1].tlsVersions)
    }

    @Test
    fun diagnosticsScreen_rendersModule6TlsPqcScannerAndHandlesInteractions() {
        var state by mutableStateOf(DiagnosticsUiState())
        var scanClicked = false

        val readyResult = TlsPqcReadinessEvaluator.evaluate(
            targetLabel = "Cloudflare Edge",
            targetHost = "speed.cloudflare.com",
            targetUrl = "https://speed.cloudflare.com/cdn-cgi/trace",
            tlsProtocol = "TLSv1.3",
            cipherSuite = "TLS_AES_256_GCM_SHA384",
            keyExchangeGroup = "X25519MLKEM768",
            kexEvidenceSource = "Cloudflare Live Trace",
            certificateKeyAlgorithm = "ECDSA P-256",
            certificateKeyBits = 256,
            certificateDaysRemaining = 75,
            payloadEnvelopeEncryptionActive = true,
            handshakeLatencyMs = 19.5
        )

        composeRule.setContent {
            PulseNetTheme {
                DiagnosticsScreen(
                    uiState = state,
                    onRunAll = {},
                    onCancelAll = {},
                    onRunLanWan = {},
                    onRunDualStack = {},
                    onRunMultiRegion = {},
                    onSelectPqcTarget = { target -> state = state.copy(selectedPqcTarget = target) },
                    onRunTlsPqcAudit = {
                        scanClicked = true
                        state = state.copy(tlsPqcAudit = DiagnosticModuleState.Ready(readyResult))
                    }
                )
            }
        }

        composeRule.onNodeWithTag("diag_tls_pqc_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pqc_target_chip_control_plane").performScrollTo().performClick()
        assertEquals(PqcScanTarget.CONTROL_PLANE, state.selectedPqcTarget)

        composeRule.onNodeWithTag("diag_pqc_scan_button").performScrollTo().performClick()
        assertTrue(scanClicked)
        composeRule.onNodeWithTag("diag_pqc_verdict_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diag_pqc_grade_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("diag_pqc_recommendations_toggle").performScrollTo().performClick()
    }

    @Test
    fun cloudControlPlanePanel_rendersKeyVaultToggleAndRotateConfirmationDialog() {
        var encryptionToggledTo: Boolean? = null
        var rotatedCount = 0

        val initialState = CloudSyncUiState(
            preferences = CloudSyncPreferences(payloadEncryptionEnabled = true),
            deviceKeyFingerprint = "a1b2c3d4e5f6",
            keyVaultMetadata = DeviceKeyVaultMetadata(
                keyFingerprint = "a1b2c3d4e5f6",
                protectionTier = KeyProtectionTier.TEE_HARDWARE,
                keyEpoch = 2,
                rotatedAtMillis = 1_760_000_000_000L,
                migratedFromLegacyPlaintext = true
            )
        )

        composeRule.setContent {
            PulseNetTheme {
                CloudControlPlanePanel(
                    state = initialState,
                    onToggleCloudSync = {},
                    onSaveControlPlaneUrl = {},
                    onSyncNow = {},
                    onVerifyEntitlement = {},
                    onSelectTaxProfile = {},
                    onSetIntraStateGst = {},
                    onSetEstimatedMonthlyGb = {},
                    onSetPayloadEncryptionEnabled = { encryptionToggledTo = it },
                    onRotateDeviceKey = { rotatedCount += 1 }
                )
            }
        }

        composeRule.onNodeWithTag("cloud_key_vault_card").assertIsDisplayed()
        composeRule.onNodeWithTag("cloud_vault_tier_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("cloud_payload_encryption_switch").performClick()
        assertEquals(false, encryptionToggledTo)

        composeRule.onNodeWithTag("cloud_rotate_key_button").performClick()
        composeRule.onNodeWithTag("cloud_rotate_confirm_button").assertIsDisplayed().performClick()
        assertEquals(1, rotatedCount)
    }
}
