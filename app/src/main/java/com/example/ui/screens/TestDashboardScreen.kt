package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.export.IspEvidencePdfExporter
import com.example.data.export.SpeedTestShareExporter
import com.example.data.network.BackendEndpoints
import com.example.domain.ai.CalibratedRubricEvaluator
import com.example.domain.ai.DecisionScoringUiState
import com.example.domain.ai.NetworkDecisionEvaluation
import com.example.domain.math.SpeedMath
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.HttpProtocolPreference
import com.example.domain.model.LastSessionSummary
import com.example.domain.model.LatencySample
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedTestUiState
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.domain.model.UserSettings
import com.example.domain.subscription.EntitlementState
import com.example.domain.subscription.ProFeature
import com.example.ui.components.AppReadinessCard
import com.example.ui.components.BufferbloatCard
import com.example.ui.components.ChartActiveSeries
import com.example.ui.components.ContextualUpgradeBanner
import com.example.ui.components.DecisionVerdictCard
import com.example.ui.components.LastSessionSummaryWidget
import com.example.ui.components.LiveTelemetryCockpitStrip
import com.example.ui.components.MeasurementTruthCard
import com.example.ui.components.MetricTriadRow
import com.example.ui.components.NetworkContextCard
import com.example.ui.components.NetworkSwitchAlertCard
import com.example.ui.components.ProBadgePill
import com.example.ui.components.QuickSettingsDialog
import com.example.ui.components.RealtimeBandwidthChart
import com.example.ui.components.ShareReportBottomSheet
import com.example.ui.components.SpeedometerGauge
import com.example.ui.components.TestLifecycleBar
import com.example.ui.components.UnitTogglePill
import com.example.ui.components.phaseAccentColor
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CyanDeep
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SurfaceBase
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestDashboardScreen(
    uiState: SpeedTestUiState,
    settings: UserSettings,
    recentRecords: List<SpeedTestRecord>,
    showMeteredWarning: Boolean,
    snackbarHostState: SnackbarHostState,
    onToggleUnit: () -> Unit,
    onStartClick: () -> Unit,
    onAbortClick: () -> Unit,
    onConfirmMetered: () -> Unit,
    onDismissMetered: () -> Unit,
    onRefreshNetwork: () -> Unit,
    onUpdateTestProfile: (ServerRegion, TestMode) -> Unit = { _, _ -> },
    onUpdateExtendedProfile: ((ServerRegion, TestMode, Int, Boolean) -> Unit)? = null,
    onUpdateProProfile: ((ServerRegion, TestMode, Int, Boolean, HttpProtocolPreference, Boolean) -> Unit)? = null,
    onNavigateToDiagnostics: (() -> Unit)? = null,
    onAiAnalyzeRecord: ((SpeedTestRecord) -> Unit)? = null,
    onAiDraftIspTicket: ((SpeedTestRecord) -> Unit)? = null,
    decisionsByRecordId: Map<Long, NetworkDecisionEvaluation> = emptyMap(),
    decisionScoringState: DecisionScoringUiState = DecisionScoringUiState.Idle,
    onScoreRecordWithGemini: ((SpeedTestRecord) -> Unit)? = null,
    lastSessionSummary: LastSessionSummary = LastSessionSummary(),
    onOpenHistory: (() -> Unit)? = null,
    onRunHealthCheck: (() -> Unit)? = null,
    entitlement: EntitlementState = EntitlementState(),
    onOpenPaywall: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showQuickSettingsDialog by remember { mutableStateOf(false) }
    var showLocationRationaleDialog by remember { mutableStateOf(false) }
    var shareTargetRecord by remember { mutableStateOf<SpeedTestRecord?>(null) }
    var dismissedUpgradeBanner by remember { mutableStateOf(false) }
    var previousLifecycleStep by remember { mutableIntStateOf(-1) }

    val shareableRecord: SpeedTestRecord? = when (uiState) {
        is SpeedTestUiState.Completed -> uiState.record
        is SpeedTestUiState.Idle -> uiState.lastRecord ?: recentRecords.firstOrNull()
        else -> null
    }
    val hasProAccess = entitlement.hasProAccess()
    val shouldShowContextualUpgrade = !hasProAccess &&
        !dismissedUpgradeBanner &&
        uiState is SpeedTestUiState.Completed &&
        (
            uiState.record.bufferbloatGrade == BufferbloatGrade.D ||
                uiState.record.bufferbloatGrade == BufferbloatGrade.F ||
                (uiState.record.packetLossPercent ?: 0.0) > 1.0 ||
                uiState.record.downloadMbps < settings.effectiveSlaThresholdMbps
            )
    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        onRefreshNetwork()
        if (!granted) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.error_wifi_permission_denied)
                )
            }
        }
    }

    val endpoints = BackendEndpoints.resolve(settings)

    val phaseLabel = when (uiState) {
        is SpeedTestUiState.Idle -> stringResource(R.string.phase_ready)
        is SpeedTestUiState.ResolvingEdge -> stringResource(R.string.phase_resolving)
        is SpeedTestUiState.TestingPing -> stringResource(R.string.phase_ping)
        is SpeedTestUiState.TestingDownload -> if (uiState.isSingleStreamPhase) {
            stringResource(R.string.phase_single_stream)
        } else {
            stringResource(R.string.phase_download)
        }
        is SpeedTestUiState.TestingUpload -> stringResource(R.string.phase_upload)
        is SpeedTestUiState.Completed -> stringResource(R.string.phase_complete)
        is SpeedTestUiState.InterruptedOrError -> stringResource(R.string.phase_aborted)
    }

    val gaugeSpeedMbps = when (uiState) {
        is SpeedTestUiState.Idle -> 0.0
        is SpeedTestUiState.ResolvingEdge -> 0.0
        is SpeedTestUiState.TestingPing -> 0.0
        is SpeedTestUiState.TestingDownload -> uiState.liveSpeedMbps
        is SpeedTestUiState.TestingUpload -> uiState.liveSpeedMbps
        is SpeedTestUiState.Completed -> uiState.record.downloadMbps
        is SpeedTestUiState.InterruptedOrError -> 0.0
    }

    val phaseProgress = when (uiState) {
        is SpeedTestUiState.ResolvingEdge -> 0.1f
        is SpeedTestUiState.TestingPing -> uiState.progress
        is SpeedTestUiState.TestingDownload -> uiState.progress
        is SpeedTestUiState.TestingUpload -> uiState.progress
        else -> 0f
    }

    val isUploadPhase = uiState is SpeedTestUiState.TestingUpload
    val isCompletePhase = uiState is SpeedTestUiState.Completed
    val isErrorPhase = uiState is SpeedTestUiState.InterruptedOrError
    val accent = phaseAccentColor(isUploadPhase, isErrorPhase, isCompletePhase)

    val downloadChartSamples: List<SpeedSample> = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.samples
        is SpeedTestUiState.TestingUpload -> uiState.downloadSamples
        is SpeedTestUiState.Completed -> uiState.downloadSamples
        else -> emptyList()
    }
    val uploadChartSamples: List<SpeedSample> = when (uiState) {
        is SpeedTestUiState.TestingUpload -> uiState.samples
        is SpeedTestUiState.Completed -> uiState.uploadSamples
        else -> emptyList()
    }
    val activeChartSeries = when (uiState) {
        is SpeedTestUiState.TestingDownload -> ChartActiveSeries.DOWNLOAD
        is SpeedTestUiState.TestingUpload -> ChartActiveSeries.UPLOAD
        else -> ChartActiveSeries.NONE
    }
    val peakGaugeSpeedMbps: Double? = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.samples.maxOfOrNull { it.mbps }
            ?.coerceAtLeast(uiState.liveSpeedMbps)
            ?: uiState.liveSpeedMbps.takeIf { it > 0.0 }
        is SpeedTestUiState.TestingUpload -> uiState.samples.maxOfOrNull { it.mbps }
            ?.coerceAtLeast(uiState.liveSpeedMbps)
            ?: uiState.liveSpeedMbps.takeIf { it > 0.0 }
        is SpeedTestUiState.Completed -> uiState.downloadSamples.maxOfOrNull { it.mbps }
            ?.coerceAtLeast(uiState.record.downloadMbps)
            ?: uiState.record.downloadMbps
        else -> null
    }

    val pingDisplay = when (uiState) {
        is SpeedTestUiState.TestingPing -> uiState.currentPingMs
        is SpeedTestUiState.TestingDownload -> uiState.pingMs
        is SpeedTestUiState.TestingUpload -> uiState.pingMs
        is SpeedTestUiState.Completed -> uiState.record.pingMs
        else -> null
    }
    val jitterDisplay = when (uiState) {
        is SpeedTestUiState.TestingPing -> uiState.currentJitterMs
        is SpeedTestUiState.TestingDownload -> uiState.jitterMs
        is SpeedTestUiState.TestingUpload -> uiState.jitterMs
        is SpeedTestUiState.Completed -> uiState.record.jitterMs
        else -> null
    }
    val downDisplay = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.liveSpeedMbps
        is SpeedTestUiState.TestingUpload -> uiState.downloadMbps
        is SpeedTestUiState.Completed -> uiState.record.downloadMbps
        else -> null
    }
    val upDisplay = when (uiState) {
        is SpeedTestUiState.TestingUpload -> uiState.liveSpeedMbps
        is SpeedTestUiState.Completed -> uiState.record.uploadMbps
        else -> null
    }

    val activePhaseIndex = when (uiState) {
        is SpeedTestUiState.TestingPing -> 1
        is SpeedTestUiState.TestingDownload -> 2
        is SpeedTestUiState.TestingUpload -> 3
        else -> 0
    }

    val lifecycleStep = when (uiState) {
        is SpeedTestUiState.ResolvingEdge -> 0
        is SpeedTestUiState.TestingPing -> 1
        is SpeedTestUiState.TestingDownload -> 2
        is SpeedTestUiState.TestingUpload -> 3
        is SpeedTestUiState.Completed -> 4
        else -> -1
    }

    val loadedDownDisplay: Double? = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.loadedPingMs
        is SpeedTestUiState.TestingUpload -> uiState.loadedDownloadPingMs
        is SpeedTestUiState.Completed -> uiState.record.loadedDownloadPingMs
        else -> null
    }
    val loadedUpDisplay: Double? = when (uiState) {
        is SpeedTestUiState.TestingUpload -> uiState.loadedPingMs
        is SpeedTestUiState.Completed -> uiState.record.loadedUploadPingMs
        else -> null
    }
    val bufferbloatGradeDisplay: BufferbloatGrade? = when (uiState) {
        is SpeedTestUiState.Completed -> uiState.record.bufferbloatGrade
            ?: SpeedMath.computeBufferbloatGrade(
                idlePingMs = uiState.record.pingMs,
                loadedDownloadPingMs = uiState.record.loadedDownloadPingMs,
                loadedUploadPingMs = uiState.record.loadedUploadPingMs
            )
        is SpeedTestUiState.TestingDownload, is SpeedTestUiState.TestingUpload -> {
            if (pingDisplay != null) {
                SpeedMath.computeBufferbloatGrade(
                    idlePingMs = pingDisplay,
                    loadedDownloadPingMs = loadedDownDisplay,
                    loadedUploadPingMs = loadedUpDisplay
                )
            } else {
                null
            }
        }
        else -> null
    }
    val isMeasuringLoaded = uiState is SpeedTestUiState.TestingDownload ||
        uiState is SpeedTestUiState.TestingUpload

    val isWarmUp = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.isWarmUp
        is SpeedTestUiState.TestingUpload -> uiState.isWarmUp
        else -> false
    }

    val pingProbeSamples: List<LatencySample> = when (uiState) {
        is SpeedTestUiState.TestingPing -> uiState.probeSamples
        is SpeedTestUiState.TestingDownload -> uiState.pingProbeSamples
        is SpeedTestUiState.TestingUpload -> uiState.pingProbeSamples
        is SpeedTestUiState.Completed -> uiState.pingProbeSamples
        else -> emptyList()
    }
    val loadedDownLatencySamples: List<LatencySample> = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.loadedLatencySamples
        is SpeedTestUiState.TestingUpload -> uiState.downloadLoadedLatencySamples
        is SpeedTestUiState.Completed -> uiState.loadedDownloadLatencySamples
        else -> emptyList()
    }
    val loadedUpLatencySamples: List<LatencySample> = when (uiState) {
        is SpeedTestUiState.TestingUpload -> uiState.loadedLatencySamples
        is SpeedTestUiState.Completed -> uiState.loadedUploadLatencySamples
        else -> emptyList()
    }
    val activeLoadedDeltaMs: Double? = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.loadedPingMs?.let { (it - uiState.pingMs).coerceAtLeast(0.0) }
        is SpeedTestUiState.TestingUpload -> uiState.loadedPingMs?.let { (it - uiState.pingMs).coerceAtLeast(0.0) }
        else -> null
    }

    LaunchedEffect(lifecycleStep) {
        if (previousLifecycleStep != -1 && lifecycleStep != previousLifecycleStep) {
            when (lifecycleStep) {
                1, 2, 3 -> haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                4 -> haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
        previousLifecycleStep = lifecycleStep
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val isWide = maxWidth >= 760.dp

        if (isWide) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    DashboardHeader(
                        isConnected = uiState.networkEnv.isConnected,
                        isMetered = uiState.networkEnv.isMetered,
                        speedUnit = settings.speedUnit,
                        canEditProfile = !uiState.isRunning,
                        entitlement = entitlement,
                        onOpenPaywall = onOpenPaywall,
                        onOpenQuickSettings = { showQuickSettingsDialog = true },
                        onToggleUnit = onToggleUnit
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    TestLifecycleBar(
                        currentStep = lifecycleStep,
                        modifier = Modifier.widthIn(max = 460.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    SpeedometerGauge(
                        displaySpeedMbps = gaugeSpeedMbps,
                        unit = settings.speedUnit,
                        phaseLabel = phaseLabel,
                        phaseProgress = phaseProgress,
                        accentColor = accent,
                        isActive = uiState.isRunning,
                        isWarmUp = isWarmUp,
                        peakSpeedMbps = peakGaugeSpeedMbps,
                        loadedLatencyDeltaMs = activeLoadedDeltaMs
                    )
                    AnimatedVisibility(
                        visible = uiState.isRunning,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Column(modifier = Modifier.widthIn(max = 460.dp)) {
                            Spacer(modifier = Modifier.height(12.dp))
                            LiveTelemetryCockpitStrip(
                                uiState = uiState,
                                configuredStreams = settings.parallelStreams
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    RealtimeBandwidthChart(
                        downloadSamples = downloadChartSamples,
                        uploadSamples = uploadChartSamples,
                        durationSeconds = settings.testDurationSeconds,
                        unit = settings.speedUnit,
                        activeSeries = activeChartSeries,
                        warmUpMillis = settings.testMode.warmUpMillis,
                        idlePingMs = pingDisplay,
                        pingProbeSamples = pingProbeSamples,
                        loadedDownloadLatencySamples = loadedDownLatencySamples,
                        loadedUploadLatencySamples = loadedUpLatencySamples,
                        modifier = Modifier.widthIn(max = 460.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    PrimaryTestActionButton(
                        uiState = uiState,
                        onStartClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onStartClick()
                        },
                        onAbortClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAbortClick()
                        },
                        modifier = Modifier.widthIn(max = 420.dp)
                    )
                    if (shareableRecord != null && !uiState.isRunning) {
                        Spacer(modifier = Modifier.height(10.dp))
                        ShareSummaryActionButton(
                            onClick = { shareTargetRecord = shareableRecord },
                            modifier = Modifier.widthIn(max = 420.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        ExportPdfSummaryActionButton(
                            onClick = {
                                scope.launch {
                                    val result = IspEvidencePdfExporter.shareSingleRunPdf(
                                        context = context,
                                        record = shareableRecord,
                                        serverRegion = settings.serverRegion,
                                        testMode = settings.testMode,
                                        promisedDownloadMbps = settings.ispPromisedDownloadMbps,
                                        slaThresholdPercent = settings.slaAlertThresholdPercent,
                                        redactSensitiveFields = settings.redactSensitiveExports
                                    )
                                    result.onFailure { err ->
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.error_share_failed, err.message ?: "error")
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.widthIn(max = 420.dp)
                        )
                        if (onAiAnalyzeRecord != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            AiAnalyzeSummaryActionButton(
                                onClick = { onAiAnalyzeRecord(shareableRecord) },
                                modifier = Modifier.widthIn(max = 420.dp)
                            )
                        }
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    NetworkContextCard(
                        networkEnv = uiState.networkEnv,
                        edgeMetadata = uiState.edgeMetadata,
                        serverHost = endpoints.hostLabel,
                        onRequestWifiName = { showLocationRationaleDialog = true }
                    )
                    val effectiveLastSession = remember(lastSessionSummary, recentRecords) {
                        if (lastSessionSummary.latestRecord != null) {
                            lastSessionSummary
                        } else {
                            lastSessionSummary.copy(latestRecord = recentRecords.firstOrNull())
                        }
                    }
                    LastSessionSummaryWidget(
                        summary = effectiveLastSession,
                        speedUnit = settings.speedUnit,
                        onOpenHistory = onOpenHistory,
                        onRunHealthCheck = onRunHealthCheck
                    )
                    AnimatedVisibility(
                        visible = uiState is SpeedTestUiState.InterruptedOrError,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        if (uiState is SpeedTestUiState.InterruptedOrError) {
                            NetworkSwitchAlertCard(
                                title = uiState.title,
                                message = uiState.message,
                                onRetry = onStartClick
                            )
                        }
                    }
                    MetricTriadRow(
                        pingMs = pingDisplay,
                        jitterMs = jitterDisplay,
                        downloadMbps = downDisplay,
                        uploadMbps = upDisplay,
                        unit = settings.speedUnit,
                        activePhase = activePhaseIndex
                    )
                    BufferbloatCard(
                        idlePingMs = pingDisplay,
                        loadedDownloadPingMs = loadedDownDisplay,
                        loadedUploadPingMs = loadedUpDisplay,
                        grade = bufferbloatGradeDisplay,
                        isMeasuringLoaded = isMeasuringLoaded
                    )
                    if (shareableRecord != null && !uiState.isRunning) {
                        val activeDecision = decisionsByRecordId[shareableRecord.id]
                            ?: CalibratedRubricEvaluator.evaluate(
                                record = shareableRecord,
                                promisedDownloadMbps = settings.ispPromisedDownloadMbps,
                                slaThresholdPercent = settings.slaAlertThresholdPercent
                            )
                        DecisionVerdictCard(
                            evaluation = activeDecision,
                            scoringState = decisionScoringState,
                            onScoreWithGemini = onScoreRecordWithGemini?.let { handler -> { handler(shareableRecord) } },
                            onDraftIspTicket = onAiDraftIspTicket?.let { handler -> { handler(shareableRecord) } }
                        )
                        if (shouldShowContextualUpgrade) {
                            ContextualUpgradeBanner(
                                title = stringResource(R.string.pro_dashboard_banner_title),
                                body = stringResource(R.string.pro_dashboard_banner_body),
                                onUpgradeClick = onOpenPaywall,
                                onDismiss = { dismissedUpgradeBanner = true },
                                tag = "dashboard_contextual_upgrade_banner"
                            )
                        }
                        AppReadinessCard(record = shareableRecord)
                        MeasurementTruthCard(
                            record = shareableRecord,
                            unit = settings.speedUnit,
                            onOpenDiagnostics = onNavigateToDiagnostics
                        )
                    }
                    SessionDetailStrip(
                        uiState = uiState,
                        settings = settings,
                        recentRecords = recentRecords,
                        onOpenQuickSettings = if (!uiState.isRunning) {
                            { showQuickSettingsDialog = true }
                        } else null
                    )
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Box(modifier = Modifier.widthIn(max = 560.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        DashboardHeader(
                            isConnected = uiState.networkEnv.isConnected,
                            isMetered = uiState.networkEnv.isMetered,
                            speedUnit = settings.speedUnit,
                            canEditProfile = !uiState.isRunning,
                            entitlement = entitlement,
                            onOpenPaywall = onOpenPaywall,
                            onOpenQuickSettings = { showQuickSettingsDialog = true },
                            onToggleUnit = onToggleUnit
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        NetworkContextCard(
                            networkEnv = uiState.networkEnv,
                            edgeMetadata = uiState.edgeMetadata,
                            serverHost = endpoints.hostLabel,
                            onRequestWifiName = { showLocationRationaleDialog = true }
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        AnimatedVisibility(
                            visible = uiState is SpeedTestUiState.InterruptedOrError,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            if (uiState is SpeedTestUiState.InterruptedOrError) {
                                Column {
                                    NetworkSwitchAlertCard(
                                        title = uiState.title,
                                        message = uiState.message,
                                        onRetry = onStartClick
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                }
                            }
                        }

                        TestLifecycleBar(currentStep = lifecycleStep)
                        Spacer(modifier = Modifier.height(10.dp))
                        SpeedometerGauge(
                            displaySpeedMbps = gaugeSpeedMbps,
                            unit = settings.speedUnit,
                            phaseLabel = phaseLabel,
                            phaseProgress = phaseProgress,
                            accentColor = accent,
                            isActive = uiState.isRunning,
                            isWarmUp = isWarmUp,
                            peakSpeedMbps = peakGaugeSpeedMbps,
                            loadedLatencyDeltaMs = activeLoadedDeltaMs
                        )
                        AnimatedVisibility(
                            visible = uiState.isRunning,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Column {
                                Spacer(modifier = Modifier.height(12.dp))
                                LiveTelemetryCockpitStrip(
                                    uiState = uiState,
                                    configuredStreams = settings.parallelStreams
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        val effectiveLastSessionCompact = remember(lastSessionSummary, recentRecords) {
                            if (lastSessionSummary.latestRecord != null) {
                                lastSessionSummary
                            } else {
                                lastSessionSummary.copy(latestRecord = recentRecords.firstOrNull())
                            }
                        }
                        if (!uiState.isRunning) {
                            LastSessionSummaryWidget(
                                summary = effectiveLastSessionCompact,
                                speedUnit = settings.speedUnit,
                                onOpenHistory = onOpenHistory,
                                onRunHealthCheck = onRunHealthCheck
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        RealtimeBandwidthChart(
                            downloadSamples = downloadChartSamples,
                            uploadSamples = uploadChartSamples,
                            durationSeconds = settings.testDurationSeconds,
                            unit = settings.speedUnit,
                            activeSeries = activeChartSeries,
                            warmUpMillis = settings.testMode.warmUpMillis,
                            idlePingMs = pingDisplay,
                            pingProbeSamples = pingProbeSamples,
                            loadedDownloadLatencySamples = loadedDownLatencySamples,
                            loadedUploadLatencySamples = loadedUpLatencySamples
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        MetricTriadRow(
                            pingMs = pingDisplay,
                            jitterMs = jitterDisplay,
                            downloadMbps = downDisplay,
                            uploadMbps = upDisplay,
                            unit = settings.speedUnit,
                            activePhase = activePhaseIndex
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        BufferbloatCard(
                            idlePingMs = pingDisplay,
                            loadedDownloadPingMs = loadedDownDisplay,
                            loadedUploadPingMs = loadedUpDisplay,
                            grade = bufferbloatGradeDisplay,
                            isMeasuringLoaded = isMeasuringLoaded
                        )
                        if (shareableRecord != null && !uiState.isRunning) {
                            val activeDecision = decisionsByRecordId[shareableRecord.id]
                                ?: CalibratedRubricEvaluator.evaluate(
                                    record = shareableRecord,
                                    promisedDownloadMbps = settings.ispPromisedDownloadMbps,
                                    slaThresholdPercent = settings.slaAlertThresholdPercent
                                )
                            Spacer(modifier = Modifier.height(12.dp))
                            DecisionVerdictCard(
                                evaluation = activeDecision,
                                scoringState = decisionScoringState,
                                onScoreWithGemini = onScoreRecordWithGemini?.let { handler -> { handler(shareableRecord) } },
                                onDraftIspTicket = onAiDraftIspTicket?.let { handler -> { handler(shareableRecord) } }
                            )
                            if (shouldShowContextualUpgrade) {
                                Spacer(modifier = Modifier.height(12.dp))
                                ContextualUpgradeBanner(
                                    title = stringResource(R.string.pro_dashboard_banner_title),
                                    body = stringResource(R.string.pro_dashboard_banner_body),
                                    onUpgradeClick = onOpenPaywall,
                                    onDismiss = { dismissedUpgradeBanner = true },
                                    tag = "dashboard_contextual_upgrade_banner"
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            AppReadinessCard(record = shareableRecord)
                            Spacer(modifier = Modifier.height(12.dp))
                            MeasurementTruthCard(
                                record = shareableRecord,
                                unit = settings.speedUnit,
                                onOpenDiagnostics = onNavigateToDiagnostics
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        SessionDetailStrip(
                            uiState = uiState,
                            settings = settings,
                            recentRecords = recentRecords,
                            onOpenQuickSettings = if (!uiState.isRunning) {
                                { showQuickSettingsDialog = true }
                            } else null
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        PrimaryTestActionButton(
                            uiState = uiState,
                            onStartClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStartClick()
                            },
                            onAbortClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onAbortClick()
                            }
                        )
                        if (uiState.isRunning) {
                            Spacer(modifier = Modifier.height(12.dp))
                            LastSessionSummaryWidget(
                                summary = effectiveLastSessionCompact,
                                speedUnit = settings.speedUnit,
                                onOpenHistory = onOpenHistory,
                                onRunHealthCheck = onRunHealthCheck
                            )
                        }
                        if (shareableRecord != null && !uiState.isRunning) {
                            Spacer(modifier = Modifier.height(10.dp))
                            ShareSummaryActionButton(
                                onClick = { shareTargetRecord = shareableRecord }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            ExportPdfSummaryActionButton(
                                onClick = {
                                    scope.launch {
                                        val result = IspEvidencePdfExporter.shareSingleRunPdf(
                                            context = context,
                                            record = shareableRecord,
                                            serverRegion = settings.serverRegion,
                                            testMode = settings.testMode,
                                            promisedDownloadMbps = settings.ispPromisedDownloadMbps,
                                            slaThresholdPercent = settings.slaAlertThresholdPercent,
                                            redactSensitiveFields = settings.redactSensitiveExports
                                        )
                                        result.onFailure { err ->
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.error_share_failed, err.message ?: "error")
                                            )
                                        }
                                    }
                                }
                            )
                            if (onAiAnalyzeRecord != null) {
                                Spacer(modifier = Modifier.height(10.dp))
                                AiAnalyzeSummaryActionButton(
                                    onClick = { onAiAnalyzeRecord(shareableRecord) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }

    if (showMeteredWarning) {
        ModalBottomSheet(
            onDismissRequest = onDismissMetered,
            containerColor = SurfaceBase,
            contentColor = InkPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AmberPulse.copy(alpha = 0.16f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DataUsage,
                            contentDescription = null,
                            tint = AmberPulse
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.warning_metered_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = InkPrimary
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(
                        R.string.warning_metered_body,
                        settings.testDurationSeconds
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = SlateMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        R.string.label_streams_summary,
                        settings.parallelStreams,
                        settings.testDurationSeconds
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricCyan
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onDismissMetered,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("metered_cancel_button")
                    ) {
                        Text(text = stringResource(R.string.action_cancel))
                    }
                    Button(
                        onClick = onConfirmMetered,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmberPulse,
                            contentColor = CyanDeep
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("metered_confirm_button")
                    ) {
                        Text(text = stringResource(R.string.action_continue_anyway))
                    }
                }
            }
        }
    }

    if (showQuickSettingsDialog) {
        QuickSettingsDialog(
            initialRegion = settings.serverRegion,
            initialMode = settings.testMode,
            initialDataCapMb = settings.dataCapMb,
            initialSaveHistory = settings.saveHistoryEnabled,
            initialProtocolPreference = settings.httpProtocolPreference,
            initialSingleStreamEnabled = settings.singleStreamComparisonEnabled,
            onDismiss = { showQuickSettingsDialog = false },
            onApply = { region, mode ->
                showQuickSettingsDialog = false
                if (onUpdateProProfile == null && onUpdateExtendedProfile == null) {
                    onUpdateTestProfile(region, mode)
                }
            },
            onApplyProfile = if (onUpdateProProfile == null) {
                onUpdateExtendedProfile?.let { handler ->
                    { region, mode, capMb, saveHistory ->
                        showQuickSettingsDialog = false
                        handler(region, mode, capMb, saveHistory)
                    }
                }
            } else null,
            onApplyProProfile = onUpdateProProfile?.let { handler ->
                { region, mode, capMb, saveHistory, proto, singleStream ->
                    showQuickSettingsDialog = false
                    handler(region, mode, capMb, saveHistory, proto, singleStream)
                }
            }
        )
    }

    if (showLocationRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showLocationRationaleDialog = false },
            containerColor = CardElevated,
            titleContentColor = InkPrimary,
            textContentColor = SlateMuted,
            modifier = Modifier.testTag("location_rationale_dialog"),
            title = {
                Text(
                    text = stringResource(R.string.location_rationale_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = InkPrimary
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.location_rationale_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLocationRationaleDialog = false
                        locationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = CyanDeep
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("location_rationale_continue_button")
                ) {
                    Text(text = stringResource(R.string.location_rationale_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showLocationRationaleDialog = false },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("location_rationale_cancel_button")
                ) {
                    Text(
                        text = stringResource(R.string.location_rationale_not_now),
                        color = SlateMuted
                    )
                }
            }
        )
    }

    val recordToShare = shareTargetRecord
    if (recordToShare != null) {
        ShareReportBottomSheet(
            record = recordToShare,
            unit = settings.speedUnit,
            onDismiss = { shareTargetRecord = null },
            onShareImage = {
                shareTargetRecord = null
                scope.launch {
                    val result = SpeedTestShareExporter.shareAsImage(
                        context = context,
                        record = recordToShare,
                        unit = settings.speedUnit,
                        serverRegion = settings.serverRegion,
                        testMode = settings.testMode,
                        redactSensitiveFields = settings.redactSensitiveExports
                    )
                    result.onFailure { err ->
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.error_share_failed, err.message ?: "error")
                        )
                    }
                }
            },
            onShareJson = {
                shareTargetRecord = null
                scope.launch {
                    val result = SpeedTestShareExporter.shareAsJson(
                        context = context,
                        record = recordToShare,
                        unit = settings.speedUnit,
                        serverRegion = settings.serverRegion,
                        testMode = settings.testMode,
                        redactSensitiveFields = settings.redactSensitiveExports
                    )
                    result.onFailure { err ->
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.error_share_failed, err.message ?: "error")
                        )
                    }
                }
            },
            onShareCsv = {
                shareTargetRecord = null
                if (!entitlement.canUse(ProFeature.CSV_EXPORT)) {
                    onOpenPaywall()
                } else {
                    scope.launch {
                        val result = SpeedTestShareExporter.shareAsCsv(
                            context = context,
                            record = recordToShare,
                            unit = settings.speedUnit,
                            serverRegion = settings.serverRegion,
                            testMode = settings.testMode,
                            redactSensitiveFields = settings.redactSensitiveExports
                        )
                        result.onFailure { err ->
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.error_share_failed, err.message ?: "error")
                            )
                        }
                    }
                }
            },
            onSharePdf = {
                shareTargetRecord = null
                scope.launch {
                    val result = IspEvidencePdfExporter.shareSingleRunPdf(
                        context = context,
                        record = recordToShare,
                        serverRegion = settings.serverRegion,
                        testMode = settings.testMode,
                        promisedDownloadMbps = settings.ispPromisedDownloadMbps,
                        slaThresholdPercent = settings.slaAlertThresholdPercent,
                        redactSensitiveFields = settings.redactSensitiveExports
                    )
                    result.onFailure { err ->
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.error_share_failed, err.message ?: "error")
                        )
                    }
                }
            },
            isCsvLocked = !entitlement.canUse(ProFeature.CSV_EXPORT),
            isPdfLocked = false
        )
    }
}

@Composable
private fun DashboardHeader(
    isConnected: Boolean,
    isMetered: Boolean,
    speedUnit: SpeedUnit,
    canEditProfile: Boolean,
    entitlement: EntitlementState,
    onOpenPaywall: () -> Unit,
    onOpenQuickSettings: () -> Unit,
    onToggleUnit: () -> Unit
) {
    val dotColor = when {
        !isConnected -> SignalCoral
        isMetered -> AmberPulse
        else -> SignalEmerald
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = InkPrimary
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProBadgePill(
                entitlement = entitlement,
                onClick = onOpenPaywall
            )
            IconButton(
                onClick = onOpenQuickSettings,
                enabled = canEditProfile,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(CardElevated)
                    .border(1.dp, GraphiteBorder, CircleShape)
                    .testTag("open_settings_dialog_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.cd_open_quick_settings),
                    tint = if (canEditProfile) ElectricCyan else SlateMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
            UnitTogglePill(speedUnit = speedUnit, onToggle = onToggleUnit)
        }
    }
}

@Composable
private fun ShareSummaryActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .minimumInteractiveComponentSize()
            .testTag("share_result_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.Share,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.action_share_summary),
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun ExportPdfSummaryActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .minimumInteractiveComponentSize()
            .testTag("dashboard_export_pdf_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.PictureAsPdf,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.action_export_pdf_direct),
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun AiAnalyzeSummaryActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalEmerald),
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .minimumInteractiveComponentSize()
            .testTag("dashboard_ai_analyze_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.action_ai_analyze_result),
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun PrimaryTestActionButton(
    uiState: SpeedTestUiState,
    onStartClick: () -> Unit,
    onAbortClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (uiState.isRunning) {
        OutlinedButton(
            onClick = onAbortClick,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalCoral),
            modifier = modifier
                .fillMaxWidth()
                .height(56.dp)
                .minimumInteractiveComponentSize()
                .testTag("abort_test_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.action_abort_test),
                style = MaterialTheme.typography.titleMedium
            )
        }
    } else {
        val isCompleted = uiState is SpeedTestUiState.Completed
        Button(
            onClick = onStartClick,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = ElectricCyan,
                contentColor = CyanDeep
            ),
            modifier = modifier
                .fillMaxWidth()
                .height(56.dp)
                .minimumInteractiveComponentSize()
                .testTag("start_test_button")
        ) {
            Icon(
                imageVector = if (isCompleted) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(
                    if (isCompleted) R.string.action_run_again else R.string.action_start_test
                ),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
private fun SessionDetailStrip(
    uiState: SpeedTestUiState,
    settings: UserSettings,
    recentRecords: List<SpeedTestRecord>,
    onOpenQuickSettings: (() -> Unit)? = null
) {
    val bytesUsed = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.bytesTransferred
        is SpeedTestUiState.TestingUpload -> uiState.bytesTransferred
        is SpeedTestUiState.Completed -> uiState.record.bytesTransferred
        else -> null
    }
    val baseModifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .background(CardElevated)
        .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
    val capText = if (settings.dataCapMb > 0) " • ${settings.dataCapMb}MB cap" else ""
    val isPrivate = !settings.saveHistoryEnabled ||
        (uiState is SpeedTestUiState.Completed && !uiState.savedToHistory)
    val wasCapped = uiState is SpeedTestUiState.Completed && uiState.record.cappedByDataLimit

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = (if (onOpenQuickSettings != null) baseModifier.clickable(onClick = onOpenQuickSettings) else baseModifier)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("session_profile_strip")
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "${settings.testMode.displayName} • ${settings.serverRegion.code} • ${settings.parallelStreams}x / ${settings.testDurationSeconds}s$capText",
                style = MaterialTheme.typography.labelLarge,
                color = SlateMuted,
                modifier = Modifier.weight(1f)
            )
            if (bytesUsed != null && bytesUsed > 0L) {
                val mbUsed = String.format(Locale.US, "%.1f", bytesUsed / 1_000_000.0)
                Text(
                    text = stringResource(R.string.label_data_used_fmt, mbUsed),
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricCyan
                )
            } else if (recentRecords.isNotEmpty()) {
                val last = recentRecords.first()
                val lastDown = SpeedMath.formatSpeedForUnit(last.downloadMbps, settings.speedUnit)
                val unitText = when (settings.speedUnit) {
                    SpeedUnit.MBPS -> stringResource(R.string.unit_mbps)
                    SpeedUnit.MB_PER_SEC -> stringResource(R.string.unit_mb_per_sec)
                    SpeedUnit.GBPS -> stringResource(R.string.unit_gbps)
                }
                Text(
                    text = "Prev: $lastDown $unitText",
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted
                )
            }
        }

        if (isPrivate || wasCapped) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isPrivate) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianBg)
                            .border(1.dp, ElectricCyan.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .testTag("private_mode_badge")
                    ) {
                        Text(
                            text = stringResource(R.string.badge_private_run),
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                }
                if (wasCapped) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianBg)
                            .border(1.dp, AmberPulse.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .testTag("data_cap_hit_badge")
                    ) {
                        Text(
                            text = stringResource(R.string.badge_data_cap_hit),
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberPulse
                        )
                    }
                }
            }
        }
    }
}
