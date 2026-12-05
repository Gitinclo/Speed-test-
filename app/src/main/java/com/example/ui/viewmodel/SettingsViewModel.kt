package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.SettingsRepository
import com.example.data.network.CustomServerCheckResult
import com.example.data.network.SpeedTestEngine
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
import com.example.worker.BackgroundMonitorScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface VerificationBannerState {
    data object Idle : VerificationBannerState
    data object Checking : VerificationBannerState
    data class Success(val latencyMs: Double) : VerificationBannerState
    data class Failure(val reason: String) : VerificationBannerState
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val networkHealthRepository: NetworkHealthRepository,
    private val speedTestEngine: SpeedTestEngine,
    private val monitorScheduler: BackgroundMonitorScheduler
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

    companion object {
        fun factory(
            settingsRepository: SettingsRepository,
            networkHealthRepository: NetworkHealthRepository,
            speedTestEngine: SpeedTestEngine,
            monitorScheduler: BackgroundMonitorScheduler
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsViewModel(
                    settingsRepository = settingsRepository,
                    networkHealthRepository = networkHealthRepository,
                    speedTestEngine = speedTestEngine,
                    monitorScheduler = monitorScheduler
                ) as T
            }
        }
    }
}
