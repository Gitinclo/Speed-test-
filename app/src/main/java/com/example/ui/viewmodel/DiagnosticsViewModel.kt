package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.CloudSyncPreferencesRepository
import com.example.data.local.HistoryRepository
import com.example.data.local.SettingsRepository
import com.example.data.network.NetworkDiagnosticsEngine
import com.example.data.system.MemoryAndStorageOptimizer
import com.example.domain.diagnostics.ConcurrencyBenchmarkResult
import com.example.domain.diagnostics.ConcurrencySweepPreset
import com.example.domain.diagnostics.ConcurrencyTierMetric
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.DualStackNatResult
import com.example.domain.diagnostics.LanWanDiagnosticResult
import com.example.domain.diagnostics.MemoryAndStorageVitalsReport
import com.example.domain.diagnostics.MultiRegionPathResult
import com.example.domain.diagnostics.PlayMemoryPolicyEvaluator
import com.example.domain.diagnostics.PqcScanTarget
import com.example.domain.diagnostics.ProtocolSuiteAuditResult
import com.example.domain.diagnostics.ProtocolSuiteTarget
import com.example.domain.diagnostics.RegionLatencyProbe
import com.example.domain.diagnostics.SocketEfficiencyCalculator
import com.example.domain.diagnostics.SocketLabConfig
import com.example.domain.diagnostics.SocketLabReport
import com.example.domain.diagnostics.TlsPqcAuditResult
import com.example.domain.model.NetworkDiagnosticError
import com.example.domain.model.SpeedTestRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiagnosticsUiState(
    val lanWan: DiagnosticModuleState<LanWanDiagnosticResult> = DiagnosticModuleState.Idle,
    val dualStackNat: DiagnosticModuleState<DualStackNatResult> = DiagnosticModuleState.Idle,
    val multiRegion: DiagnosticModuleState<MultiRegionPathResult> = DiagnosticModuleState.Idle,
    val partialRegionProbes: List<RegionLatencyProbe> = emptyList(),
    val socketLabConfig: SocketLabConfig = SocketLabConfig(),
    val socketLabReport: SocketLabReport = SocketEfficiencyCalculator.evaluate(SocketLabConfig()),
    val selectedConcurrencyPreset: ConcurrencySweepPreset = ConcurrencySweepPreset.QUICK_SWEEP,
    val concurrencyBenchmark: DiagnosticModuleState<ConcurrencyBenchmarkResult> = DiagnosticModuleState.Idle,
    val partialConcurrencyTiers: List<ConcurrencyTierMetric> = emptyList(),
    val selectedPqcTarget: PqcScanTarget = PqcScanTarget.CLOUDFLARE_EDGE,
    val tlsPqcAudit: DiagnosticModuleState<TlsPqcAuditResult> = DiagnosticModuleState.Idle,
    val selectedProtocolTarget: ProtocolSuiteTarget = ProtocolSuiteTarget.CLOUDFLARE_EDGE,
    val protocolSuiteAudit: DiagnosticModuleState<ProtocolSuiteAuditResult> = DiagnosticModuleState.Idle,
    val memoryStorageVitals: MemoryAndStorageVitalsReport? = null,
    val isOptimizingMemoryStorage: Boolean = false,
    val lastMemoryOptimizationSummary: String? = null
) {
    val isAnyRunning: Boolean
        get() = lanWan is DiagnosticModuleState.Running ||
            dualStackNat is DiagnosticModuleState.Running ||
            multiRegion is DiagnosticModuleState.Running ||
            concurrencyBenchmark is DiagnosticModuleState.Running ||
            tlsPqcAudit is DiagnosticModuleState.Running ||
            protocolSuiteAudit is DiagnosticModuleState.Running
}

class DiagnosticsViewModel(
    private val diagnosticsEngine: NetworkDiagnosticsEngine,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: HistoryRepository,
    private val cloudSyncPreferencesRepository: CloudSyncPreferencesRepository? = null,
    private val memoryAndStorageOptimizer: MemoryAndStorageOptimizer? = null
) : ViewModel() {

    private val latestRecords: StateFlow<List<SpeedTestRecord>> =
        historyRepository.observeAllRecords().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _uiState = MutableStateFlow(DiagnosticsUiState())
    val uiState: StateFlow<DiagnosticsUiState> = _uiState.asStateFlow()

    private var lanWanJob: Job? = null
    private var dualStackJob: Job? = null
    private var multiRegionJob: Job? = null
    private var concurrencyJob: Job? = null
    private var tlsPqcJob: Job? = null
    private var protocolSuiteJob: Job? = null
    private var runAllJob: Job? = null

    init {
        refreshMemoryAndStorageVitals()
    }

    fun refreshMemoryAndStorageVitals() {
        val optimizer = memoryAndStorageOptimizer ?: return
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) {
                runCatching { optimizer.captureVitalsReport() }.getOrNull()
            }
            if (report != null) {
                _uiState.update { it.copy(memoryStorageVitals = report) }
            }
        }
    }

    fun runMemoryAndStorageOptimization() {
        val optimizer = memoryAndStorageOptimizer ?: return
        if (_uiState.value.isOptimizingMemoryStorage) return
        viewModelScope.launch {
            _uiState.update { it.copy(isOptimizingMemoryStorage = true) }
            val outcome = runCatching { optimizer.optimizeNow() }.getOrNull()
            if (outcome != null) {
                val summary = buildString {
                    append("Evicted ${outcome.evictedConnectionPools} socket pool(s)")
                    append(" • Pruned ${outcome.cachePrune.deletedFiles} cache file(s)")
                    append(" & ${outcome.dbCompaction.prunedHealthLogs} old log(s)")
                    append(" • Reclaimed ${PlayMemoryPolicyEvaluator.formatBytes(outcome.totalReclaimedBytes)}")
                }
                _uiState.update {
                    it.copy(
                        isOptimizingMemoryStorage = false,
                        memoryStorageVitals = outcome.updatedReport,
                        lastMemoryOptimizationSummary = summary
                    )
                }
            } else {
                _uiState.update { it.copy(isOptimizingMemoryStorage = false) }
            }
        }
    }

    fun updateSocketLabTargetConnections(targetConnections: Long) {
        _uiState.update { state ->
            val updatedConfig = state.socketLabConfig.copy(targetConnections = targetConnections)
            state.copy(
                socketLabConfig = updatedConfig,
                socketLabReport = SocketEfficiencyCalculator.evaluate(updatedConfig)
            )
        }
    }

    fun updateSocketLabRamBudget(ramBudgetGb: Int) {
        _uiState.update { state ->
            val updatedConfig = state.socketLabConfig.copy(ramBudgetGb = ramBudgetGb)
            state.copy(
                socketLabConfig = updatedConfig,
                socketLabReport = SocketEfficiencyCalculator.evaluate(updatedConfig)
            )
        }
    }

    fun selectConcurrencyPreset(preset: ConcurrencySweepPreset) {
        _uiState.update { it.copy(selectedConcurrencyPreset = preset) }
    }

    fun runConcurrencyBenchmark() {
        concurrencyJob?.cancel()
        concurrencyJob = viewModelScope.launch {
            executeConcurrencyBenchmark()
        }
    }

    fun selectPqcScanTarget(target: PqcScanTarget) {
        _uiState.update { it.copy(selectedPqcTarget = target) }
    }

    fun runTlsPqcAudit() {
        tlsPqcJob?.cancel()
        tlsPqcJob = viewModelScope.launch {
            executeTlsPqcAudit()
        }
    }

    fun selectProtocolSuiteTarget(target: ProtocolSuiteTarget) {
        _uiState.update { it.copy(selectedProtocolTarget = target) }
    }

    fun runProtocolBurstPrivacyAudit() {
        protocolSuiteJob?.cancel()
        protocolSuiteJob = viewModelScope.launch {
            executeProtocolBurstPrivacyAudit()
        }
    }

    fun runAllDiagnostics() {
        cancelAll()
        runAllJob = viewModelScope.launch {
            executeLanWan()
            executeDualStack()
            executeMultiRegion()
            executeProtocolBurstPrivacyAudit()
        }
    }

    fun runLanWanDiagnostic() {
        lanWanJob?.cancel()
        lanWanJob = viewModelScope.launch {
            executeLanWan()
        }
    }

    fun runDualStackDiagnostic() {
        dualStackJob?.cancel()
        dualStackJob = viewModelScope.launch {
            executeDualStack()
        }
    }

    fun runMultiRegionDiagnostic() {
        multiRegionJob?.cancel()
        multiRegionJob = viewModelScope.launch {
            executeMultiRegion()
        }
    }

    fun cancelAll() {
        runAllJob?.cancel()
        lanWanJob?.cancel()
        dualStackJob?.cancel()
        multiRegionJob?.cancel()
        concurrencyJob?.cancel()
        tlsPqcJob?.cancel()
        protocolSuiteJob?.cancel()
        _uiState.update { state ->
            state.copy(
                lanWan = if (state.lanWan is DiagnosticModuleState.Running) DiagnosticModuleState.Idle else state.lanWan,
                dualStackNat = if (state.dualStackNat is DiagnosticModuleState.Running) DiagnosticModuleState.Idle else state.dualStackNat,
                multiRegion = if (state.multiRegion is DiagnosticModuleState.Running) DiagnosticModuleState.Idle else state.multiRegion,
                concurrencyBenchmark = if (state.concurrencyBenchmark is DiagnosticModuleState.Running) DiagnosticModuleState.Idle else state.concurrencyBenchmark,
                tlsPqcAudit = if (state.tlsPqcAudit is DiagnosticModuleState.Running) DiagnosticModuleState.Idle else state.tlsPqcAudit,
                protocolSuiteAudit = if (state.protocolSuiteAudit is DiagnosticModuleState.Running) DiagnosticModuleState.Idle else state.protocolSuiteAudit
            )
        }
    }

    private suspend fun executeLanWan() {
        _uiState.update {
            it.copy(lanWan = DiagnosticModuleState.Running("Probing router gateway & WAN edge…"))
        }
        try {
            val settings = settingsRepository.getCurrentSettings()
            val latest = latestRecords.value.firstOrNull()
            val result = diagnosticsEngine.runLanWanDiagnostic(settings, latest)
            _uiState.update { it.copy(lanWan = DiagnosticModuleState.Ready(result)) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val typed = NetworkDiagnosticError.fromThrowable(e, phase = "LAN/WAN isolation")
            _uiState.update {
                it.copy(lanWan = DiagnosticModuleState.Error(typed.userMessage))
            }
        }
    }

    private suspend fun executeDualStack() {
        _uiState.update {
            it.copy(dualStackNat = DiagnosticModuleState.Running("Testing IPv4, IPv6 & NAT path…"))
        }
        try {
            val settings = settingsRepository.getCurrentSettings()
            val result = diagnosticsEngine.runDualStackAndNatDiagnostic(settings)
            _uiState.update { it.copy(dualStackNat = DiagnosticModuleState.Ready(result)) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val typed = NetworkDiagnosticError.fromThrowable(e, phase = "dual-stack / NAT probe")
            _uiState.update {
                it.copy(dualStackNat = DiagnosticModuleState.Error(typed.userMessage))
            }
        }
    }

    private suspend fun executeMultiRegion() {
        _uiState.update {
            it.copy(
                multiRegion = DiagnosticModuleState.Running("Comparing latency across global edges…"),
                partialRegionProbes = emptyList()
            )
        }
        try {
            val settings = settingsRepository.getCurrentSettings()
            val result = diagnosticsEngine.runMultiRegionPathDiagnostic(settings) { partial ->
                _uiState.update { it.copy(partialRegionProbes = partial) }
            }
            _uiState.update {
                it.copy(
                    multiRegion = DiagnosticModuleState.Ready(result),
                    partialRegionProbes = result.probes
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val typed = NetworkDiagnosticError.fromThrowable(e, phase = "multi-region latency")
            _uiState.update {
                it.copy(multiRegion = DiagnosticModuleState.Error(typed.userMessage))
            }
        }
    }

    private suspend fun executeConcurrencyBenchmark() {
        val preset = _uiState.value.selectedConcurrencyPreset
        _uiState.update {
            it.copy(
                concurrencyBenchmark = DiagnosticModuleState.Running(
                    "Running ${preset.label} concurrency sweep…"
                ),
                partialConcurrencyTiers = emptyList()
            )
        }
        try {
            val settings = settingsRepository.getCurrentSettings()
            val result = diagnosticsEngine.runConcurrencyBenchmark(
                settings = settings,
                preset = preset
            ) { partial ->
                _uiState.update { it.copy(partialConcurrencyTiers = partial) }
            }
            _uiState.update {
                it.copy(
                    concurrencyBenchmark = DiagnosticModuleState.Ready(result),
                    partialConcurrencyTiers = result.tiers
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val typed = NetworkDiagnosticError.fromThrowable(e, phase = "concurrency benchmark")
            _uiState.update {
                it.copy(concurrencyBenchmark = DiagnosticModuleState.Error(typed.userMessage))
            }
        }
    }

    private suspend fun executeTlsPqcAudit() {
        val target = _uiState.value.selectedPqcTarget
        _uiState.update {
            it.copy(
                tlsPqcAudit = DiagnosticModuleState.Running(
                    "Inspecting TLS 1.3 handshake & PQC key exchange on ${target.label}…"
                )
            )
        }
        try {
            val settings = settingsRepository.getCurrentSettings()
            val cloudPrefs = cloudSyncPreferencesRepository?.getPreferences()
            val result = diagnosticsEngine.inspectTlsPqcReadiness(
                target = target,
                settings = settings,
                controlPlaneBaseUrl = cloudPrefs?.controlPlaneBaseUrl.orEmpty(),
                payloadEnvelopeEncryptionActive = cloudPrefs?.payloadEncryptionEnabled ?: true
            )
            _uiState.update { it.copy(tlsPqcAudit = DiagnosticModuleState.Ready(result)) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val message = e.message?.takeIf { it.isNotBlank() }
                ?: NetworkDiagnosticError.fromThrowable(e, phase = "TLS & PQC audit").userMessage
            _uiState.update {
                it.copy(tlsPqcAudit = DiagnosticModuleState.Error(message))
            }
        }
    }

    private suspend fun executeProtocolBurstPrivacyAudit() {
        val target = _uiState.value.selectedProtocolTarget
        _uiState.update {
            it.copy(
                protocolSuiteAudit = DiagnosticModuleState.Running(
                    "Probing DNS, HTTP/3 & burst stability on ${target.label}…"
                )
            )
        }
        try {
            val settings = settingsRepository.getCurrentSettings()
            val cloudPrefs = cloudSyncPreferencesRepository?.getPreferences()
            val result = diagnosticsEngine.runProtocolBurstPrivacyAudit(
                target = target,
                settings = settings,
                controlPlaneBaseUrl = cloudPrefs?.controlPlaneBaseUrl.orEmpty()
            ) { progress ->
                _uiState.update {
                    it.copy(protocolSuiteAudit = DiagnosticModuleState.Running(progress))
                }
            }
            _uiState.update {
                it.copy(protocolSuiteAudit = DiagnosticModuleState.Ready(result))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val message = e.message?.takeIf { it.isNotBlank() }
                ?: NetworkDiagnosticError.fromThrowable(e, phase = "protocol & burst audit").userMessage
            _uiState.update {
                it.copy(protocolSuiteAudit = DiagnosticModuleState.Error(message))
            }
        }
    }

    companion object {
        fun factory(
            diagnosticsEngine: NetworkDiagnosticsEngine,
            settingsRepository: SettingsRepository,
            historyRepository: HistoryRepository,
            cloudSyncPreferencesRepository: CloudSyncPreferencesRepository? = null,
            memoryAndStorageOptimizer: MemoryAndStorageOptimizer? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DiagnosticsViewModel(
                    diagnosticsEngine = diagnosticsEngine,
                    settingsRepository = settingsRepository,
                    historyRepository = historyRepository,
                    cloudSyncPreferencesRepository = cloudSyncPreferencesRepository,
                    memoryAndStorageOptimizer = memoryAndStorageOptimizer
                ) as T
            }
        }
    }
}
