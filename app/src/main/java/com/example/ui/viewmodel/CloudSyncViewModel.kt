package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.CloudApiResult
import com.example.data.cloud.CloudControlPlaneClient
import com.example.data.cloud.CloudSyncPreferencesRepository
import com.example.data.local.HistoryRepository
import com.example.data.local.SettingsRepository
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.cloud.CloudSyncPreferences
import com.example.domain.cloud.CloudSyncStatus
import com.example.domain.cloud.IndiaCloudCostEstimate
import com.example.domain.cloud.IndiaCloudCostEstimator
import com.example.domain.cloud.IndiaTaxProfile
import com.example.domain.security.DeviceKeyVaultMetadata
import com.example.domain.security.EndpointValidationResult
import com.example.domain.security.KeyProtectionTier
import com.example.domain.security.TelemetryIntegritySigner
import com.example.domain.subscription.BillingEvent
import com.example.domain.subscription.BillingEventType
import com.example.domain.subscription.EntitlementSource
import com.example.domain.subscription.QuotaDecision
import com.example.domain.subscription.SubscriptionStatus
import com.example.domain.subscription.SubscriptionTier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CloudSyncUiState(
    val preferences: CloudSyncPreferences = CloudSyncPreferences(),
    val status: CloudSyncStatus = CloudSyncStatus.LOCAL_ONLY,
    val isBusy: Boolean = false,
    val statusBanner: String? = null,
    val isBannerError: Boolean = false,
    val deviceKeyFingerprint: String = "",
    val keyVaultMetadata: DeviceKeyVaultMetadata = DeviceKeyVaultMetadata(
        keyFingerprint = "",
        protectionTier = KeyProtectionTier.TEE_HARDWARE,
        keyEpoch = 1,
        rotatedAtMillis = 0L,
        migratedFromLegacyPlaintext = false
    ),
    val costEstimate: IndiaCloudCostEstimate = IndiaCloudCostEstimator.estimateMonthly(
        taxProfile = IndiaTaxProfile.INDIVIDUAL_B2C_OIDAR,
        intraStateGst = true,
        estimatedMonthlySpeedTestGb = 500
    )
)

class CloudSyncViewModel(
    private val cloudSyncPreferencesRepository: CloudSyncPreferencesRepository,
    private val cloudControlPlaneClient: CloudControlPlaneClient,
    private val historyRepository: HistoryRepository,
    private val settingsRepository: SettingsRepository,
    private val subscriptionRepository: SubscriptionRepository,
    private val telemetryIntegritySigner: TelemetryIntegritySigner,
    private val appPackageName: String = "com.aistudio.pulsenet.kxwrmq"
) : ViewModel() {

    private val transientBusy = MutableStateFlow(false)
    private val transientStatus = MutableStateFlow<CloudSyncStatus?>(null)
    private val transientBanner = MutableStateFlow<Pair<String, Boolean>?>(null)
    private val vaultMetadataFlow = MutableStateFlow(telemetryIntegritySigner.vaultMetadata())

    val uiState: StateFlow<CloudSyncUiState> = combine(
        cloudSyncPreferencesRepository.observePreferences(),
        transientBusy,
        transientStatus,
        transientBanner,
        vaultMetadataFlow
    ) { prefs, busy, overrideStatus, banner, vaultMeta ->
        val derivedStatus = overrideStatus ?: when {
            !prefs.cloudSyncEnabled -> CloudSyncStatus.LOCAL_ONLY
            prefs.dailySyncCallsUsed >= prefs.dailySyncCallsLimit -> CloudSyncStatus.RATE_LIMITED
            prefs.lastSyncMillis > 0L -> CloudSyncStatus.SYNCED
            else -> CloudSyncStatus.READY
        }
        val estimate = IndiaCloudCostEstimator.estimateMonthly(
            taxProfile = prefs.selectedTaxProfile,
            intraStateGst = prefs.intraStateGst,
            estimatedMonthlySpeedTestGb = prefs.estimatedMonthlySpeedTestGb
        )
        CloudSyncUiState(
            preferences = prefs,
            status = if (busy) CloudSyncStatus.SYNCING else derivedStatus,
            isBusy = busy,
            statusBanner = banner?.first,
            isBannerError = banner?.second ?: false,
            deviceKeyFingerprint = vaultMeta.keyFingerprint,
            keyVaultMetadata = vaultMeta,
            costEstimate = estimate
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CloudSyncUiState(
            deviceKeyFingerprint = vaultMetadataFlow.value.keyFingerprint,
            keyVaultMetadata = vaultMetadataFlow.value
        )
    )

    fun setCloudSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            cloudSyncPreferencesRepository.setCloudSyncEnabled(enabled)
            transientStatus.value = null
            transientBanner.value = if (enabled) {
                "Cloud control-plane sync enabled. Configure your HTTPS asia-south1 Cloud Run URL." to false
            } else {
                "Switched to Local-Only mode. Speed tests remain on Cloudflare Edge." to false
            }
        }
    }

    fun saveControlPlaneUrl(rawUrl: String) {
        viewModelScope.launch {
            val validation = cloudControlPlaneClient.validateControlPlaneUrl(rawUrl)
            when (validation) {
                is EndpointValidationResult.Allowed -> {
                    cloudSyncPreferencesRepository.setControlPlaneBaseUrl(validation.normalizedUrl)
                    transientStatus.value = null
                    transientBanner.value = "Control plane URL saved (${validation.host})." to false
                }
                is EndpointValidationResult.Rejected -> {
                    transientStatus.value = CloudSyncStatus.ERROR
                    transientBanner.value = validation.reason to true
                }
            }
        }
    }

    fun selectTaxProfile(profile: IndiaTaxProfile) {
        viewModelScope.launch {
            cloudSyncPreferencesRepository.setIndiaTaxProfile(profile)
        }
    }

    fun setIntraStateGst(intraState: Boolean) {
        viewModelScope.launch {
            cloudSyncPreferencesRepository.setIntraStateGst(intraState)
        }
    }

    fun setEstimatedMonthlySpeedTestGb(gb: Int) {
        viewModelScope.launch {
            cloudSyncPreferencesRepository.setEstimatedMonthlySpeedTestGb(gb)
        }
    }

    fun setPayloadEncryptionEnabled(enabled: Boolean) {
        viewModelScope.launch {
            cloudSyncPreferencesRepository.setPayloadEncryptionEnabled(enabled)
            transientBanner.value = if (enabled) {
                "AES-256-GCM payload envelope encryption enabled for telemetry sync." to false
            } else {
                "Switched telemetry sync to signed hybrid fallback mode (TLS 1.3 transport only)." to false
            }
        }
    }

    fun rotateDeviceKey() {
        viewModelScope.launch {
            runCatching {
                telemetryIntegritySigner.rotateDeviceKey()
            }.onSuccess { updated ->
                vaultMetadataFlow.value = updated
                transientStatus.value = null
                transientBanner.value =
                    "Rotated device key to Epoch #${updated.keyEpoch} (${updated.keyFingerprint}, ${updated.protectionTier.label}). Re-register Key ID if strict mode is active." to false
            }.onFailure { err ->
                transientStatus.value = CloudSyncStatus.ERROR
                transientBanner.value = (err.message ?: "Device key rotation failed.") to true
            }
        }
    }

    fun syncTelemetryNow() {
        viewModelScope.launch {
            val prefs = cloudSyncPreferencesRepository.getPreferences()
            if (!prefs.cloudSyncEnabled) {
                transientBanner.value = "Enable Cloud Sync before syncing telemetry." to true
                return@launch
            }
            if (prefs.controlPlaneBaseUrl.isBlank()) {
                transientStatus.value = CloudSyncStatus.ERROR
                transientBanner.value = "Enter and save your HTTPS Cloud Run control-plane URL first." to true
                return@launch
            }
            when (val quota = cloudSyncPreferencesRepository.tryConsumeDailySyncCall()) {
                is QuotaDecision.Blocked -> {
                    transientStatus.value = CloudSyncStatus.RATE_LIMITED
                    transientBanner.value = quota.reason to true
                    return@launch
                }
                is QuotaDecision.Allowed -> Unit
            }

            transientBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val unsynced = historyRepository.getRecordsAfterTimestamp(
                    afterTimestampMillis = prefs.lastSyncedRecordWatermarkMillis,
                    limit = 50
                )
                if (unsynced.isEmpty()) {
                    transientStatus.value = CloudSyncStatus.SYNCED
                    transientBanner.value = "All local speed test records are already synced." to false
                    return@launch
                }
                when (
                    val result = cloudControlPlaneClient.syncTelemetryBatch(
                        baseUrl = prefs.controlPlaneBaseUrl,
                        records = unsynced,
                        redactSensitive = settings.redactSensitiveExports,
                        encryptPayload = prefs.payloadEncryptionEnabled
                    )
                ) {
                    is CloudApiResult.Success -> {
                        val newestTimestamp = unsynced.maxOfOrNull { it.timestampMillis }
                            ?: prefs.lastSyncedRecordWatermarkMillis
                        val nextWatermark = maxOf(newestTimestamp, result.data.serverWatermarkMillis)
                        cloudSyncPreferencesRepository.recordSyncSuccess(
                            acceptedCount = result.data.acceptedCount,
                            newWatermarkMillis = nextWatermark,
                            bytesSent = result.bytesSent,
                            bytesReceived = result.bytesReceived,
                            serverRegion = result.data.region
                        )
                        val encryptionTag = if (result.data.payloadEncrypted || prefs.payloadEncryptionEnabled) {
                            " • AES-256-GCM"
                        } else {
                            ""
                        }
                        transientStatus.value = CloudSyncStatus.SYNCED
                        transientBanner.value =
                            "Synced ${result.data.acceptedCount} record(s) to ${result.data.region}$encryptionTag (${result.bytesSent} B sent)." to false
                    }
                    is CloudApiResult.RateLimited -> {
                        transientStatus.value = CloudSyncStatus.RATE_LIMITED
                        transientBanner.value = result.message to true
                    }
                    is CloudApiResult.Failure -> {
                        transientStatus.value = CloudSyncStatus.ERROR
                        transientBanner.value = result.error.userMessage to true
                    }
                }
            } finally {
                transientBusy.value = false
            }
        }
    }

    fun verifyEntitlementNow() {
        viewModelScope.launch {
            val prefs = cloudSyncPreferencesRepository.getPreferences()
            if (!prefs.cloudSyncEnabled || prefs.controlPlaneBaseUrl.isBlank()) {
                transientStatus.value = CloudSyncStatus.ERROR
                transientBanner.value = "Enable Cloud Sync and save an HTTPS control-plane URL to verify entitlements." to true
                return@launch
            }
            when (val quota = cloudSyncPreferencesRepository.tryConsumeDailySyncCall()) {
                is QuotaDecision.Blocked -> {
                    transientStatus.value = CloudSyncStatus.RATE_LIMITED
                    transientBanner.value = quota.reason to true
                    return@launch
                }
                is QuotaDecision.Allowed -> Unit
            }

            transientBusy.value = true
            try {
                val entitlement = subscriptionRepository.getCurrentEntitlement()
                val result = cloudControlPlaneClient.verifyBillingEntitlement(
                    baseUrl = prefs.controlPlaneBaseUrl,
                    packageName = appPackageName,
                    currentTier = entitlement.tier.name,
                    currentStatus = entitlement.status.name,
                    rawPurchaseToken = entitlement.lastEventIdempotencyKey
                )
                when (result) {
                    is CloudApiResult.Success -> {
                        val resp = result.data
                        val summary = if (resp.verified) {
                            "Verified ${resp.authoritativeTier} (${resp.authoritativeStatus}) via ${resp.region}"
                        } else {
                            resp.message.ifBlank { "Unverified (${resp.authoritativeStatus})" }
                        }
                        cloudSyncPreferencesRepository.recordVerificationOutcome(
                            summary = summary,
                            bytesSent = result.bytesSent,
                            bytesReceived = result.bytesReceived,
                            serverRegion = resp.region
                        )
                        if (resp.authoritativeTier.contains("LIFETIME", ignoreCase = true)) {
                            subscriptionRepository.resetToFree(source = EntitlementSource.GOOGLE_PLAY)
                            transientStatus.value = CloudSyncStatus.ERROR
                            transientBanner.value = "Rejected unsupported lifetime entitlement; reset to Free." to true
                            return@launch
                        }
                        if (resp.verified && !CloudControlPlaneClient.isValidServerSignatureHex(resp.serverSignatureHex)) {
                            transientStatus.value = CloudSyncStatus.ERROR
                            transientBanner.value = "Rejected billing verification: malformed server signature." to true
                            return@launch
                        }
                        if (resp.verified && resp.serverEventId.isNotBlank()) {
                            applyVerifiedServerEntitlement(resp.authoritativeTier, resp.authoritativeStatus, resp.expiresAtMillis, resp.serverEventId, resp.serverTimestampMillis)
                        } else if (
                            !resp.verified &&
                            resp.authoritativeTier == SubscriptionTier.FREE.name &&
                            resp.message.contains("lifetime", ignoreCase = true)
                        ) {
                            subscriptionRepository.resetToFree(source = EntitlementSource.GOOGLE_PLAY)
                        }
                        transientStatus.value = CloudSyncStatus.SYNCED
                        transientBanner.value = summary to false
                    }
                    is CloudApiResult.RateLimited -> {
                        transientStatus.value = CloudSyncStatus.RATE_LIMITED
                        transientBanner.value = result.message to true
                    }
                    is CloudApiResult.Failure -> {
                        transientStatus.value = CloudSyncStatus.ERROR
                        transientBanner.value = result.error.userMessage to true
                    }
                }
            } finally {
                transientBusy.value = false
            }
        }
    }

    private suspend fun applyVerifiedServerEntitlement(
        tierName: String,
        statusName: String,
        expiresAtMillis: Long?,
        serverEventId: String,
        serverTimestampMillis: Long
    ) {
        if (tierName.contains("LIFETIME", ignoreCase = true)) {
            subscriptionRepository.resetToFree(source = EntitlementSource.GOOGLE_PLAY)
            return
        }
        val tier = SubscriptionTier.entries.firstOrNull { it.name == tierName } ?: return
        val targetStatus = SubscriptionStatus.entries.firstOrNull { it.name == statusName } ?: return
        val eventType = when (targetStatus) {
            SubscriptionStatus.ACTIVE -> BillingEventType.RENEWED
            SubscriptionStatus.GRACE_PERIOD -> BillingEventType.ENTERED_GRACE_PERIOD
            SubscriptionStatus.PAST_DUE -> BillingEventType.ENTERED_PAST_DUE
            SubscriptionStatus.PAUSED -> BillingEventType.PAUSED_BY_USER
            SubscriptionStatus.CANCELED -> BillingEventType.CANCELED_END_OF_PERIOD
            SubscriptionStatus.EXPIRED -> BillingEventType.EXPIRED
            SubscriptionStatus.REVOKED -> BillingEventType.REVOKED_REFUND
            else -> return
        }
        subscriptionRepository.applyBillingEvent(
            BillingEvent(
                idempotencyKey = "server_verify:$serverEventId",
                type = eventType,
                tier = tier,
                source = EntitlementSource.GOOGLE_PLAY,
                occurredAtMillis = if (serverTimestampMillis > 0L) serverTimestampMillis else System.currentTimeMillis(),
                expiresAtMillis = expiresAtMillis,
                note = "Authoritative Cloud Run control-plane verification"
            )
        )
    }

    companion object {
        fun factory(
            cloudSyncPreferencesRepository: CloudSyncPreferencesRepository,
            cloudControlPlaneClient: CloudControlPlaneClient,
            historyRepository: HistoryRepository,
            settingsRepository: SettingsRepository,
            subscriptionRepository: SubscriptionRepository,
            telemetryIntegritySigner: TelemetryIntegritySigner
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return CloudSyncViewModel(
                    cloudSyncPreferencesRepository = cloudSyncPreferencesRepository,
                    cloudControlPlaneClient = cloudControlPlaneClient,
                    historyRepository = historyRepository,
                    settingsRepository = settingsRepository,
                    subscriptionRepository = subscriptionRepository,
                    telemetryIntegritySigner = telemetryIntegritySigner
                ) as T
            }
        }
    }
}
