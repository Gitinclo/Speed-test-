package com.example.domain.security

import android.content.Context
import com.example.domain.model.SpeedTestRecord
import com.example.domain.subscription.IspSlaReport
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Tamper-evident cryptographic seal embedded in exported ISP SLA PDF & JSON evidence reports.
 */
data class SignedReportDigest(
    val canonicalPayloadSha256: String,
    val hmacSignatureHex: String,
    val keyFingerprint: String,
    val signedAtUtcMillis: Long,
    val algorithm: String = ALGORITHM_HMAC_SHA256
) {
    val shortSeal: String
        get() = "${hmacSignatureHex.take(16).uppercase(Locale.US)}:${keyFingerprint.take(8).uppercase(Locale.US)}"

    companion object {
        const val ALGORITHM_HMAC_SHA256 = "HMAC-SHA256"
    }
}

/**
 * Generates and verifies tamper-evident HMAC-SHA256 report seals and AES-256-GCM telemetry
 * envelopes using a per-installation 256-bit key protected by [DeviceKeyVault].
 */
class TelemetryIntegritySigner(
    private val keyBytesProvider: () -> ByteArray,
    private val keyVault: DeviceKeyVault? = null
) {

    fun keyFingerprint(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(keyBytesProvider())
        return digest.joinToString("") { b -> String.format(Locale.US, "%02x", b.toInt() and 0xFF) }.take(12)
    }

    fun vaultMetadata(): DeviceKeyVaultMetadata {
        return keyVault?.getMetadata() ?: DeviceKeyVaultMetadata(
            keyFingerprint = keyFingerprint(),
            protectionTier = KeyProtectionTier.EPHEMERAL,
            keyEpoch = 1,
            rotatedAtMillis = 0L,
            migratedFromLegacyPlaintext = false
        )
    }

    fun rotateDeviceKey(nowMillis: Long = System.currentTimeMillis()): DeviceKeyVaultMetadata {
        val vault = keyVault
            ?: throw IllegalStateException("Key rotation is only supported when backed by DeviceKeyVault.")
        return vault.rotateKey(nowMillis)
    }

    fun encryptTelemetryEnvelope(
        plaintextJson: String,
        timestampMillis: Long,
        nonce: String,
        method: String,
        path: String
    ): EncryptedPayloadEnvelope {
        val keyBytes = keyBytesProvider()
        val keyId = DeviceKeyVault.computeFingerprint(keyBytes)
        val aad = PayloadEnvelopeCipher.buildTelemetryAad(
            keyId = keyId,
            timestampMillis = timestampMillis,
            nonce = nonce,
            method = method,
            path = path
        )
        return PayloadEnvelopeCipher.encryptJson(
            plaintextJson = plaintextJson,
            masterDeviceKey = keyBytes,
            keyId = keyId,
            aad = aad
        )
    }

    fun decryptTelemetryEnvelope(
        envelope: EncryptedPayloadEnvelope,
        timestampMillis: Long,
        nonce: String,
        method: String,
        path: String
    ): String {
        val keyBytes = keyBytesProvider()
        val keyId = DeviceKeyVault.computeFingerprint(keyBytes)
        val aad = PayloadEnvelopeCipher.buildTelemetryAad(
            keyId = keyId,
            timestampMillis = timestampMillis,
            nonce = nonce,
            method = method,
            path = path
        )
        return PayloadEnvelopeCipher.decryptToJson(
            envelope = envelope,
            masterDeviceKey = keyBytes,
            keyId = keyId,
            aad = aad
        )
    }

    fun signCanonicalPayload(
        canonicalPayload: String,
        signedAtUtcMillis: Long = System.currentTimeMillis()
    ): SignedReportDigest {
        val payloadHash = PiiRedactor.sha256Hex(canonicalPayload)
        val keyBytes = keyBytesProvider()
        val macInput = "$payloadHash|$signedAtUtcMillis"
        val signatureHex = computeHmacSha256Hex(macInput, keyBytes)
        return SignedReportDigest(
            canonicalPayloadSha256 = payloadHash,
            hmacSignatureHex = signatureHex,
            keyFingerprint = keyFingerprint(),
            signedAtUtcMillis = signedAtUtcMillis
        )
    }

    fun verify(canonicalPayload: String, digest: SignedReportDigest): Boolean {
        val expectedHash = PiiRedactor.sha256Hex(canonicalPayload)
        if (!constantTimeEquals(expectedHash, digest.canonicalPayloadSha256)) {
            return false
        }
        val keyBytes = keyBytesProvider()
        val macInput = "$expectedHash|${digest.signedAtUtcMillis}"
        val expectedSig = computeHmacSha256Hex(macInput, keyBytes)
        return constantTimeEquals(expectedSig, digest.hmacSignatureHex)
    }

    fun signSlaReport(
        records: List<SpeedTestRecord>,
        slaReport: IspSlaReport,
        signedAtUtcMillis: Long = System.currentTimeMillis()
    ): SignedReportDigest {
        val canonical = buildCanonicalSlaPayload(records, slaReport)
        return signCanonicalPayload(canonical, signedAtUtcMillis)
    }

    fun verifySlaReport(
        records: List<SpeedTestRecord>,
        slaReport: IspSlaReport,
        digest: SignedReportDigest
    ): Boolean {
        val canonical = buildCanonicalSlaPayload(records, slaReport)
        return verify(canonical, digest)
    }

    private fun computeHmacSha256Hex(message: String, keyBytes: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        val raw = mac.doFinal(message.toByteArray(Charsets.UTF_8))
        return raw.joinToString("") { b -> String.format(Locale.US, "%02x", b.toInt() and 0xFF) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.UTF_8),
            b.toByteArray(Charsets.UTF_8)
        )
    }

    companion object {
        fun buildCanonicalSlaPayload(
            records: List<SpeedTestRecord>,
            slaReport: IspSlaReport
        ): String {
            val header = String.format(
                Locale.US,
                "v1|total=%d|pass=%d|breach=%d|compliance=%.2f|promised=%.2f|threshold=%.2f|avgDown=%.2f|avgUp=%.2f|avgPing=%.2f",
                slaReport.totalTests,
                slaReport.passingTests,
                slaReport.breachCount,
                slaReport.compliancePercent,
                slaReport.promisedDownloadMbps,
                slaReport.thresholdMbps,
                slaReport.avgDownloadMbps,
                slaReport.avgUploadMbps,
                slaReport.avgPingMs
            )
            val rows = records
                .sortedBy { it.timestampMillis }
                .joinToString(";") { rec ->
                    String.format(
                        Locale.US,
                        "%d:%.2f:%.2f:%.2f:%s",
                        rec.timestampMillis,
                        rec.downloadMbps,
                        rec.uploadMbps,
                        rec.pingMs,
                        rec.networkType
                    )
                }
            return "$header|$rows"
        }

        fun forContext(context: Context): TelemetryIntegritySigner {
            val vault = DeviceKeyVault.forContext(context)
            return TelemetryIntegritySigner(
                keyBytesProvider = { vault.getOrCreateMasterKeyBytes() },
                keyVault = vault
            )
        }

        fun forVault(vault: DeviceKeyVault): TelemetryIntegritySigner =
            TelemetryIntegritySigner(
                keyBytesProvider = { vault.getOrCreateMasterKeyBytes() },
                keyVault = vault
            )

        fun forEphemeralKey(keyBytes: ByteArray): TelemetryIntegritySigner {
            val vault = DeviceKeyVault.forEphemeralKey(keyBytes)
            return TelemetryIntegritySigner(
                keyBytesProvider = { vault.getOrCreateMasterKeyBytes() },
                keyVault = vault
            )
        }
    }
}
