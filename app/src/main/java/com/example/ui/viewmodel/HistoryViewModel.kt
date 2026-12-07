package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.DecisionEvaluationRepository
import com.example.data.local.HistoryRepository
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.SettingsRepository
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.ai.CalibratedRubricEvaluator
import com.example.domain.ai.DecisionScoringUiState
import com.example.domain.ai.HistorySortOption
import com.example.domain.ai.HistoryVerdictFilter
import com.example.domain.ai.NetworkDecisionEvaluation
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
import kotlinx.coroutines.CancellationException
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

private data class HistoryControlSelection(
    val filter: HistoryFilter,
    val verdictFilter: HistoryVerdictFilter,
    val sortOption: HistorySortOption,
    val scoringState: DecisionScoringUiState
)

data class HistoryUiState(
    val selectedFilter: HistoryFilter = HistoryFilter.ALL,
    val selectedVerdictFilter: HistoryVerdictFilter = HistoryVerdictFilter.ALL,
    val selectedSort: HistorySortOption = HistorySortOption.NEWEST,
    val records: List<SpeedTestRecord> = emptyList(),
    val decisionsByRecordId: Map<Long, NetworkDecisionEvaluation> = emptyMap(),
    val slaDisputeCount: Int = 0,
    val scoringState: DecisionScoringUiState = DecisionScoringUiState.Idle,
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
    private val subscriptionRepository: SubscriptionRepository? = null,
    private val decisionEvaluationRepository: DecisionEvaluationRepository? = null
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(HistoryFilter.ALL)
    val selectedFilter: StateFlow<HistoryFilter> = _selectedFilter.asStateFlow()

    private val _selectedVerdictFilter = MutableStateFlow(HistoryVerdictFilter.ALL)
    val selectedVerdictFilter: StateFlow<HistoryVerdictFilter> = _selectedVerdictFilter.asStateFlow()

    private val _selectedSort = MutableStateFlow(HistorySortOption.NEWEST)
    val selectedSort: StateFlow<HistorySortOption> = _selectedSort.asStateFlow()

    private val _scoringState = MutableStateFlow<DecisionScoringUiState>(DecisionScoringUiState.Idle)
    val scoringState: StateFlow<DecisionScoringUiState> = _scoringState.asStateFlow()

    private val entitlementFlow = subscriptionRepository?.entitlementFlow ?: flowOf(EntitlementState())
    private val decisionsFlow = decisionEvaluationRepository?.observeEvaluationsMap() ?: flowOf(emptyMap())

    private val controlsFlow = combine(
        _selectedFilter,
        _selectedVerdictFilter,
        _selectedSort,
        _scoringState
    ) { filter, verdictFilter, sortOption, scoring ->
        HistoryControlSelection(
            filter = filter,
            verdictFilter = verdictFilter,
            sortOption = sortOption,
            scoringState = scoring
        )
    }

    init {
        if (decisionEvaluationRepository != null) {
            viewModelScope.launch {
                combine(
                    historyRepository.observeAllRecords(),
                    settingsRepository.settingsFlow
                ) { records, settings ->
                    records to settings
                }.collect { (records, settings) ->
                    if (records.isNotEmpty()) {
                        runCatching {
                            decisionEvaluationRepository.ensureBaselineEvaluations(
                                records = records,
                                promisedDownloadMbps = settings.ispPromisedDownloadMbps,
                                slaThresholdPercent = settings.slaAlertThresholdPercent
                            )
                        }
                    }
                }
            }
        }
    }

    private val dataSnapshotFlow = combine(
        historyRepository.observeAllRecords(),
        decisionsFlow,
        networkHealthRepository.observeRecentLogs(),
        settingsRepository.settingsFlow,
        entitlementFlow
    ) { allRecords, persistedDecisions, healthLogs, settings: UserSettings, entitlement: EntitlementState ->
        DataSnapshot(
            allRecords = allRecords,
            persistedDecisions = persistedDecisions,
            healthLogs = healthLogs,
            settings = settings,
            entitlement = entitlement
        )
    }

    private data class DataSnapshot(
        val allRecords: List<SpeedTestRecord>,
        val persistedDecisions: Map<Long, NetworkDecisionEvaluation>,
        val healthLogs: List<NetworkHealthLog>,
        val settings: UserSettings,
        val entitlement: EntitlementState
    )

    val uiState: StateFlow<HistoryUiState> = combine(
        dataSnapshotFlow,
        controlsFlow
    ) { data, controls ->
        val settings = data.settings
        val resolvedDecisions = data.allRecords.associate { record ->
            val decision = data.persistedDecisions[record.id]
                ?: CalibratedRubricEvaluator.evaluate(
                    record = record,
                    promisedDownloadMbps = settings.ispPromisedDownloadMbps,
                    slaThresholdPercent = settings.slaAlertThresholdPercent
                )
            record.id to decision
        }

        val networkFiltered = when (controls.filter) {
            HistoryFilter.ALL -> data.allRecords
            HistoryFilter.WIFI -> data.allRecords.filter { it.networkType == "WIFI" }
            HistoryFilter.CELLULAR -> data.allRecords.filter { it.networkType == "CELLULAR" }
            HistoryFilter.BACKGROUND -> data.allRecords.filter { it.isBackgroundCheck }
            HistoryFilter.WIFI_HEALTH -> emptyList()
        }

        val slaDisputeCount = networkFiltered.count { record ->
            resolvedDecisions[record.id]?.slaDisputeRecommended == true
        }

        val verdictFiltered = when (controls.verdictFilter) {
            HistoryVerdictFilter.ALL -> networkFiltered
            HistoryVerdictFilter.GAMING_READY -> networkFiltered.filter {
                resolvedDecisions[it.id]?.gamingReady == true
            }
            HistoryVerdictFilter.CALLS_READY -> networkFiltered.filter {
                resolvedDecisions[it.id]?.videoCallReady == true
            }
            HistoryVerdictFilter.STREAMING_4K_READY -> networkFiltered.filter {
                resolvedDecisions[it.id]?.streaming4kReady == true
            }
            HistoryVerdictFilter.SLA_DISPUTE -> networkFiltered.filter {
                resolvedDecisions[it.id]?.slaDisputeRecommended == true
            }
        }

        val sorted = when (controls.sortOption) {
            HistorySortOption.NEWEST -> verdictFiltered.sortedByDescending { it.timestampMillis }
            HistorySortOption.HIGHEST_SCORE -> verdictFiltered.sortedWith(
                compareByDescending<SpeedTestRecord> { resolvedDecisions[it.id]?.overallScore ?: -1 }
                    .thenByDescending { it.timestampMillis }
            )
            HistorySortOption.LOWEST_SCORE -> verdictFiltered.sortedWith(
                compareBy<SpeedTestRecord> { resolvedDecisions[it.id]?.overallScore ?: Int.MAX_VALUE }
                    .thenByDescending { it.timestampMillis }
            )
            HistorySortOption.FASTEST_DOWNLOAD -> verdictFiltered.sortedWith(
                compareByDescending<SpeedTestRecord> { it.downloadMbps }
                    .thenByDescending { it.timestampMillis }
            )
        }

        val hasUnlimitedHistory = data.entitlement.canUse(ProFeature.UNLIMITED_HISTORY)
        val visibleRecords = if (hasUnlimitedHistory) {
            sorted
        } else {
            sorted.take(EntitlementState.FREE_HISTORY_VISIBLE_LIMIT)
        }
        val hiddenCount = (sorted.size - visibleRecords.size).coerceAtLeast(0)

        val summary = if (sorted.isEmpty()) {
            HistorySummaryStats()
        } else {
            HistorySummaryStats(
                count = sorted.size,
                avgDownloadMbps = sorted.map { it.downloadMbps }.average(),
                avgUploadMbps = sorted.map { it.uploadMbps }.average(),
                avgPingMs = sorted.map { it.pingMs }.average()
            )
        }
        val slaReport = IspSlaAnalyzer.evaluate(
            records = sorted,
            promisedDownloadMbps = settings.ispPromisedDownloadMbps,
            thresholdPercent = settings.slaAlertThresholdPercent
        )
        HistoryUiState(
            selectedFilter = controls.filter,
            selectedVerdictFilter = controls.verdictFilter,
            selectedSort = controls.sortOption,
            records = visibleRecords,
            decisionsByRecordId = resolvedDecisions,
            slaDisputeCount = slaDisputeCount,
            scoringState = controls.scoringState,
            totalFilteredCount = sorted.size,
            hiddenByFreeCapCount = hiddenCount,
            healthLogs = data.healthLogs,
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

    fun selectVerdictFilter(filter: HistoryVerdictFilter) {
        _selectedVerdictFilter.value = filter
    }

    fun selectSort(sortOption: HistorySortOption) {
        _selectedSort.value = sortOption
    }

    fun scoreRecordWithGemini(record: SpeedTestRecord) {
        val repo = decisionEvaluationRepository ?: return
        viewModelScope.launch {
            _scoringState.value = DecisionScoringUiState.Loading(record.id)
            try {
                val currentSettings = settingsRepository.getCurrentSettings()
                repo.evaluateWithGeminiAi(
                    record = record,
                    promisedDownloadMbps = currentSettings.ispPromisedDownloadMbps,
                    slaThresholdPercent = currentSettings.slaAlertThresholdPercent
                )
                _scoringState.value = DecisionScoringUiState.Idle
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _scoringState.value = DecisionScoringUiState.Error(
                    recordId = record.id,
                    message = e.message ?: "Unable to verify decision with Gemini AI right now."
                )
            }
        }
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
            subscriptionRepository: SubscriptionRepository? = null,
            decisionEvaluationRepository: DecisionEvaluationRepository? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return HistoryViewModel(
                    historyRepository = historyRepository,
                    networkHealthRepository = networkHealthRepository,
                    settingsRepository = settingsRepository,
                    monitorScheduler = monitorScheduler,
                    subscriptionRepository = subscriptionRepository,
                    decisionEvaluationRepository = decisionEvaluationRepository
                ) as T
            }
        }
    }
}
