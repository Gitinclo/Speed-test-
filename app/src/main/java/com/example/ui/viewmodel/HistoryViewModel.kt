package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.HistoryRepository
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.SettingsRepository
import com.example.domain.model.NetworkHealthLog
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.domain.model.UserSettings
import com.example.worker.BackgroundMonitorScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
    val healthLogs: List<NetworkHealthLog> = emptyList(),
    val summary: HistorySummaryStats = HistorySummaryStats(),
    val speedUnit: SpeedUnit = SpeedUnit.MBPS,
    val serverRegion: ServerRegion = ServerRegion.AUTO,
    val testMode: TestMode = TestMode.QUICK
)

class HistoryViewModel(
    private val historyRepository: HistoryRepository,
    private val networkHealthRepository: NetworkHealthRepository,
    private val settingsRepository: SettingsRepository,
    private val monitorScheduler: BackgroundMonitorScheduler
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(HistoryFilter.ALL)
    val selectedFilter: StateFlow<HistoryFilter> = _selectedFilter.asStateFlow()

    val uiState: StateFlow<HistoryUiState> = combine(
        historyRepository.observeAllRecords(),
        networkHealthRepository.observeRecentLogs(),
        _selectedFilter,
        settingsRepository.settingsFlow
    ) { allRecords, healthLogs, filter, settings: UserSettings ->
        val filtered = when (filter) {
            HistoryFilter.ALL -> allRecords
            HistoryFilter.WIFI -> allRecords.filter { it.networkType == "WIFI" }
            HistoryFilter.CELLULAR -> allRecords.filter { it.networkType == "CELLULAR" }
            HistoryFilter.BACKGROUND -> allRecords.filter { it.isBackgroundCheck }
            HistoryFilter.WIFI_HEALTH -> emptyList()
        }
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
        HistoryUiState(
            selectedFilter = filter,
            records = filtered,
            healthLogs = healthLogs,
            summary = summary,
            speedUnit = settings.speedUnit,
            serverRegion = settings.serverRegion,
            testMode = settings.testMode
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
            monitorScheduler: BackgroundMonitorScheduler
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return HistoryViewModel(
                    historyRepository = historyRepository,
                    networkHealthRepository = networkHealthRepository,
                    settingsRepository = settingsRepository,
                    monitorScheduler = monitorScheduler
                ) as T
            }
        }
    }
}
