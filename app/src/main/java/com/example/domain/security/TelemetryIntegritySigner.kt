package com.example.domain.security

import android.content.Context
import android.util.Base64
import com.example.domain.model.SpeedTestRecord
import com.example.domain.subscription.IspSlaReport
import java.security.MessageDigest
import java.security.SecureRandom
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
 * Generates and verifies tamper-evident HMAC-SHA256 report seals using a per-installation
 * 256-bit random key persisted in app-private storage (zero hardcoded secrets).
 */
class TelemetryIntegritySigner(
    private val keyBytesProvider: () -> ByteArray
) {

    fun keyFingerprint(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(keyBytesProvider())
        return digest.joinToString("") { b -> String.format(Locale.US, "%02x", b.toInt() and 0xFF) }.take(12)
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
        private const val PREFS_NAME = "pulsenet_integrity_keystore"
        private const val KEY_SIGNING_SECRET_B64 = "per_install_hmac_key_b64"
        private const val KEY_LENGTH_BYTES = 32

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
            val appContext = context.applicationContext
            return TelemetryIntegritySigner {
                val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val existing = prefs.getString(KEY_SIGNING_SECRET_B64, null)
                if (!existing.isNullOrBlank()) {
                    Base64.decode(existing, Base64.NO_WRAP)
                } else {
                    val freshKey = ByteArray(KEY_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
                    val encoded = Base64.encodeToString(freshKey, Base64.NO_WRAP)
                    prefs.edit().putString(KEY_SIGNING_SECRET_B64, encoded).apply()
                    freshKey
                }
            }
        }

        fun forEphemeralKey(keyBytes: ByteArray): TelemetryIntegritySigner =
            TelemetryIntegritySigner { keyBytes.copyOf() }
    }
}
