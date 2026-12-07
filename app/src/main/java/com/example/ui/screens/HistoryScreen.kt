package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.export.IspEvidencePdfExporter
import com.example.data.export.SpeedTestShareExporter
import com.example.domain.ai.CalibratedRubricEvaluator
import com.example.domain.ai.DecisionScoringUiState
import com.example.domain.ai.HistorySortOption
import com.example.domain.ai.HistoryVerdictFilter
import com.example.domain.ai.NetworkDecisionEvaluation
import com.example.domain.math.SpeedMath
import com.example.domain.model.HealthStatus
import com.example.domain.model.NetworkHealthLog
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.ui.components.CompactDecisionBadgeRow
import com.example.ui.components.ContextualUpgradeBanner
import com.example.ui.components.DecisionVerdictCard
import com.example.ui.components.IspSlaComplianceCard
import com.example.ui.components.ShareReportBottomSheet
import kotlinx.coroutines.launch
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.CyanDeep
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SurfaceBase
import com.example.ui.viewmodel.HistoryFilter
import com.example.ui.viewmodel.HistoryUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    uiState: HistoryUiState,
    onSelectFilter: (HistoryFilter) -> Unit,
    onDeleteRecord: (Long) -> Unit,
    onClearAll: () -> Unit,
    onNavigateToTest: () -> Unit,
    onRunHealthCheck: () -> Unit = {},
    onOpenPaywall: () -> Unit = {},
    onAiAnalyzeRecord: ((SpeedTestRecord) -> Unit)? = null,
    onAiDraftIspTicket: ((SpeedTestRecord) -> Unit)? = null,
    onSelectVerdictFilter: (HistoryVerdictFilter) -> Unit = {},
    onSelectSort: (HistorySortOption) -> Unit = {},
    onScoreRecordWithGemini: ((SpeedTestRecord) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var selectedRecord by remember { mutableStateOf<SpeedTestRecord?>(null) }
    var shareTargetRecord by remember { mutableStateOf<SpeedTestRecord?>(null) }
    var showClearDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val unitStr = when (uiState.speedUnit) {
        SpeedUnit.MBPS -> stringResource(R.string.unit_mbps)
        SpeedUnit.MB_PER_SEC -> stringResource(R.string.unit_mb_per_sec)
        SpeedUnit.GBPS -> stringResource(R.string.unit_gbps)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val isWide = maxWidth >= 800.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (isWide) 24.dp else 16.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.history_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = InkPrimary
                )
                val hasItemsToClear = if (uiState.selectedFilter == HistoryFilter.WIFI_HEALTH) {
                    uiState.healthLogs.isNotEmpty()
                } else {
                    uiState.records.isNotEmpty()
                }
                if (hasItemsToClear) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (uiState.selectedFilter != HistoryFilter.WIFI_HEALTH && uiState.records.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    if (!uiState.hasProAccess) {
                                        onOpenPaywall()
                                    } else {
                                        scope.launch {
                                            SpeedTestShareExporter.shareHistoryAsCsv(
                                                context = context,
                                                records = uiState.records,
                                                redactSensitiveFields = uiState.redactSensitiveExports
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("export_history_csv_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileDownload,
                                    contentDescription = stringResource(R.string.cd_export_history_csv),
                                    tint = if (uiState.hasProAccess) ElectricCyan else AmberPulse
                                )
                            }
                        }
                        IconButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("clear_history_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = stringResource(R.string.cd_clear_all_records),
                                tint = SlateMuted
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            FilterChipBar(
                selectedFilter = uiState.selectedFilter,
                onSelectFilter = onSelectFilter
            )

            if (uiState.selectedFilter != HistoryFilter.WIFI_HEALTH) {
                Spacer(modifier = Modifier.height(6.dp))
                VerdictFilterChipBar(
                    selectedVerdictFilter = uiState.selectedVerdictFilter,
                    slaDisputeCount = uiState.slaDisputeCount,
                    onSelectVerdictFilter = onSelectVerdictFilter
                )
                Spacer(modifier = Modifier.height(6.dp))
                SortChipBar(
                    selectedSort = uiState.selectedSort,
                    onSelectSort = onSelectSort
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (uiState.selectedFilter == HistoryFilter.WIFI_HEALTH) {
                if (uiState.healthLogs.isEmpty()) {
                    HealthLogEmptyState(
                        onRunCheck = onRunHealthCheck,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        items(uiState.healthLogs, key = { it.id }) { log ->
                            NetworkHealthLogCard(log = log)
                        }
                    }
                }
            } else {
                if (uiState.records.isNotEmpty()) {
                    SummaryAveragesStrip(uiState = uiState, unitStr = unitStr)
                    Spacer(modifier = Modifier.height(10.dp))
                    IspSlaComplianceCard(
                        slaReport = uiState.slaReport,
                        hasProAccess = uiState.hasProAccess,
                        onExportPdf = {
                            scope.launch {
                                IspEvidencePdfExporter.shareHistoryEvidencePdf(
                                    context = context,
                                    records = uiState.records,
                                    slaReport = uiState.slaReport,
                                    redactSensitiveFields = uiState.redactSensitiveExports
                                )
                            }
                        },
                        onUnlockPro = onOpenPaywall
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                if (uiState.records.isEmpty()) {
                    HistoryEmptyState(
                        onGoToTest = onNavigateToTest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
            } else if (isWide) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        modifier = Modifier.weight(1.2f)
                    ) {
                        items(uiState.records, key = { it.id }) { record ->
                            val decision = uiState.decisionsByRecordId[record.id]
                                ?: CalibratedRubricEvaluator.evaluate(
                                    record = record,
                                    promisedDownloadMbps = uiState.ispPromisedDownloadMbps,
                                    slaThresholdPercent = uiState.slaAlertThresholdPercent
                                )
                            HistoryRecordCard(
                                record = record,
                                decision = decision,
                                speedUnit = uiState.speedUnit,
                                unitStr = unitStr,
                                onClick = { selectedRecord = record },
                                onAiAnalyze = onAiAnalyzeRecord?.let { handler -> { handler(record) } }
                            )
                        }
                        if (uiState.hiddenByFreeCapCount > 0) {
                            item(key = "free_history_cap_banner_wide") {
                                ContextualUpgradeBanner(
                                    title = stringResource(R.string.pro_history_cap_title),
                                    body = stringResource(R.string.pro_history_cap_body, uiState.hiddenByFreeCapCount),
                                    onUpgradeClick = onOpenPaywall,
                                    tag = "history_free_cap_banner"
                                )
                            }
                        }
                    }

                    val activeDetail = selectedRecord ?: uiState.records.firstOrNull()
                    if (activeDetail != null) {
                        val detailDecision = uiState.decisionsByRecordId[activeDetail.id]
                            ?: CalibratedRubricEvaluator.evaluate(
                                record = activeDetail,
                                promisedDownloadMbps = uiState.ispPromisedDownloadMbps,
                                slaThresholdPercent = uiState.slaAlertThresholdPercent
                            )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(CardElevated)
                                .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
                                .padding(18.dp)
                        ) {
                            RecordDetailContent(
                                record = activeDetail,
                                decision = detailDecision,
                                scoringState = uiState.scoringState,
                                speedUnit = uiState.speedUnit,
                                unitStr = unitStr,
                                onShare = { shareTargetRecord = activeDetail },
                                onDelete = {
                                    onDeleteRecord(activeDetail.id)
                                    selectedRecord = null
                                },
                                onScoreWithGemini = onScoreRecordWithGemini?.let { handler -> { handler(activeDetail) } },
                                onAiAnalyze = onAiAnalyzeRecord?.let { handler -> { handler(activeDetail) } },
                                onAiDraftTicket = onAiDraftIspTicket?.let { handler -> { handler(activeDetail) } }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    items(uiState.records, key = { it.id }) { record ->
                        val decision = uiState.decisionsByRecordId[record.id]
                            ?: CalibratedRubricEvaluator.evaluate(
                                record = record,
                                promisedDownloadMbps = uiState.ispPromisedDownloadMbps,
                                slaThresholdPercent = uiState.slaAlertThresholdPercent
                            )
                        HistoryRecordCard(
                            record = record,
                            decision = decision,
                            speedUnit = uiState.speedUnit,
                            unitStr = unitStr,
                            onClick = { selectedRecord = record },
                            onAiAnalyze = onAiAnalyzeRecord?.let { handler -> { handler(record) } }
                        )
                    }
                    if (uiState.hiddenByFreeCapCount > 0) {
                        item(key = "free_history_cap_banner") {
                            ContextualUpgradeBanner(
                                title = stringResource(R.string.pro_history_cap_title),
                                body = stringResource(R.string.pro_history_cap_body, uiState.hiddenByFreeCapCount),
                                onUpgradeClick = onOpenPaywall,
                                tag = "history_free_cap_banner"
                            )
                        }
                    }
                }
                }
            }
        }
    }

    val sheetRecord = selectedRecord
    if (sheetRecord != null) {
        val sheetDecision = uiState.decisionsByRecordId[sheetRecord.id]
            ?: CalibratedRubricEvaluator.evaluate(
                record = sheetRecord,
                promisedDownloadMbps = uiState.ispPromisedDownloadMbps,
                slaThresholdPercent = uiState.slaAlertThresholdPercent
            )
        ModalBottomSheet(
            onDismissRequest = { selectedRecord = null },
            containerColor = SurfaceBase,
            contentColor = InkPrimary
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
                    .padding(bottom = 24.dp)
            ) {
                RecordDetailContent(
                    record = sheetRecord,
                    decision = sheetDecision,
                    scoringState = uiState.scoringState,
                    speedUnit = uiState.speedUnit,
                    unitStr = unitStr,
                    onShare = {
                        selectedRecord = null
                        shareTargetRecord = sheetRecord
                    },
                    onDelete = {
                        onDeleteRecord(sheetRecord.id)
                        selectedRecord = null
                    },
                    onScoreWithGemini = onScoreRecordWithGemini?.let { handler ->
                        { handler(sheetRecord) }
                    },
                    onAiAnalyze = onAiAnalyzeRecord?.let { handler ->
                        {
                            selectedRecord = null
                            handler(sheetRecord)
                        }
                    },
                    onAiDraftTicket = onAiDraftIspTicket?.let { handler ->
                        {
                            selectedRecord = null
                            handler(sheetRecord)
                        }
                    }
                )
            }
        }
    }

    val recordToShare = shareTargetRecord
    if (recordToShare != null) {
        ShareReportBottomSheet(
            record = recordToShare,
            unit = uiState.speedUnit,
            onDismiss = { shareTargetRecord = null },
            onShareImage = {
                shareTargetRecord = null
                scope.launch {
                    SpeedTestShareExporter.shareAsImage(
                        context = context,
                        record = recordToShare,
                        unit = uiState.speedUnit,
                        serverRegion = uiState.serverRegion,
                        testMode = uiState.testMode,
                        redactSensitiveFields = uiState.redactSensitiveExports
                    )
                }
            },
            onShareJson = {
                shareTargetRecord = null
                scope.launch {
                    SpeedTestShareExporter.shareAsJson(
                        context = context,
                        record = recordToShare,
                        unit = uiState.speedUnit,
                        serverRegion = uiState.serverRegion,
                        testMode = uiState.testMode,
                        redactSensitiveFields = uiState.redactSensitiveExports
                    )
                }
            },
            onShareCsv = {
                shareTargetRecord = null
                if (!uiState.hasProAccess) {
                    onOpenPaywall()
                } else {
                    scope.launch {
                        SpeedTestShareExporter.shareAsCsv(
                            context = context,
                            record = recordToShare,
                            unit = uiState.speedUnit,
                            serverRegion = uiState.serverRegion,
                            testMode = uiState.testMode,
                            redactSensitiveFields = uiState.redactSensitiveExports
                        )
                    }
                }
            },
            onSharePdf = {
                shareTargetRecord = null
                scope.launch {
                    IspEvidencePdfExporter.shareSingleRunPdf(
                        context = context,
                        record = recordToShare,
                        serverRegion = uiState.serverRegion,
                        testMode = uiState.testMode,
                        promisedDownloadMbps = uiState.ispPromisedDownloadMbps,
                        slaThresholdPercent = uiState.slaAlertThresholdPercent,
                        redactSensitiveFields = uiState.redactSensitiveExports
                    )
                }
            },
            isCsvLocked = !uiState.hasProAccess,
            isPdfLocked = false
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = SurfaceBase,
            titleContentColor = InkPrimary,
            textContentColor = SlateMuted,
            title = { Text(stringResource(R.string.dialog_clear_history_title)) },
            text = { Text(stringResource(R.string.dialog_clear_history_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearAll()
                    },
                    modifier = Modifier.testTag("confirm_clear_history_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_clear_history),
                        color = SignalCoral
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel), color = SlateMuted)
                }
            }
        )
    }
}

@Composable
private fun FilterChipBar(
    selectedFilter: HistoryFilter,
    onSelectFilter: (HistoryFilter) -> Unit
) {
    val items = listOf(
        HistoryFilter.ALL to stringResource(R.string.history_filter_all),
        HistoryFilter.WIFI to stringResource(R.string.history_filter_wifi),
        HistoryFilter.CELLULAR to stringResource(R.string.history_filter_cellular),
        HistoryFilter.BACKGROUND to stringResource(R.string.history_filter_auto),
        HistoryFilter.WIFI_HEALTH to stringResource(R.string.history_filter_health)
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) {
        items.forEach { (filter, label) ->
            val selected = selectedFilter == filter
            FilterChip(
                selected = selected,
                onClick = { onSelectFilter(filter) },
                label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = CardElevated,
                    labelColor = SlateMuted,
                    selectedContainerColor = CardSubtle,
                    selectedLabelColor = ElectricCyan
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = GraphiteBorder,
                    selectedBorderColor = ElectricCyan.copy(alpha = 0.65f)
                ),
                modifier = Modifier.testTag("history_filter_${filter.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun VerdictFilterChipBar(
    selectedVerdictFilter: HistoryVerdictFilter,
    slaDisputeCount: Int,
    onSelectVerdictFilter: (HistoryVerdictFilter) -> Unit
) {
    val slaLabel = if (slaDisputeCount > 0) {
        stringResource(R.string.history_verdict_sla_count_fmt, slaDisputeCount)
    } else {
        stringResource(R.string.history_verdict_sla)
    }
    val items = listOf(
        HistoryVerdictFilter.ALL to stringResource(R.string.history_verdict_all),
        HistoryVerdictFilter.GAMING_READY to stringResource(R.string.history_verdict_gaming),
        HistoryVerdictFilter.CALLS_READY to stringResource(R.string.history_verdict_calls),
        HistoryVerdictFilter.STREAMING_4K_READY to stringResource(R.string.history_verdict_4k),
        HistoryVerdictFilter.SLA_DISPUTE to slaLabel
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) {
        items.forEach { (verdict, label) ->
            val selected = selectedVerdictFilter == verdict
            val isSla = verdict == HistoryVerdictFilter.SLA_DISPUTE
            val selectedAccent = if (isSla) SignalCoral else SignalEmerald
            FilterChip(
                selected = selected,
                onClick = { onSelectVerdictFilter(verdict) },
                label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = SurfaceBase,
                    labelColor = SlateMuted,
                    selectedContainerColor = selectedAccent.copy(alpha = 0.16f),
                    selectedLabelColor = selectedAccent
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = GraphiteBorder,
                    selectedBorderColor = selectedAccent.copy(alpha = 0.65f)
                ),
                modifier = Modifier.testTag("history_verdict_${verdict.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun SortChipBar(
    selectedSort: HistorySortOption,
    onSelectSort: (HistorySortOption) -> Unit
) {
    val items = listOf(
        HistorySortOption.NEWEST to stringResource(R.string.history_sort_newest),
        HistorySortOption.HIGHEST_SCORE to stringResource(R.string.history_sort_highest_score),
        HistorySortOption.LOWEST_SCORE to stringResource(R.string.history_sort_lowest_score),
        HistorySortOption.FASTEST_DOWNLOAD to stringResource(R.string.history_sort_fastest)
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) {
        Text(
            text = stringResource(R.string.history_sort_label),
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
        items.forEach { (sortOption, label) ->
            val selected = selectedSort == sortOption
            FilterChip(
                selected = selected,
                onClick = { onSelectSort(sortOption) },
                label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = SurfaceBase,
                    labelColor = SlateMuted,
                    selectedContainerColor = CardSubtle,
                    selectedLabelColor = ElectricCyan
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = GraphiteBorder,
                    selectedBorderColor = ElectricCyan.copy(alpha = 0.65f)
                ),
                modifier = Modifier.testTag("history_sort_${sortOption.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun SummaryAveragesStrip(
    uiState: HistoryUiState,
    unitStr: String
) {
    val downAvg = SpeedMath.formatSpeedForUnit(uiState.summary.avgDownloadMbps, uiState.speedUnit)
    val upAvg = SpeedMath.formatSpeedForUnit(uiState.summary.avgUploadMbps, uiState.speedUnit)
    val pingAvg = String.format(Locale.US, "%.1f", uiState.summary.avgPingMs)

    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        SummaryItem(
            label = stringResource(R.string.history_avg_down),
            value = "$downAvg $unitStr",
            color = ElectricCyan,
            modifier = Modifier.weight(1f)
        )
        SummaryItem(
            label = stringResource(R.string.history_avg_up),
            value = "$upAvg $unitStr",
            color = SignalEmerald,
            modifier = Modifier.weight(1f)
        )
        SummaryItem(
            label = stringResource(R.string.history_avg_ping),
            value = "$pingAvg ms",
            color = InkPrimary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SummaryItem(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HistoryRecordCard(
    record: SpeedTestRecord,
    decision: NetworkDecisionEvaluation,
    speedUnit: SpeedUnit,
    unitStr: String,
    onClick: () -> Unit,
    onAiAnalyze: (() -> Unit)? = null
) {
    val down = SpeedMath.formatSpeedForUnit(record.downloadMbps, speedUnit)
    val up = SpeedMath.formatSpeedForUnit(record.uploadMbps, speedUnit)
    val ping = String.format(Locale.US, "%.1f", record.pingMs)
    val dateStr = remember(record.timestampMillis) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(record.timestampMillis))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
            .testTag("history_card_${record.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Text(
                    text = record.wifiSsid ?: record.networkType,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (record.bufferbloatGrade != null) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CardSubtle)
                            .border(1.dp, SignalEmerald.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "Bloat ${record.bufferbloatGrade.code}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald
                        )
                    }
                }
                if (record.isBackgroundCheck) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CardSubtle)
                            .border(1.dp, ElectricCyan.copy(alpha = 0.4f), RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.history_badge_auto),
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan
                            )
                        }
                    }
                }
            }
            Text(
                text = dateStr,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = buildString {
                append(record.ispName)
                record.edgeColo?.let { append(" • $it") }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = stringResource(R.string.metric_download),
                    tint = ElectricCyan,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$down $unitStr",
                    style = MaterialTheme.typography.labelLarge,
                    color = InkPrimary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = stringResource(R.string.metric_upload),
                    tint = SignalEmerald,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$up $unitStr",
                    style = MaterialTheme.typography.labelLarge,
                    color = InkPrimary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = stringResource(R.string.metric_ping),
                    tint = SlateMuted,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$ping ms",
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted
                )
            }
            if (onAiAnalyze != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SignalEmerald.copy(alpha = 0.14f))
                        .border(1.dp, SignalEmerald.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .clickable(onClick = onAiAnalyze)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("history_ai_analyze_${record.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = stringResource(R.string.cd_ai_analyze_record),
                        tint = SignalEmerald,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.action_ai_analyze_short),
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalEmerald
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        CompactDecisionBadgeRow(evaluation = decision)
    }
}

@Composable
private fun RecordDetailContent(
    record: SpeedTestRecord,
    decision: NetworkDecisionEvaluation,
    scoringState: DecisionScoringUiState,
    speedUnit: SpeedUnit,
    unitStr: String,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onScoreWithGemini: (() -> Unit)? = null,
    onAiAnalyze: (() -> Unit)? = null,
    onAiDraftTicket: (() -> Unit)? = null
) {
    val down = String.format(
        Locale.US,
        "%.2f",
        SpeedMath.convertMbpsForUnit(record.downloadMbps, speedUnit)
    )
    val up = String.format(
        Locale.US,
        "%.2f",
        SpeedMath.convertMbpsForUnit(record.uploadMbps, speedUnit)
    )
    val ping = String.format(Locale.US, "%.1f", record.pingMs)
    val jitter = String.format(Locale.US, "%.1f", record.jitterMs)
    val mbUsed = String.format(Locale.US, "%.1f", record.bytesTransferred / 1_000_000.0)
    val dateFormatted = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        .format(Date(record.timestampMillis))

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState())
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = record.wifiSsid ?: record.networkType,
                style = MaterialTheme.typography.titleLarge,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onShare,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("share_record_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.cd_share_record),
                        tint = ElectricCyan
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_record_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete_record),
                        tint = SignalCoral
                    )
                }
            }
        }
        DecisionVerdictCard(
            evaluation = decision,
            scoringState = scoringState,
            onScoreWithGemini = onScoreWithGemini,
            onDraftIspTicket = onAiDraftTicket
        )
        DetailRow("Timestamp", dateFormatted)
        DetailRow("Download", "$down $unitStr")
        DetailRow("Upload", "$up $unitStr")
        record.singleStreamDownloadMbps?.let { single ->
            DetailRow("1-Stream Download", "${SpeedMath.formatSpeedForUnit(single, speedUnit)} $unitStr")
        }
        if (record.p50DownloadMbps != null && record.p95DownloadMbps != null) {
            DetailRow(
                "Percentiles (p50 / p95)",
                "${SpeedMath.formatSpeedForUnit(record.p50DownloadMbps, speedUnit)} / ${SpeedMath.formatSpeedForUnit(record.p95DownloadMbps, speedUnit)} $unitStr"
            )
        }
        DetailRow("Idle Ping / Jitter", "$ping ms • ±$jitter ms")
        record.rfc3550JitterMs?.let { rfcJ ->
            val lossStr = record.packetLossPercent?.let { String.format(Locale.US, " • %.1f%% loss", it) } ?: ""
            DetailRow("RFC 3550 Jitter", String.format(Locale.US, "%.1f ms%s", rfcJ, lossStr))
        }
        if (record.loadedDownloadPingMs != null || record.loadedUploadPingMs != null) {
            val dl = record.loadedDownloadPingMs?.let { String.format(Locale.US, "↓%.0f ms", it) } ?: "—"
            val ul = record.loadedUploadPingMs?.let { String.format(Locale.US, "↑%.0f ms", it) } ?: "—"
            DetailRow("Loaded Latency", "$dl • $ul")
        }
        record.bufferbloatGrade?.let { grade ->
            DetailRow("Bufferbloat Grade", "${grade.code} (${grade.title})")
        }
        record.mosScore?.let { mos ->
            DetailRow("Voice/Video MOS", String.format(Locale.US, "%.2f / 4.50", mos))
        }
        DetailRow("ISP", record.ispName)
        DetailRow("Server", record.serverHost)
        record.edgeColo?.let { DetailRow("Edge Node", it) }
        val protoLabel = record.httpProtocol?.uppercase(Locale.US) ?: "HTTP/2"
        DetailRow("Streams / Window", "${record.parallelStreams} $protoLabel • ${record.durationSeconds}s")
        DetailRow("Data Consumed", if (record.cappedByDataLimit) "$mbUsed MB (Capped)" else "$mbUsed MB")
        DetailRow("Trigger", if (record.isBackgroundCheck) "24/7 Scheduled Monitor" else "Manual Run")
        if (onAiAnalyze != null || onAiDraftTicket != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (onAiAnalyze != null) {
                    OutlinedButton(
                        onClick = onAiAnalyze,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalEmerald),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("detail_ai_analyze_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_ai_analyze_short))
                    }
                }
                if (onAiDraftTicket != null) {
                    OutlinedButton(
                        onClick = onAiDraftTicket,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("detail_ai_ticket_button")
                    ) {
                        Text(text = stringResource(R.string.action_ai_draft_ticket_short))
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = SlateMuted)
        Text(text = value, style = MaterialTheme.typography.labelLarge, color = InkPrimary)
    }
}

@Composable
private fun HistoryEmptyState(
    onGoToTest: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(24.dp)
    ) {
        val artDescription = stringResource(R.string.cd_empty_telemetry_art)
        Canvas(
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .height(150.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(SurfaceBase)
                .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
                .semantics { contentDescription = artDescription }
                .testTag("empty_history_canvas_banner")
        ) {
            val w = size.width
            val h = size.height
            val center = Offset(w * 0.5f, h * 0.52f)
            // Subtle telemetry grid
            val gridStepX = w / 8f
            val gridStepY = h / 4f
            for (i in 1..7) {
                drawLine(
                    color = GraphiteBorder.copy(alpha = 0.35f),
                    start = Offset(gridStepX * i, 0f),
                    end = Offset(gridStepX * i, h),
                    strokeWidth = 1f
                )
            }
            for (j in 1..3) {
                drawLine(
                    color = GraphiteBorder.copy(alpha = 0.35f),
                    start = Offset(0f, gridStepY * j),
                    end = Offset(w, gridStepY * j),
                    strokeWidth = 1f
                )
            }
            // Concentric radar rings
            val maxRadius = h * 0.44f
            listOf(1.0f, 0.68f, 0.38f).forEachIndexed { idx, scale ->
                drawCircle(
                    color = ElectricCyan.copy(alpha = 0.14f + idx * 0.12f),
                    radius = maxRadius * scale,
                    center = center,
                    style = Stroke(width = 1.5f)
                )
            }
            // Crisp signal waveform
            val wave = Path().apply {
                moveTo(w * 0.08f, h * 0.66f)
                lineTo(w * 0.24f, h * 0.66f)
                lineTo(w * 0.34f, h * 0.42f)
                lineTo(w * 0.44f, h * 0.72f)
                lineTo(w * 0.54f, h * 0.28f)
                lineTo(w * 0.64f, h * 0.62f)
                lineTo(w * 0.74f, h * 0.48f)
                lineTo(w * 0.92f, h * 0.48f)
            }
            drawPath(
                path = wave,
                brush = Brush.horizontalGradient(listOf(ElectricCyan, SignalEmerald)),
                style = Stroke(width = 3.2f, cap = StrokeCap.Round)
            )
            drawCircle(
                color = SignalEmerald,
                radius = 5.5f,
                center = Offset(w * 0.54f, h * 0.28f)
            )
            drawCircle(
                color = ElectricCyan.copy(alpha = 0.25f),
                radius = 12f,
                center = Offset(w * 0.54f, h * 0.28f)
            )
        }
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = stringResource(R.string.history_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = InkPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.history_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = onGoToTest,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = ElectricCyan,
                contentColor = CyanDeep
            ),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("empty_history_run_test_button")
        ) {
            Text(text = stringResource(R.string.action_go_to_test))
        }
    }
}

@Composable
private fun NetworkHealthLogCard(log: NetworkHealthLog) {
    val dateStr = remember(log.timestampMillis) {
        SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()).format(Date(log.timestampMillis))
    }
    val (statusLabelRes, statusColor) = when (log.healthStatus) {
        HealthStatus.HEALTHY -> R.string.status_health_healthy to SignalEmerald
        HealthStatus.DEGRADED -> R.string.status_health_degraded to AmberPulse
        HealthStatus.METERED_FALLBACK -> R.string.status_health_metered to ElectricCyan
        HealthStatus.OFFLINE -> R.string.status_health_offline to SignalCoral
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("health_log_card_${log.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = log.wifiSsid ?: log.transportType,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusColor.copy(alpha = 0.14f))
                        .border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = stringResource(statusLabelRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
            }
            Text(
                text = dateStr,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = log.notes,
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )

        val metaChips = buildList {
            log.rssiDbm?.let { add("$it dBm") }
            log.linkSpeedMbps?.let { add("$it Mbps PHY") }
            log.frequencyMhz?.let { freq ->
                add(if (freq >= 5925) "6 GHz" else if (freq >= 4900) "5 GHz" else "2.4 GHz")
            }
            log.pingMs?.let { add(String.format(Locale.US, "%.0f ms", it)) }
        }
        if (metaChips.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = metaChips.joinToString("  •  "),
                style = MaterialTheme.typography.labelLarge,
                color = ElectricCyan
            )
        }
    }
}

@Composable
private fun HealthLogEmptyState(
    onRunCheck: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(24.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.NetworkCheck,
            contentDescription = null,
            tint = ElectricCyan,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.history_health_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = InkPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.history_health_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = onRunCheck,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = ElectricCyan,
                contentColor = CyanDeep
            ),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("empty_health_run_check_button")
        ) {
            Text(text = stringResource(R.string.action_run_health_check))
        }
    }
}
