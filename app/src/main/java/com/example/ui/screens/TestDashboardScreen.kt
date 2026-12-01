package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.network.BackendEndpoints
import com.example.domain.math.SpeedMath
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedTestUiState
import com.example.domain.model.SpeedUnit
import com.example.domain.model.UserSettings
import com.example.ui.components.ChartActiveSeries
import com.example.ui.components.MetricTriadRow
import com.example.ui.components.NetworkContextCard
import com.example.ui.components.NetworkSwitchAlertCard
import com.example.ui.components.RealtimeBandwidthChart
import com.example.ui.components.SpeedometerGauge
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
        is SpeedTestUiState.TestingDownload -> stringResource(R.string.phase_download)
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

    val isWarmUp = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.isWarmUp
        is SpeedTestUiState.TestingUpload -> uiState.isWarmUp
        else -> false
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
                        onToggleUnit = onToggleUnit
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    SpeedometerGauge(
                        displaySpeedMbps = gaugeSpeedMbps,
                        unit = settings.speedUnit,
                        phaseLabel = phaseLabel,
                        phaseProgress = phaseProgress,
                        accentColor = accent,
                        isActive = uiState.isRunning,
                        isWarmUp = isWarmUp,
                        peakSpeedMbps = peakGaugeSpeedMbps
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    RealtimeBandwidthChart(
                        downloadSamples = downloadChartSamples,
                        uploadSamples = uploadChartSamples,
                        durationSeconds = settings.testDurationSeconds,
                        unit = settings.speedUnit,
                        activeSeries = activeChartSeries,
                        modifier = Modifier.widthIn(max = 460.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    PrimaryTestActionButton(
                        uiState = uiState,
                        onStartClick = onStartClick,
                        onAbortClick = onAbortClick,
                        modifier = Modifier.widthIn(max = 420.dp)
                    )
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
                        onRequestWifiName = {
                            locationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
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
                    SessionDetailStrip(
                        uiState = uiState,
                        settings = settings,
                        recentRecords = recentRecords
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
                            onToggleUnit = onToggleUnit
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        NetworkContextCard(
                            networkEnv = uiState.networkEnv,
                            edgeMetadata = uiState.edgeMetadata,
                            serverHost = endpoints.hostLabel,
                            onRequestWifiName = {
                                locationLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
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

                        SpeedometerGauge(
                            displaySpeedMbps = gaugeSpeedMbps,
                            unit = settings.speedUnit,
                            phaseLabel = phaseLabel,
                            phaseProgress = phaseProgress,
                            accentColor = accent,
                            isActive = uiState.isRunning,
                            isWarmUp = isWarmUp,
                            peakSpeedMbps = peakGaugeSpeedMbps
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        RealtimeBandwidthChart(
                            downloadSamples = downloadChartSamples,
                            uploadSamples = uploadChartSamples,
                            durationSeconds = settings.testDurationSeconds,
                            unit = settings.speedUnit,
                            activeSeries = activeChartSeries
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
                        SessionDetailStrip(
                            uiState = uiState,
                            settings = settings,
                            recentRecords = recentRecords
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        PrimaryTestActionButton(
                            uiState = uiState,
                            onStartClick = onStartClick,
                            onAbortClick = onAbortClick
                        )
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
}

@Composable
private fun DashboardHeader(
    isConnected: Boolean,
    isMetered: Boolean,
    speedUnit: SpeedUnit,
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
        UnitTogglePill(speedUnit = speedUnit, onToggle = onToggleUnit)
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
    recentRecords: List<SpeedTestRecord>
) {
    val bytesUsed = when (uiState) {
        is SpeedTestUiState.TestingDownload -> uiState.bytesTransferred
        is SpeedTestUiState.TestingUpload -> uiState.bytesTransferred
        is SpeedTestUiState.Completed -> uiState.record.bytesTransferred
        else -> null
    }
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = stringResource(
                R.string.label_streams_summary,
                settings.parallelStreams,
                settings.testDurationSeconds
            ),
            style = MaterialTheme.typography.labelLarge,
            color = SlateMuted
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
            val lastDown = String.format(
                Locale.US,
                "%.1f",
                SpeedMath.convertMbpsForUnit(last.downloadMbps, settings.speedUnit)
            )
            val unitText = if (settings.speedUnit == SpeedUnit.MBPS) {
                stringResource(R.string.unit_mbps)
            } else {
                stringResource(R.string.unit_mb_per_sec)
            }
            Text(
                text = "Prev: $lastDown $unitText",
                style = MaterialTheme.typography.labelLarge,
                color = SlateMuted
            )
        }
    }
}
