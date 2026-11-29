package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.HistoryRepository
import com.example.data.local.SettingsRepository
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.domain.model.UserSettings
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
    BACKGROUND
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
    val summary: HistorySummaryStats = HistorySummaryStats(),
    val speedUnit: SpeedUnit = SpeedUnit.MBPS
)

class HistoryViewModel(
    private val historyRepository: HistoryRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(HistoryFilter.ALL)
    val selectedFilter: StateFlow<HistoryFilter> = _selectedFilter.asStateFlow()

    val uiState: StateFlow<HistoryUiState> = combine(
        historyRepository.observeAllRecords(),
        _selectedFilter,
        settingsRepository.settingsFlow
    ) { allRecords, filter, settings: UserSettings ->
        val filtered = when (filter) {
            HistoryFilter.ALL -> allRecords
            HistoryFilter.WIFI -> allRecords.filter { it.networkType == "WIFI" }
            HistoryFilter.CELLULAR -> allRecords.filter { it.networkType == "CELLULAR" }
            HistoryFilter.BACKGROUND -> allRecords.filter { it.isBackgroundCheck }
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
            summary = summary,
            speedUnit = settings.speedUnit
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
            historyRepository.clearAll()
        }
    }

    companion object {
        fun factory(
            historyRepository: HistoryRepository,
            settingsRepository: SettingsRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return HistoryViewModel(historyRepository, settingsRepository) as T
            }
        }
    }
}
