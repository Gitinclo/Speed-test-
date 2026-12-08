package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.DecisionEvaluationRepository
import com.example.data.local.HistoryRepository
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.SettingsRepository
import com.example.data.network.BackendEndpoints
import com.example.data.network.ConnectivityMonitor
import com.example.data.network.NetworkSwitchSignal
import com.example.data.network.SpeedTestEngine
import com.example.domain.ai.DecisionScoringUiState
import com.example.domain.ai.NetworkDecisionEvaluation
import com.example.domain.math.SpeedMath
import com.example.domain.model.EdgeMetadata
import com.example.domain.model.HttpProtocolPreference
import com.example.domain.model.LastSessionSummary
import com.example.domain.model.LastSessionSummaryCalculator
import com.example.domain.model.LatencySample
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedTestUiState
import com.example.domain.model.TestMode
import com.example.domain.model.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class SpeedTestViewModel(
    private val engine: SpeedTestEngine,
    private val connectivityMonitor: ConnectivityMonitor,
    private val historyRepository: HistoryRepository,
    private val settingsRepository: SettingsRepository,
    private val isForegroundRunningFlag: AtomicBoolean,
    private val decisionEvaluationRepository: DecisionEvaluationRepository? = null,
    private val networkHealthRepository: NetworkHealthRepository? = null
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UserSettings()
    )

    val recentRecords: StateFlow<List<SpeedTestRecord>> = historyRepository.observeAllRecords()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val lastSessionSummary: StateFlow<LastSessionSummary> = combine(
        historyRepository.observeLatestRecord(),
        networkHealthRepository?.observeRecentLogs(limit = 100) ?: flowOf(emptyList())
    ) { latestRecord, healthLogs ->
        LastSessionSummaryCalculator.compute(
            latestRecord = latestRecord,
            healthLogs = healthLogs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LastSessionSummary()
    )

    val decisionsByRecordId: StateFlow<Map<Long, NetworkDecisionEvaluation>> =
        (decisionEvaluationRepository?.observeEvaluationsMap() ?: flowOf(emptyMap()))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = emptyMap()
            )

    private val _decisionScoringState = MutableStateFlow<DecisionScoringUiState>(DecisionScoringUiState.Idle)
    val decisionScoringState: StateFlow<DecisionScoringUiState> = _decisionScoringState.asStateFlow()

    private val _uiState = MutableStateFlow<SpeedTestUiState>(
        SpeedTestUiState.Idle(
            networkEnv = connectivityMonitor.snapshot(),
            edgeMetadata = EdgeMetadata()
        )
    )
    val uiState: StateFlow<SpeedTestUiState> = _uiState.asStateFlow()

    private val _showMeteredWarning = MutableStateFlow(false)
    val showMeteredWarning: StateFlow<Boolean> = _showMeteredWarning.asStateFlow()

    private var activeTestJob: Job? = null
    private var lastMetadataTransport: NetworkTransport? = null
    private var lastMetadataHandle: Long = -2L

    init {
        viewModelScope.launch {
            connectivityMonitor.observeEnvironment()
                .distinctUntilChanged()
                .collectLatest { env ->
                    val current = _uiState.value
                    if (!current.isRunning) {
                        val updatedMeta = if (env.isConnected &&
                            (env.transport != lastMetadataTransport || env.networkHandle != lastMetadataHandle)
                        ) {
                            lastMetadataTransport = env.transport
                            lastMetadataHandle = env.networkHandle
                            engine.fetchEdgeMetadata(settingsRepository.getCurrentSettings())
                        } else if (!env.isConnected) {
                            EdgeMetadata(ispName = "Offline")
                        } else {
                            current.edgeMetadata
                        }
                        _uiState.value = when (current) {
                            is SpeedTestUiState.Idle -> current.copy(
                                networkEnv = env,
                                edgeMetadata = updatedMeta
                            )
                            is SpeedTestUiState.Completed -> current.copy(
                                networkEnv = env,
                                edgeMetadata = updatedMeta
                            )
                            is SpeedTestUiState.InterruptedOrError -> current.copy(
                                networkEnv = env,
                                edgeMetadata = updatedMeta
                            )
                            else -> current
                        }
                    }
                }
        }
    }

    fun toggleUnit() {
        viewModelScope.launch {
            settingsRepository.toggleSpeedUnit()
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
            if (!_uiState.value.isRunning) {
                refreshNetworkContext()
            }
        }
    }

    fun refreshNetworkContext() {
        viewModelScope.launch {
            val env = connectivityMonitor.snapshot()
            val meta = if (env.isConnected) {
                engine.fetchEdgeMetadata(settingsRepository.getCurrentSettings())
            } else {
                EdgeMetadata(ispName = "Offline")
            }
            val current = _uiState.value
            if (!current.isRunning) {
                _uiState.value = when (current) {
                    is SpeedTestUiState.Idle -> current.copy(networkEnv = env, edgeMetadata = meta)
                    is SpeedTestUiState.Completed -> current.copy(networkEnv = env, edgeMetadata = meta)
                    is SpeedTestUiState.InterruptedOrError -> current.copy(networkEnv = env, edgeMetadata = meta)
                    else -> current
                }
            }
        }
    }

    fun onStartClicked() {
        if (_uiState.value.isRunning) return
        val env = connectivityMonitor.snapshot()
        if (!env.isConnected) {
            _uiState.value = SpeedTestUiState.InterruptedOrError(
                networkEnv = env,
                edgeMetadata = EdgeMetadata(ispName = "Offline"),
                title = "No Internet Connection",
                message = "Connect to Wi-Fi or cellular data to run a speed test.",
                isNetworkSwitch = false
            )
            return
        }
        if (env.isMetered) {
            _showMeteredWarning.value = true
            return
        }
        launchBenchmark(env)
    }

    fun dismissMeteredWarning() {
        _showMeteredWarning.value = false
    }

    fun confirmMeteredStart() {
        _showMeteredWarning.value = false
        val env = connectivityMonitor.snapshot()
        if (!env.isConnected) {
            _uiState.value = SpeedTestUiState.InterruptedOrError(
                networkEnv = env,
                edgeMetadata = EdgeMetadata(ispName = "Offline"),
                title = "No Internet Connection",
                message = "Connect to Wi-Fi or cellular data to run a speed test.",
                isNetworkSwitch = false
            )
            return
        }
        launchBenchmark(env)
    }

    fun abortTest() {
        activeTestJob?.cancel()
        activeTestJob = null
        isForegroundRunningFlag.set(false)
        val env = connectivityMonitor.snapshot()
        val meta = _uiState.value.edgeMetadata
        _uiState.value = SpeedTestUiState.Idle(
            networkEnv = env,
            edgeMetadata = meta,
            lastRecord = recentRecords.value.firstOrNull()
        )
    }

    private fun launchBenchmark(initialEnv: NetworkEnvironment) {
        activeTestJob?.cancel()
        activeTestJob = viewModelScope.launch {
            isForegroundRunningFlag.set(true)
            var switchFault: NetworkSwitchSignal? = null
            var runnerJob: Job? = null

            val switchWatcher = launch {
                val signal = connectivityMonitor
                    .observeMidTestSwitch(initialEnv.transport, initialEnv.networkHandle)
                    .first()
                switchFault = signal
                runnerJob?.cancel()
            }

            try {
                runnerJob = launch {
                    val activeSettings = settingsRepository.getCurrentSettings()
                    val endpoints = BackendEndpoints.resolve(activeSettings)
                    _uiState.value = SpeedTestUiState.ResolvingEdge(
                        networkEnv = initialEnv,
                        edgeMetadata = _uiState.value.edgeMetadata
                    )
                    val meta = engine.fetchEdgeMetadata(activeSettings)

                    val pingProbes = activeSettings.testMode.pingProbes
                    val warmUpMs = activeSettings.testMode.warmUpMillis
                    val totalCapBytes = activeSettings.dataCapMb
                        .takeIf { it > 0 }
                        ?.let { it.toLong() * 1_000_000L }
                    val downloadCapBytes = totalCapBytes?.let { (it * 60L) / 100L }

                    // Phase 1: Ping, Jitter, RFC 3550 Jitter & Packet Loss
                    _uiState.value = SpeedTestUiState.TestingPing(
                        networkEnv = initialEnv,
                        edgeMetadata = meta,
                        progress = 0f,
                        completedProbes = 0,
                        totalProbes = pingProbes,
                        currentPingMs = null,
                        currentJitterMs = null
                    )
                    var latestPingSamples: List<LatencySample> = emptyList()
                    val latencyReport = engine.measureLatencyReport(
                        pingUrl = endpoints.pingUrl,
                        probeCount = pingProbes
                    ) { update ->
                        latestPingSamples = update.probeSamples
                        _uiState.value = SpeedTestUiState.TestingPing(
                            networkEnv = initialEnv,
                            edgeMetadata = meta,
                            progress = update.completedProbes.toFloat() / update.totalProbes.toFloat(),
                            completedProbes = update.completedProbes,
                            totalProbes = update.totalProbes,
                            currentPingMs = update.currentPingMs,
                            currentJitterMs = update.currentJitterMs,
                            probeSamples = update.probeSamples,
                            packetLossPercent = update.packetLossPercent
                        )
                    }
                    val pingMs = latencyReport.stats.pingMs
                    val jitterMs = latencyReport.stats.jitterMs
                    val rfc3550JitterMs = latencyReport.stats.rfc3550JitterMs
                    val packetLossPercent = latencyReport.stats.packetLossPercent

                    // Phase 2: Parallel Download + Concurrent Loaded Latency Probe (Bufferbloat)
                    _uiState.value = SpeedTestUiState.TestingDownload(
                        networkEnv = initialEnv,
                        edgeMetadata = meta,
                        progress = 0f,
                        liveSpeedMbps = 0.0,
                        pingMs = pingMs,
                        jitterMs = jitterMs,
                        loadedPingMs = null,
                        samples = emptyList(),
                        bytesTransferred = 0L,
                        isWarmUp = true,
                        isSingleStreamPhase = false,
                        pingProbeSamples = latestPingSamples,
                        remainingMillis = activeSettings.testDurationSeconds * 1_000L
                    )
                    val downloadOutcome = engine.measureDownload(
                        downloadUrl = endpoints.downloadUrl,
                        parallelStreams = activeSettings.parallelStreams,
                        durationSeconds = activeSettings.testDurationSeconds,
                        warmUpMillis = warmUpMs,
                        loadedPingUrl = endpoints.pingUrl,
                        maxBytes = downloadCapBytes,
                        protocolPreference = activeSettings.httpProtocolPreference,
                        hardwareTuningProfile = activeSettings.hardwareTuningProfile
                    ) { update ->
                        _uiState.value = SpeedTestUiState.TestingDownload(
                            networkEnv = initialEnv,
                            edgeMetadata = meta,
                            progress = update.progress,
                            liveSpeedMbps = update.liveMbps,
                            pingMs = pingMs,
                            jitterMs = jitterMs,
                            loadedPingMs = update.loadedLatencyMs,
                            samples = update.samples,
                            bytesTransferred = update.bytesTransferred,
                            isWarmUp = update.isWarmUp,
                            isSingleStreamPhase = false,
                            streamThroughputMbps = update.streamThroughputMbps,
                            loadedLatencySamples = update.loadedLatencySamples,
                            pingProbeSamples = latestPingSamples,
                            stability = update.stability,
                            negotiatedProtocol = update.protocol,
                            remainingMillis = update.remainingMillis
                        )
                    }

                    // Optional Phase 2b: Single-Stream Download Comparison (real-world 1-flow truth)
                    var singleStreamMbps: Double? = null
                    var singleStreamBytes = 0L
                    val canRunSingleStream = activeSettings.singleStreamComparisonEnabled &&
                        !downloadOutcome.cappedByDataLimit
                    if (canRunSingleStream) {
                        val singleCap = totalCapBytes?.let { cap ->
                            ((cap - downloadOutcome.totalBytes) / 3L).coerceAtLeast(2_000_000L)
                        }
                        val singleOutcome = runCatching {
                            engine.measureSingleStreamDownload(
                                downloadUrl = endpoints.downloadUrl,
                                durationSeconds = 4,
                                warmUpMillis = 800L,
                                maxBytes = singleCap,
                                protocolPreference = activeSettings.httpProtocolPreference,
                                hardwareTuningProfile = activeSettings.hardwareTuningProfile
                            ) { update ->
                                _uiState.value = SpeedTestUiState.TestingDownload(
                                    networkEnv = initialEnv,
                                    edgeMetadata = meta,
                                    progress = update.progress,
                                    liveSpeedMbps = update.liveMbps,
                                    pingMs = pingMs,
                                    jitterMs = jitterMs,
                                    loadedPingMs = downloadOutcome.loadedLatencyMs,
                                    samples = downloadOutcome.samples,
                                    bytesTransferred = downloadOutcome.totalBytes + update.bytesTransferred,
                                    isWarmUp = update.isWarmUp,
                                    isSingleStreamPhase = true,
                                    streamThroughputMbps = update.streamThroughputMbps,
                                    loadedLatencySamples = downloadOutcome.loadedLatencySamples,
                                    pingProbeSamples = latestPingSamples,
                                    stability = update.stability,
                                    negotiatedProtocol = update.protocol,
                                    remainingMillis = update.remainingMillis
                                )
                            }
                        }.getOrNull()
                        if (singleOutcome != null) {
                            singleStreamMbps = singleOutcome.steadyStateMbps
                            singleStreamBytes = singleOutcome.totalBytes
                        }
                    }

                    // Phase 3: Parallel Upload + Concurrent Loaded Latency Probe (Bufferbloat)
                    val uploadCapBytes = totalCapBytes?.let { cap ->
                        (cap - downloadOutcome.totalBytes - singleStreamBytes).coerceAtLeast(2_000_000L)
                    }
                    _uiState.value = SpeedTestUiState.TestingUpload(
                        networkEnv = initialEnv,
                        edgeMetadata = meta,
                        progress = 0f,
                        liveSpeedMbps = 0.0,
                        downloadMbps = downloadOutcome.steadyStateMbps,
                        pingMs = pingMs,
                        jitterMs = jitterMs,
                        loadedDownloadPingMs = downloadOutcome.loadedLatencyMs,
                        loadedPingMs = null,
                        samples = emptyList(),
                        downloadSamples = downloadOutcome.samples,
                        bytesTransferred = 0L,
                        isWarmUp = true,
                        downloadLoadedLatencySamples = downloadOutcome.loadedLatencySamples,
                        pingProbeSamples = latestPingSamples,
                        negotiatedProtocol = downloadOutcome.negotiatedProtocol,
                        remainingMillis = activeSettings.testDurationSeconds * 1_000L
                    )
                    val uploadOutcome = engine.measureUpload(
                        uploadUrl = endpoints.uploadUrl,
                        parallelStreams = activeSettings.parallelStreams,
                        durationSeconds = activeSettings.testDurationSeconds,
                        warmUpMillis = warmUpMs,
                        loadedPingUrl = endpoints.pingUrl,
                        maxBytes = uploadCapBytes,
                        protocolPreference = activeSettings.httpProtocolPreference,
                        hardwareTuningProfile = activeSettings.hardwareTuningProfile
                    ) { update ->
                        _uiState.value = SpeedTestUiState.TestingUpload(
                            networkEnv = initialEnv,
                            edgeMetadata = meta,
                            progress = update.progress,
                            liveSpeedMbps = update.liveMbps,
                            downloadMbps = downloadOutcome.steadyStateMbps,
                            pingMs = pingMs,
                            jitterMs = jitterMs,
                            loadedDownloadPingMs = downloadOutcome.loadedLatencyMs,
                            loadedPingMs = update.loadedLatencyMs,
                            samples = update.samples,
                            downloadSamples = downloadOutcome.samples,
                            bytesTransferred = update.bytesTransferred,
                            isWarmUp = update.isWarmUp,
                            streamThroughputMbps = update.streamThroughputMbps,
                            loadedLatencySamples = update.loadedLatencySamples,
                            downloadLoadedLatencySamples = downloadOutcome.loadedLatencySamples,
                            pingProbeSamples = latestPingSamples,
                            stability = update.stability,
                            negotiatedProtocol = update.protocol,
                            remainingMillis = update.remainingMillis
                        )
                    }

                    val steadyDownloadValues = downloadOutcome.samples
                        .filter { !it.isWarmUp && it.mbps.isFinite() && it.mbps > 0.0 }
                        .map { it.mbps }
                        .ifEmpty {
                            downloadOutcome.samples
                                .filter { it.mbps.isFinite() && it.mbps > 0.0 }
                                .map { it.mbps }
                        }
                    val p50Download = SpeedMath.calculatePercentile(steadyDownloadValues, 50.0)
                    val p95Download = SpeedMath.calculatePercentile(steadyDownloadValues, 95.0)
                    val p99Download = SpeedMath.calculatePercentile(steadyDownloadValues, 99.0)
                    val peakDownload = steadyDownloadValues.maxOrNull()

                    val bufferbloatGrade = SpeedMath.computeBufferbloatGrade(
                        idlePingMs = pingMs,
                        loadedDownloadPingMs = downloadOutcome.loadedLatencyMs,
                        loadedUploadPingMs = uploadOutcome.loadedLatencyMs
                    )
                    val mosScore = SpeedMath.calculateMosScore(
                        latencyMs = pingMs,
                        jitterMs = rfc3550JitterMs,
                        packetLossPercent = packetLossPercent
                    )
                    val record = SpeedTestRecord(
                        timestampMillis = System.currentTimeMillis(),
                        networkType = initialEnv.transport.name,
                        wifiSsid = initialEnv.wifiSsid,
                        ispName = meta.ispName,
                        serverHost = endpoints.hostLabel,
                        edgeColo = meta.formattedEdge,
                        pingMs = pingMs,
                        jitterMs = jitterMs,
                        loadedDownloadPingMs = downloadOutcome.loadedLatencyMs,
                        loadedUploadPingMs = uploadOutcome.loadedLatencyMs,
                        bufferbloatGrade = bufferbloatGrade,
                        downloadMbps = downloadOutcome.steadyStateMbps,
                        uploadMbps = uploadOutcome.steadyStateMbps,
                        bytesTransferred = downloadOutcome.totalBytes + singleStreamBytes + uploadOutcome.totalBytes,
                        parallelStreams = activeSettings.parallelStreams,
                        durationSeconds = activeSettings.testDurationSeconds,
                        isBackgroundCheck = false,
                        cappedByDataLimit = downloadOutcome.cappedByDataLimit || uploadOutcome.cappedByDataLimit,
                        singleStreamDownloadMbps = singleStreamMbps,
                        p50DownloadMbps = p50Download,
                        p95DownloadMbps = p95Download,
                        p99DownloadMbps = p99Download,
                        peakDownloadMbps = peakDownload,
                        rfc3550JitterMs = rfc3550JitterMs,
                        packetLossPercent = packetLossPercent,
                        httpProtocol = downloadOutcome.negotiatedProtocol,
                        mosScore = mosScore
                    )
                    val savedId = if (activeSettings.saveHistoryEnabled) {
                        historyRepository.saveRecord(record)
                    } else {
                        0L
                    }
                    val savedRecord = record.copy(id = savedId)
                    if (savedId > 0L && decisionEvaluationRepository != null) {
                        runCatching {
                            decisionEvaluationRepository.ensureBaselineEvaluation(
                                record = savedRecord,
                                promisedDownloadMbps = activeSettings.ispPromisedDownloadMbps,
                                slaThresholdPercent = activeSettings.slaAlertThresholdPercent
                            )
                        }
                    }
                    _uiState.value = SpeedTestUiState.Completed(
                        networkEnv = connectivityMonitor.snapshot(),
                        edgeMetadata = meta,
                        record = savedRecord,
                        downloadSamples = downloadOutcome.samples,
                        uploadSamples = uploadOutcome.samples,
                        savedToHistory = activeSettings.saveHistoryEnabled,
                        pingProbeSamples = latestPingSamples,
                        loadedDownloadLatencySamples = downloadOutcome.loadedLatencySamples,
                        loadedUploadLatencySamples = uploadOutcome.loadedLatencySamples,
                        downloadStability = downloadOutcome.stability,
                        uploadStability = uploadOutcome.stability
                    )
                }

                runnerJob.join()
                val fault = switchFault
                if (fault != null) {
                    val freshEnv = connectivityMonitor.snapshot()
                    _uiState.value = when (fault) {
                        NetworkSwitchSignal.SwitchedTransport -> SpeedTestUiState.InterruptedOrError(
                            networkEnv = freshEnv,
                            edgeMetadata = _uiState.value.edgeMetadata,
                            title = "Network Switched Mid-Test",
                            message = "Test aborted because your device switched between Wi-Fi and cellular mid-run to prevent mixed-interface results.",
                            isNetworkSwitch = true
                        )
                        NetworkSwitchSignal.ConnectionLost -> SpeedTestUiState.InterruptedOrError(
                            networkEnv = freshEnv,
                            edgeMetadata = _uiState.value.edgeMetadata,
                            title = "Connection Dropped",
                            message = "Your network connection dropped during the benchmark. Check signal stability and retry.",
                            isNetworkSwitch = false
                        )
                    }
                }
            } catch (ce: CancellationException) {
                val fault = switchFault
                if (fault != null) {
                    val freshEnv = connectivityMonitor.snapshot()
                    _uiState.value = SpeedTestUiState.InterruptedOrError(
                        networkEnv = freshEnv,
                        edgeMetadata = _uiState.value.edgeMetadata,
                        title = if (fault is NetworkSwitchSignal.SwitchedTransport) {
                            "Network Switched Mid-Test"
                        } else {
                            "Connection Dropped"
                        },
                        message = if (fault is NetworkSwitchSignal.SwitchedTransport) {
                            "Test aborted because your device switched between Wi-Fi and cellular mid-run to prevent mixed-interface results."
                        } else {
                            "Your network connection dropped during the benchmark."
                        },
                        isNetworkSwitch = fault is NetworkSwitchSignal.SwitchedTransport
                    )
                } else {
                    throw ce
                }
            } catch (e: Exception) {
                _uiState.value = SpeedTestUiState.InterruptedOrError(
                    networkEnv = connectivityMonitor.snapshot(),
                    edgeMetadata = _uiState.value.edgeMetadata,
                    title = "Speed Server Unreachable",
                    message = e.message ?: "Unable to complete benchmark against configured server.",
                    isNetworkSwitch = false
                )
            } finally {
                switchWatcher.cancel()
                isForegroundRunningFlag.set(false)
            }
        }
    }

    fun scoreRecordWithGemini(record: SpeedTestRecord) {
        val repo = decisionEvaluationRepository ?: return
        viewModelScope.launch {
            _decisionScoringState.value = DecisionScoringUiState.Loading(record.id)
            try {
                val activeSettings = settingsRepository.getCurrentSettings()
                repo.evaluateWithGeminiAi(
                    record = record,
                    promisedDownloadMbps = activeSettings.ispPromisedDownloadMbps,
                    slaThresholdPercent = activeSettings.slaAlertThresholdPercent
                )
                _decisionScoringState.value = DecisionScoringUiState.Idle
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _decisionScoringState.value = DecisionScoringUiState.Error(
                    recordId = record.id,
                    message = e.message ?: "Unable to verify decision with Gemini AI right now."
                )
            }
        }
    }

    companion object {
        fun factory(
            engine: SpeedTestEngine,
            connectivityMonitor: ConnectivityMonitor,
            historyRepository: HistoryRepository,
            settingsRepository: SettingsRepository,
            isForegroundRunningFlag: AtomicBoolean,
            decisionEvaluationRepository: DecisionEvaluationRepository? = null,
            networkHealthRepository: NetworkHealthRepository? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SpeedTestViewModel(
                    engine = engine,
                    connectivityMonitor = connectivityMonitor,
                    historyRepository = historyRepository,
                    settingsRepository = settingsRepository,
                    isForegroundRunningFlag = isForegroundRunningFlag,
                    decisionEvaluationRepository = decisionEvaluationRepository,
                    networkHealthRepository = networkHealthRepository
                ) as T
            }
        }
    }
}
