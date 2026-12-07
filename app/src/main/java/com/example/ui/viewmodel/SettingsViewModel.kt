package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.CloudApiResult
import com.example.data.cloud.CloudControlPlaneClient
import com.example.data.cloud.CloudSyncPreferencesRepository
import com.example.data.firebase.GoogleAuthProviderContract
import com.example.data.firebase.PdfVaultRepository
import com.example.data.local.DecisionEvaluationRepository
import com.example.data.local.HistoryRepository
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.SettingsRepository
import com.example.data.network.CustomServerCheckResult
import com.example.data.network.SpeedTestEngine
import com.example.data.system.MemoryAndStorageOptimizer
import com.example.domain.math.SpeedMath
import com.example.domain.model.BackendMode
import com.example.domain.model.HardwareTuningProfile
import com.example.domain.model.HttpProtocolPreference
import com.example.domain.model.NetworkHealthLog
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.domain.model.UserSettings
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.EndpointValidationResult
import com.example.domain.security.TelemetryIntegritySigner
import com.example.worker.BackgroundMonitorScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface VerificationBannerState {
    data object Idle : VerificationBannerState
    data object Checking : VerificationBannerState
    data class Success(val latencyMs: Double) : VerificationBannerState
    data class Failure(val reason: String) : VerificationBannerState
}

data class DataDeletionRequest(
    val deleteLocalTelemetry: Boolean = true,
    val deleteFirebaseVault: Boolean = false,
    val deleteCloudControlPlane: Boolean = false,
    val signOutGoogleAfterDelete: Boolean = false
)

sealed interface DataDeletionUiState {
    data object Idle : DataDeletionUiState
    data object InProgress : DataDeletionUiState
    data class Completed(
        val summary: String,
        val hadPartialError: Boolean = false
    ) : DataDeletionUiState
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val networkHealthRepository: NetworkHealthRepository,
    private val speedTestEngine: SpeedTestEngine,
    private val monitorScheduler: BackgroundMonitorScheduler,
    private val historyRepository: HistoryRepository? = null,
    private val decisionEvaluationRepository: DecisionEvaluationRepository? = null,
    private val pdfVaultRepository: PdfVaultRepository? = null,
    private val googleAuthManager: GoogleAuthProviderContract? = null,
    private val cloudControlPlaneClient: CloudControlPlaneClient? = null,
    private val cloudSyncPreferencesRepository: CloudSyncPreferencesRepository? = null,
    private val telemetryIntegritySigner: TelemetryIntegritySigner? = null
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UserSettings()
    )

    val latestHealthLog: StateFlow<NetworkHealthLog?> = networkHealthRepository.observeLatestLog()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null
        )

    private val _verificationState = MutableStateFlow<VerificationBannerState>(VerificationBannerState.Idle)
    val verificationState: StateFlow<VerificationBannerState> = _verificationState.asStateFlow()

    private val _dataDeletionState = MutableStateFlow<DataDeletionUiState>(DataDeletionUiState.Idle)
    val dataDeletionState: StateFlow<DataDeletionUiState> = _dataDeletionState.asStateFlow()

    fun setBackendMode(mode: BackendMode) {
        viewModelScope.launch {
            settingsRepository.setBackendMode(mode)
            _verificationState.value = VerificationBannerState.Idle
        }
    }

    fun setCustomBaseUrl(url: String) {
        viewModelScope.launch {
            settingsRepository.setCustomBaseUrl(url)
            _verificationState.value = VerificationBannerState.Idle
        }
    }

    fun verifyCustomServer(url: String) {
        when (val validation = CustomEndpointValidator.validateUrl(url)) {
            is EndpointValidationResult.Rejected -> {
                _verificationState.value = VerificationBannerState.Failure(validation.reason)
                return
            }
            is EndpointValidationResult.Allowed -> Unit
        }
        viewModelScope.launch {
            _verificationState.value = VerificationBannerState.Checking
            when (val res = speedTestEngine.verifyCustomServer(url)) {
                is CustomServerCheckResult.Reachable -> {
                    _verificationState.value = VerificationBannerState.Success(res.latencyMs)
                }
                is CustomServerCheckResult.Unreachable -> {
                    _verificationState.value = VerificationBannerState.Failure(res.reason)
                }
            }
        }
    }

    fun setParallelStreams(streams: Int) {
        viewModelScope.launch {
            settingsRepository.setParallelStreams(streams)
        }
    }

    fun setTestDurationSeconds(seconds: Int) {
        viewModelScope.launch {
            settingsRepository.setTestDurationSeconds(seconds)
        }
    }

    fun setServerRegion(region: ServerRegion) {
        viewModelScope.launch {
            settingsRepository.setServerRegion(region)
        }
    }

    fun setTestMode(mode: TestMode) {
        viewModelScope.launch {
            settingsRepository.setTestMode(mode)
        }
    }

    fun setDataCapMb(capMb: Int) {
        viewModelScope.launch {
            settingsRepository.setDataCapMb(capMb)
        }
    }

    fun setSaveHistoryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSaveHistoryEnabled(enabled)
        }
    }

    fun setRedactSensitiveExports(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setRedactSensitiveExports(enabled)
        }
    }

    fun setHardwareTuningProfile(profile: HardwareTuningProfile) {
        viewModelScope.launch {
            settingsRepository.setHardwareTuningProfile(profile)
        }
    }

    fun setHttpProtocolPreference(preference: HttpProtocolPreference) {
        viewModelScope.launch {
            settingsRepository.setHttpProtocolPreference(preference)
        }
    }

    fun setSingleStreamComparisonEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSingleStreamComparisonEnabled(enabled)
        }
    }

    fun updateTestProfile(
        region: ServerRegion,
        mode: TestMode,
        dataCapMb: Int? = null,
        saveHistoryEnabled: Boolean? = null,
        httpProtocolPreference: HttpProtocolPreference? = null,
        singleStreamComparisonEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            settingsRepository.updateTestProfile(
                region = region,
                mode = mode,
                dataCapMb = dataCapMb,
                saveHistoryEnabled = saveHistoryEnabled,
                httpProtocolPreference = httpProtocolPreference,
                singleStreamComparisonEnabled = singleStreamComparisonEnabled
            )
        }
    }

    fun setSpeedUnit(unit: SpeedUnit) {
        viewModelScope.launch {
            settingsRepository.setSpeedUnit(unit)
        }
    }

    fun setMonitorIntervalHours(hours: Int) {
        setMonitorIntervalMinutes(hours * 60)
    }

    fun setMonitorIntervalMinutes(minutes: Int) {
        viewModelScope.launch {
            settingsRepository.setMonitorIntervalMinutes(minutes)
            val current = settingsRepository.getCurrentSettings()
            monitorScheduler.updateScheduleMinutes(
                intervalMinutes = minutes,
                wifiOnlySafeguard = current.wifiOnlyBackground,
                requireBatteryNotLow = current.requireBatteryNotLow,
                requireCharging = current.requireChargingForBackground
            )
        }
    }

    fun setWifiOnlyBackground(wifiOnly: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWifiOnlyBackground(wifiOnly)
            val current = settingsRepository.getCurrentSettings()
            monitorScheduler.updateScheduleMinutes(
                intervalMinutes = current.effectiveMonitorMinutes,
                wifiOnlySafeguard = wifiOnly,
                requireBatteryNotLow = current.requireBatteryNotLow,
                requireCharging = current.requireChargingForBackground
            )
        }
    }

    fun setRequireBatteryNotLow(required: Boolean) {
        viewModelScope.launch {
            settingsRepository.setRequireBatteryNotLow(required)
            val current = settingsRepository.getCurrentSettings()
            monitorScheduler.updateScheduleMinutes(
                intervalMinutes = current.effectiveMonitorMinutes,
                wifiOnlySafeguard = current.wifiOnlyBackground,
                requireBatteryNotLow = required,
                requireCharging = current.requireChargingForBackground
            )
        }
    }

    fun setRequireChargingForBackground(required: Boolean) {
        viewModelScope.launch {
            settingsRepository.setRequireChargingForBackground(required)
            val current = settingsRepository.getCurrentSettings()
            monitorScheduler.updateScheduleMinutes(
                intervalMinutes = current.effectiveMonitorMinutes,
                wifiOnlySafeguard = current.wifiOnlyBackground,
                requireBatteryNotLow = current.requireBatteryNotLow,
                requireCharging = required
            )
        }
    }

    fun setMonthlyBackgroundDataCapMb(capMb: Int) {
        viewModelScope.launch {
            settingsRepository.setMonthlyBackgroundDataCapMb(capMb)
        }
    }

    fun setIspPromisedDownloadMbps(mbps: Double) {
        viewModelScope.launch {
            settingsRepository.setIspPromisedDownloadMbps(mbps)
        }
    }

    fun setSlaAlertThresholdPercent(percent: Int) {
        viewModelScope.launch {
            settingsRepository.setSlaAlertThresholdPercent(percent)
        }
    }

    fun setNotifyOnSlowSpeed(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setNotifyOnSlowSpeed(enabled)
        }
    }

    fun runWifiHealthCheckNow() {
        monitorScheduler.runWifiHealthCheckNow()
    }

    fun clearDataDeletionState() {
        _dataDeletionState.value = DataDeletionUiState.Idle
    }

    fun executeDataDeletion(request: DataDeletionRequest, context: Context) {
        viewModelScope.launch {
            _dataDeletionState.value = DataDeletionUiState.InProgress
            val summaryParts = mutableListOf<String>()
            var hadError = false

            if (request.deleteLocalTelemetry) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        historyRepository?.clearAll()
                        networkHealthRepository.clearAll()
                        decisionEvaluationRepository?.clearAll()
                        MemoryAndStorageOptimizer.clearShareCache(context.cacheDir)
                    }
                }.onSuccess { clearedFiles ->
                    summaryParts.add("Local history & $clearedFiles cached share file(s) cleared.")
                }.onFailure { err ->
                    hadError = true
                    summaryParts.add("Local deletion failed: ${err.message ?: "unknown error"}.")
                }
            }

            if (request.deleteFirebaseVault) {
                val user = googleAuthManager?.currentUser()
                val vaultRepo = pdfVaultRepository
                if (user != null && vaultRepo != null) {
                    val result = vaultRepo.deleteAllUserReports(user.uid)
                    result.onSuccess { deleted ->
                        summaryParts.add("Firebase Cloud Vault: deleted $deleted PDF report(s).")
                    }.onFailure { err ->
                        hadError = true
                        summaryParts.add("Firebase Cloud Vault failed: ${err.message ?: "unavailable"}.")
                    }
                } else {
                    summaryParts.add("Firebase Cloud Vault skipped (not signed in).")
                }
            }

            if (request.deleteCloudControlPlane) {
                val prefsRepo = cloudSyncPreferencesRepository
                val client = cloudControlPlaneClient
                val baseUrl = prefsRepo?.getPreferences()?.controlPlaneBaseUrl.orEmpty()
                if (client != null && baseUrl.isNotBlank()) {
                    when (val result = client.deleteDeviceData(baseUrl = baseUrl)) {
                        is CloudApiResult.Success -> {
                            prefsRepo?.resetSyncStateAfterDeletion()
                            runCatching { telemetryIntegritySigner?.rotateDeviceKey() }
                            summaryParts.add(
                                "Cloud Control Plane: purged ${result.data.deletedTelemetryCount} record(s) and revoked device key."
                            )
                        }
                        is CloudApiResult.RateLimited -> {
                            hadError = true
                            summaryParts.add("Cloud Control Plane rate limited: ${result.message}")
                        }
                        is CloudApiResult.Failure -> {
                            hadError = true
                            summaryParts.add("Cloud Control Plane failed: ${result.error.userMessage}")
                        }
                    }
                } else {
                    summaryParts.add("Cloud Control Plane skipped (no HTTPS URL configured).")
                }
            }

            if (request.signOutGoogleAfterDelete) {
                val auth = googleAuthManager
                if (auth != null) {
                    auth.signOut(context).onSuccess {
                        summaryParts.add("Signed out of Google account.")
                    }.onFailure { err ->
                        hadError = true
                        summaryParts.add("Sign-out failed: ${err.message ?: "unknown error"}.")
                    }
                }
            }

            val finalSummary = if (summaryParts.isEmpty()) {
                "No data stores were selected for deletion."
            } else {
                summaryParts.joinToString(" ")
            }
            _dataDeletionState.value = DataDeletionUiState.Completed(
                summary = finalSummary,
                hadPartialError = hadError
            )
        }
    }

    companion object {
        fun factory(
            settingsRepository: SettingsRepository,
            networkHealthRepository: NetworkHealthRepository,
            speedTestEngine: SpeedTestEngine,
            monitorScheduler: BackgroundMonitorScheduler,
            historyRepository: HistoryRepository? = null,
            decisionEvaluationRepository: DecisionEvaluationRepository? = null,
            pdfVaultRepository: PdfVaultRepository? = null,
            googleAuthManager: GoogleAuthProviderContract? = null,
            cloudControlPlaneClient: CloudControlPlaneClient? = null,
            cloudSyncPreferencesRepository: CloudSyncPreferencesRepository? = null,
            telemetryIntegritySigner: TelemetryIntegritySigner? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsViewModel(
                    settingsRepository = settingsRepository,
                    networkHealthRepository = networkHealthRepository,
                    speedTestEngine = speedTestEngine,
                    monitorScheduler = monitorScheduler,
                    historyRepository = historyRepository,
                    decisionEvaluationRepository = decisionEvaluationRepository,
                    pdfVaultRepository = pdfVaultRepository,
                    googleAuthManager = googleAuthManager,
                    cloudControlPlaneClient = cloudControlPlaneClient,
                    cloudSyncPreferencesRepository = cloudSyncPreferencesRepository,
                    telemetryIntegritySigner = telemetryIntegritySigner
                ) as T
            }
        }
    }
}
