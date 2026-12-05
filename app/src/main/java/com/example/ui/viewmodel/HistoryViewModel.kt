package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.HistoryRepository
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.SettingsRepository
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.model.NetworkHealthLog
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.domain.model.UserSettings
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.IspSlaAnalyzer
import com.example.domain.subscription.IspSlaReport
import com.example.domain.subscription.ProFeature
import com.example.worker.BackgroundMonitorScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HistoryFilter {
    ALL,
    WIFI,
    CELLULAR,
    BACKGROUND,
    WIFI_HEALTH
}

data class HistorySummaryStats(
    val count: Int = 0,
    val avgDownloadMbps: Double = 0.0,
    val avgUploadMbps: Double = 0.0,
    val avgPingMs: Double = 0.0
)

data class HistoryUiState(
    val selectedFilter: HistoryFilter = HistoryFilter.ALL,
    val records: List<SpeedTestRecord> = emptyList(),
    val totalFilteredCount: Int = 0,
    val hiddenByFreeCapCount: Int = 0,
    val healthLogs: List<NetworkHealthLog> = emptyList(),
    val summary: HistorySummaryStats = HistorySummaryStats(),
    val slaReport: IspSlaReport = IspSlaAnalyzer.evaluate(emptyList(), 100.0, 70),
    val hasProAccess: Boolean = false,
    val speedUnit: SpeedUnit = SpeedUnit.MBPS,
    val serverRegion: ServerRegion = ServerRegion.AUTO,
    val testMode: TestMode = TestMode.QUICK,
    val ispPromisedDownloadMbps: Double = 100.0,
    val slaAlertThresholdPercent: Int = 70,
    val redactSensitiveExports: Boolean = true
)

class HistoryViewModel(
    private val historyRepository: HistoryRepository,
    private val networkHealthRepository: NetworkHealthRepository,
    private val settingsRepository: SettingsRepository,
    private val monitorScheduler: BackgroundMonitorScheduler,
    private val subscriptionRepository: SubscriptionRepository? = null
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(HistoryFilter.ALL)
    val selectedFilter: StateFlow<HistoryFilter> = _selectedFilter.asStateFlow()

    private val entitlementFlow = subscriptionRepository?.entitlementFlow ?: flowOf(EntitlementState())

    val uiState: StateFlow<HistoryUiState> = combine(
        historyRepository.observeAllRecords(),
        networkHealthRepository.observeRecentLogs(),
        _selectedFilter,
        settingsRepository.settingsFlow,
        entitlementFlow
    ) { allRecords, healthLogs, filter, settings: UserSettings, entitlement: EntitlementState ->
        val filtered = when (filter) {
            HistoryFilter.ALL -> allRecords
            HistoryFilter.WIFI -> allRecords.filter { it.networkType == "WIFI" }
            HistoryFilter.CELLULAR -> allRecords.filter { it.networkType == "CELLULAR" }
            HistoryFilter.BACKGROUND -> allRecords.filter { it.isBackgroundCheck }
            HistoryFilter.WIFI_HEALTH -> emptyList()
        }
        val hasUnlimitedHistory = entitlement.canUse(ProFeature.UNLIMITED_HISTORY)
        val visibleRecords = if (hasUnlimitedHistory) {
            filtered
        } else {
            filtered.take(EntitlementState.FREE_HISTORY_VISIBLE_LIMIT)
        }
        val hiddenCount = (filtered.size - visibleRecords.size).coerceAtLeast(0)

        val summary = if (filtered.isEmpty()) {
            HistorySummaryStats()
        } else {
            HistorySummaryStats(
                count = filtered.size,
                avgDownloadMbps = filtered.map { it.downloadMbps }.average(),
                avgUploadMbps = filtered.map { it.uploadMbps }.average(),
                avgPingMs = filtered.map { it.pingMs }.average()
            )
        }
        val slaReport = IspSlaAnalyzer.evaluate(
            records = filtered,
            promisedDownloadMbps = settings.ispPromisedDownloadMbps,
            thresholdPercent = settings.slaAlertThresholdPercent
        )
        HistoryUiState(
            selectedFilter = filter,
            records = visibleRecords,
            totalFilteredCount = filtered.size,
            hiddenByFreeCapCount = hiddenCount,
            healthLogs = healthLogs,
            summary = summary,
            slaReport = slaReport,
            hasProAccess = hasUnlimitedHistory,
            speedUnit = settings.speedUnit,
            serverRegion = settings.serverRegion,
            testMode = settings.testMode,
            ispPromisedDownloadMbps = settings.ispPromisedDownloadMbps,
            slaAlertThresholdPercent = settings.slaAlertThresholdPercent,
            redactSensitiveExports = settings.redactSensitiveExports
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HistoryUiState()
    )

    fun selectFilter(filter: HistoryFilter) {
        _selectedFilter.value = filter
    }

    fun deleteRecord(id: Long) {
        viewModelScope.launch {
            historyRepository.deleteRecord(id)
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            if (_selectedFilter.value == HistoryFilter.WIFI_HEALTH) {
                networkHealthRepository.clearAll()
            } else {
                historyRepository.clearAll()
            }
        }
    }

    fun runHealthCheckNow() {
        monitorScheduler.runWifiHealthCheckNow()
    }

    companion object {
        fun factory(
            historyRepository: HistoryRepository,
            networkHealthRepository: NetworkHealthRepository,
            settingsRepository: SettingsRepository,
            monitorScheduler: BackgroundMonitorScheduler,
            subscriptionRepository: SubscriptionRepository? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return HistoryViewModel(
                    historyRepository = historyRepository,
                    networkHealthRepository = networkHealthRepository,
                    settingsRepository = settingsRepository,
                    monitorScheduler = monitorScheduler,
                    subscriptionRepository = subscriptionRepository
                ) as T
            }
        }
    }
}
