package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.HistoryRepository
import com.example.data.local.SettingsRepository
import com.example.data.network.NetworkDiagnosticsEngine
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.DualStackNatResult
import com.example.domain.diagnostics.LanWanDiagnosticResult
import com.example.domain.diagnostics.MultiRegionPathResult
import com.example.domain.diagnostics.RegionLatencyProbe
import com.example.domain.model.SpeedTestRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
    val partialRegionProbes: List<RegionLatencyProbe> = emptyList()
) {
    val isAnyRunning: Boolean
        get() = lanWan is DiagnosticModuleState.Running ||
            dualStackNat is DiagnosticModuleState.Running ||
            multiRegion is DiagnosticModuleState.Running
}

class DiagnosticsViewModel(
    private val diagnosticsEngine: NetworkDiagnosticsEngine,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: HistoryRepository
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
    private var runAllJob: Job? = null

    fun runAllDiagnostics() {
        cancelAll()
        runAllJob = viewModelScope.launch {
            executeLanWan()
            executeDualStack()
            executeMultiRegion()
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
        _uiState.update { state ->
            state.copy(
                lanWan = if (state.lanWan is DiagnosticModuleState.Running) DiagnosticModuleState.Idle else state.lanWan,
                dualStackNat = if (state.dualStackNat is DiagnosticModuleState.Running) DiagnosticModuleState.Idle else state.dualStackNat,
                multiRegion = if (state.multiRegion is DiagnosticModuleState.Running) DiagnosticModuleState.Idle else state.multiRegion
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
            _uiState.update {
                it.copy(
                    lanWan = DiagnosticModuleState.Error(
                        e.message ?: "Unable to complete LAN/WAN isolation."
                    )
                )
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
            _uiState.update {
                it.copy(
                    dualStackNat = DiagnosticModuleState.Error(
                        e.message ?: "Unable to probe dual-stack / NAT status."
                    )
                )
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
            _uiState.update {
                it.copy(
                    multiRegion = DiagnosticModuleState.Error(
                        e.message ?: "Unable to benchmark multi-region latency."
                    )
                )
            }
        }
    }

    companion object {
        fun factory(
            diagnosticsEngine: NetworkDiagnosticsEngine,
            settingsRepository: SettingsRepository,
            historyRepository: HistoryRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DiagnosticsViewModel(
                    diagnosticsEngine = diagnosticsEngine,
                    settingsRepository = settingsRepository,
                    historyRepository = historyRepository
                ) as T
            }
        }
    }
}
