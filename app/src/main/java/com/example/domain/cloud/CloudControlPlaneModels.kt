package com.example.domain.cloud

import com.example.domain.model.SpeedTestRecord
import com.example.domain.security.EncryptedPayloadEnvelope
import com.example.domain.security.PiiRedactor
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Indian GST & cloud billing tax identities supported by PulseNet's Google Cloud India
 * (asia-south1) + Cloudflare Edge deployment model.
 */
enum class IndiaTaxProfile(
    val shortLabel: String,
    val displayName: String,
    val billingModeLabel: String,
    val gstRatePercent: Double,
    val itcRecoverable: Boolean,
    val complianceHeadline: String
) {
    INDIVIDUAL_B2C_OIDAR(
        shortLabel = "Individual (B2C)",
        displayName = "Unregistered Individual (B2C OIDAR)",
        billingModeLabel = "B2C • 18% GST non-creditable",
        gstRatePercent = 18.0,
        itcRecoverable = false,
        complianceHeadline = "Enter Indian PAN (Aadhaar-linked); 18% GST is added to INR bills as final cost (no ITC)."
    ),
    BUSINESS_B2B_GST_ITC(
        shortLabel = "GST Business",
        displayName = "GST-Registered Indian Business (B2B)",
        billingModeLabel = "B2B • 18% GST (ITC claimable)",
        gstRatePercent = 18.0,
        itcRecoverable = true,
        complianceHeadline = "Add 15-digit GSTIN matching Bill-To state before billing starts to populate GSTR-2B for 18% ITC."
    ),
    SEZ_ZERO_RATED(
        shortLabel = "SEZ (0%)",
        displayName = "GST-Registered SEZ Entity",
        billingModeLabel = "SEZ • 0% Zero-Rated GST",
        gstRatePercent = 0.0,
        itcRecoverable = false,
        complianceHeadline = "Upload Development Commissioner LOA + SEZ GST certificate in Google Payments Centre for 0% GST."
    );

    companion object {
        fun fromNameOrDefault(name: String?): IndiaTaxProfile =
            entries.firstOrNull { it.name == name } ?: INDIVIDUAL_B2C_OIDAR
    }
}

enum class RbiMandateBand(val badgeText: String, val guidance: String) {
    AUTO_PAY_ELIGIBLE(
        badgeText = "Under ₹15,000 • AFA-Free Auto-Pay",
        guidance = "Eligible for automated Indian card or UPI AutoPay under the RBI 2026 E-Mandate Framework (with 24h pre-debit notice)."
    ),
    MANUAL_AFA_REQUIRED(
        badgeText = "Above ₹15,000 • OTP / Manual Pay",
        guidance = "Exceeds the RBI ₹15,000 AFA-free ceiling. Approve monthly OTP, pay early via UPI QR/NetBanking, or configure a secondary Billing Admin."
    )
}

data class IndiaCloudCostEstimate(
    val taxProfile: IndiaTaxProfile,
    val intraStateGst: Boolean,
    val estimatedMonthlySpeedTestGb: Int,
    val controlPlaneBaseInr: Long,
    val gcpRawEgressInrIfUnrouted: Long,
    val cloudflareEdgeSavingsInr: Long,
    val subtotalInr: Long,
    val cgstInr: Long,
    val sgstInr: Long,
    val igstInr: Long,
    val totalInvoiceInr: Long,
    val effectiveNetCostInr: Long,
    val rbiMandateBand: RbiMandateBand
) {
    val totalGstInr: Long
        get() = cgstInr + sgstInr + igstInr
}

/**
 * Deterministic cost & Indian GST calculator for PulseNet's Google Cloud India (asia-south1)
 * control plane paired with Cloudflare Edge speed-test payload routing.
 */
object IndiaCloudCostEstimator {
    const val RBI_E_MANDATE_AFA_FREE_CEILING_INR: Long = 15_000L
    const val GCP_STANDARD_TIER_FREE_GIB: Long = 200L
    const val GCP_ASIA_SOUTH1_STANDARD_EGRESS_USD_PER_GIB: Double = 0.085
    const val GCP_ASIA_SOUTH1_PREMIUM_EGRESS_USD_PER_GB: Double = 0.12
    const val REFERENCE_FX_INR_PER_USD: Double = 94.96
    const val BASE_CONTROL_PLANE_CLOUD_RUN_INR: Long = 850L

    fun estimateMonthly(
        taxProfile: IndiaTaxProfile,
        intraStateGst: Boolean,
        estimatedMonthlySpeedTestGb: Int,
        controlPlaneApiEgressGb: Double = 4.0,
        fxInrPerUsd: Double = REFERENCE_FX_INR_PER_USD
    ): IndiaCloudCostEstimate {
        val safeSpeedTestGb = estimatedMonthlySpeedTestGb.coerceIn(0, 50_000)
        val safeControlPlaneGb = controlPlaneApiEgressGb.coerceAtLeast(0.0)

        // Control plane stays well inside GCP Standard Tier 200 GiB/mo free allowance unless >200 GiB
        val billableControlPlaneGb = max(0.0, safeControlPlaneGb - GCP_STANDARD_TIER_FREE_GIB)
        val controlPlaneOverageInr =
            (billableControlPlaneGb * GCP_ASIA_SOUTH1_STANDARD_EGRESS_USD_PER_GIB * fxInrPerUsd).roundToLong()

        // Cost avoided by keeping speed-test payloads on Cloudflare Edge instead of GCP Premium Tier
        val gcpRawEgressInr =
            (safeSpeedTestGb * GCP_ASIA_SOUTH1_PREMIUM_EGRESS_USD_PER_GB * fxInrPerUsd).roundToLong()

        val subtotalInr = BASE_CONTROL_PLANE_CLOUD_RUN_INR + controlPlaneOverageInr

        val (cgstInr, sgstInr, igstInr) = when (taxProfile) {
            IndiaTaxProfile.SEZ_ZERO_RATED -> Triple(0L, 0L, 0L)
            IndiaTaxProfile.INDIVIDUAL_B2C_OIDAR -> {
                val totalGst = (subtotalInr * 0.18).roundToLong()
                if (intraStateGst) {
                    val half = totalGst / 2L
                    Triple(half, totalGst - half, 0L)
                } else {
                    Triple(0L, 0L, totalGst)
                }
            }
            IndiaTaxProfile.BUSINESS_B2B_GST_ITC -> {
                val totalGst = (subtotalInr * 0.18).roundToLong()
                if (intraStateGst) {
                    val half = totalGst / 2L
                    Triple(half, totalGst - half, 0L)
                } else {
                    Triple(0L, 0L, totalGst)
                }
            }
        }

        val totalInvoiceInr = subtotalInr + cgstInr + sgstInr + igstInr
        val effectiveNetCostInr = if (taxProfile.itcRecoverable) subtotalInr else totalInvoiceInr
        val mandateBand = if (totalInvoiceInr <= RBI_E_MANDATE_AFA_FREE_CEILING_INR) {
            RbiMandateBand.AUTO_PAY_ELIGIBLE
        } else {
            RbiMandateBand.MANUAL_AFA_REQUIRED
        }

        return IndiaCloudCostEstimate(
            taxProfile = taxProfile,
            intraStateGst = intraStateGst,
            estimatedMonthlySpeedTestGb = safeSpeedTestGb,
            controlPlaneBaseInr = BASE_CONTROL_PLANE_CLOUD_RUN_INR,
            gcpRawEgressInrIfUnrouted = gcpRawEgressInr,
            cloudflareEdgeSavingsInr = gcpRawEgressInr,
            subtotalInr = subtotalInr,
            cgstInr = cgstInr,
            sgstInr = sgstInr,
            igstInr = igstInr,
            totalInvoiceInr = totalInvoiceInr,
            effectiveNetCostInr = effectiveNetCostInr,
            rbiMandateBand = mandateBand
        )
    }
}

enum class CloudSyncStatus(val label: String) {
    LOCAL_ONLY("Local-Only"),
    READY("Ready"),
    SYNCING("Syncing"),
    SYNCED("Synced"),
    RATE_LIMITED("Rate-Limited"),
    ERROR("Attention")
}

data class CloudSyncPreferences(
    val cloudSyncEnabled: Boolean = false,
    val controlPlaneBaseUrl: String = "",
    val selectedTaxProfile: IndiaTaxProfile = IndiaTaxProfile.INDIVIDUAL_B2C_OIDAR,
    val intraStateGst: Boolean = true,
    val estimatedMonthlySpeedTestGb: Int = 500,
    val lastSyncMillis: Long = 0L,
    val lastSyncedRecordWatermarkMillis: Long = 0L,
    val totalRecordsSynced: Int = 0,
    val controlPlaneBytesSent: Long = 0L,
    val controlPlaneBytesReceived: Long = 0L,
    val dailySyncCallsUsed: Int = 0,
    val dailySyncCallsLimit: Int = DEFAULT_DAILY_SYNC_LIMIT,
    val lastVerificationSummary: String = "Not verified yet",
    val lastServerRegion: String = DEFAULT_GCP_REGION,
    val payloadEncryptionEnabled: Boolean = true
) {
    val totalControlPlaneBytes: Long
        get() = controlPlaneBytesSent + controlPlaneBytesReceived

    val controlPlaneEgressFractionOfFreeTier: Float
        get() {
            val freeTierBytes = IndiaCloudCostEstimator.GCP_STANDARD_TIER_FREE_GIB * 1024L * 1024L * 1024L
            return (totalControlPlaneBytes.toDouble() / freeTierBytes.toDouble())
                .toFloat()
                .coerceIn(0f, 1f)
        }

    companion object {
        const val DEFAULT_DAILY_SYNC_LIMIT = 120
        const val DEFAULT_GCP_REGION = "asia-south1 (Mumbai)"
    }
}

@Serializable
data class RedactedSyncRecord(
    val recordTimestampMillis: Long,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val pingMs: Double,
    val jitterMs: Double,
    val loadedDownloadPingMs: Double = 0.0,
    val loadedUploadPingMs: Double = 0.0,
    val bufferbloatGrade: String = "UNKNOWN",
    val networkType: String,
    val redactedNetworkLabel: String,
    val serverRegion: String,
    val dataUsedMb: Double,
    val isBackground: Boolean = false
) {
    companion object {
        fun fromDomain(record: SpeedTestRecord, redactSensitive: Boolean): RedactedSyncRecord {
            val rawLabel = record.wifiSsid?.takeIf { it.isNotBlank() } ?: record.networkType
            val safeNetworkLabel = if (redactSensitive) {
                PiiRedactor.redactSsid(rawLabel)
            } else {
                PiiRedactor.redactText(rawLabel)
            }
            return RedactedSyncRecord(
                recordTimestampMillis = record.timestampMillis,
                downloadMbps = record.downloadMbps,
                uploadMbps = record.uploadMbps,
                pingMs = record.pingMs,
                jitterMs = record.jitterMs,
                loadedDownloadPingMs = record.loadedDownloadPingMs ?: 0.0,
                loadedUploadPingMs = record.loadedUploadPingMs ?: 0.0,
                bufferbloatGrade = record.bufferbloatGrade?.code ?: "UNKNOWN",
                networkType = record.networkType,
                redactedNetworkLabel = safeNetworkLabel,
                serverRegion = record.edgeColo?.takeIf { it.isNotBlank() } ?: record.serverHost,
                dataUsedMb = record.bytesTransferred / 1_000_000.0,
                isBackground = record.isBackgroundCheck
            )
        }
    }
}

@Serializable
data class TelemetrySyncBatchRequest(
    val deviceKeyId: String,
    val clientTimestampMillis: Long,
    val idempotencyNonce: String,
    val records: List<RedactedSyncRecord> = emptyList(),
    val encryptedEnvelope: EncryptedPayloadEnvelope? = null
)

@Serializable
data class TelemetrySyncBatchResponse(
    val acceptedCount: Int = 0,
    val deduplicatedCount: Int = 0,
    val serverWatermarkMillis: Long = 0L,
    val region: String = CloudSyncPreferences.DEFAULT_GCP_REGION,
    val remainingWindowQuota: Int = CloudSyncPreferences.DEFAULT_DAILY_SYNC_LIMIT,
    val payloadEncrypted: Boolean = false
)

@Serializable
data class TelemetrySyncFetchResponse(
    val region: String = CloudSyncPreferences.DEFAULT_GCP_REGION,
    val records: List<RedactedSyncRecord> = emptyList(),
    val encryptedEnvelope: EncryptedPayloadEnvelope? = null,
    val payloadEncrypted: Boolean = false
)

@Serializable
data class BillingVerifyRequest(
    val deviceKeyId: String,
    val clientTimestampMillis: Long,
    val idempotencyNonce: String,
    val packageName: String,
    val currentTier: String,
    val currentStatus: String,
    val purchaseTokenHash: String
)

@Serializable
data class BillingVerifyResponse(
    val verified: Boolean = false,
    val authoritativeTier: String = "FREE",
    val authoritativeStatus: String = "FREE",
    val expiresAtMillis: Long? = null,
    val serverEventId: String = "",
    val serverTimestampMillis: Long = 0L,
    val serverSignatureHex: String = "",
    val region: String = CloudSyncPreferences.DEFAULT_GCP_REGION,
    val message: String = ""
)

@Serializable
data class CloudQuotaStatusResponse(
    val region: String = CloudSyncPreferences.DEFAULT_GCP_REGION,
    val remainingWindowRequests: Int = CloudSyncPreferences.DEFAULT_DAILY_SYNC_LIMIT,
    val maxWindowRequests: Int = CloudSyncPreferences.DEFAULT_DAILY_SYNC_LIMIT,
    val maxBatchRecords: Int = 50,
    val speedTestEdgeRouting: String = "Cloudflare Edge ($0 Origin Egress)"
)

@Serializable
data class DeviceDataDeletionResponse(
    val deleted: Boolean = false,
    val keyId: String = "",
    val deletedTelemetryCount: Int = 0,
    val deletedDecisionCount: Int = 0,
    val deviceKeyRevoked: Boolean = false,
    val deletedAtIso: String = "",
    val region: String = CloudSyncPreferences.DEFAULT_GCP_REGION
)

