package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.math.SpeedMath
import com.example.domain.model.LatencySample
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedUnit
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateDim
import com.example.ui.theme.SlateMuted
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

enum class ChartActiveSeries {
    NONE,
    DOWNLOAD,
    UPLOAD
}

enum class TelemetryChartMode {
    THROUGHPUT,
    LATENCY_BLOAT
}

/**
 * Dual-mode real-time telemetry Compose chart supporting:
 * 1) Throughput mode: Download (Cyan) & Upload (Emerald) monotone cubic curves with warm-up zone.
 * 2) Latency & Bloat mode: Idle ping baseline + live loaded Download/Upload RTT oscilloscope.
 */
@Composable
fun RealtimeBandwidthChart(
    downloadSamples: List<SpeedSample>,
    uploadSamples: List<SpeedSample>,
    durationSeconds: Int,
    unit: SpeedUnit,
    activeSeries: ChartActiveSeries,
    warmUpMillis: Long = 1_500L,
    idlePingMs: Double? = null,
    pingProbeSamples: List<LatencySample> = emptyList(),
    loadedDownloadLatencySamples: List<LatencySample> = emptyList(),
    loadedUploadLatencySamples: List<LatencySample> = emptyList(),
    initialMode: TelemetryChartMode = TelemetryChartMode.THROUGHPUT,
    modifier: Modifier = Modifier
) {
    val unitStr = when (unit) {
        SpeedUnit.MBPS -> stringResource(R.string.unit_mbps)
        SpeedUnit.MB_PER_SEC -> stringResource(R.string.unit_mb_per_sec)
        SpeedUnit.GBPS -> stringResource(R.string.unit_gbps)
    }
    val chartCd = stringResource(R.string.cd_realtime_bandwidth_chart)

    var chartMode by remember(initialMode) { mutableStateOf(initialMode) }

    // Interactive scrubber position in [0f, 1f] of the plotted X axis (null = live/unscrubbed)
    var scrubFraction by remember { mutableStateOf<Float?>(null) }

    // Clear manual scrubber when switching mode or starting a fresh test
    LaunchedEffect(activeSeries, chartMode, downloadSamples.isEmpty() && uploadSamples.isEmpty()) {
        if (downloadSamples.isEmpty() && uploadSamples.isEmpty()) {
            scrubFraction = null
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "live_head_pulse")
    val pulseRadiusScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 2.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_radius"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val maxDurationMs = remember(downloadSamples, uploadSamples, durationSeconds) {
        val sampleMax = max(
            downloadSamples.maxOfOrNull { it.elapsedMs } ?: 0L,
            uploadSamples.maxOfOrNull { it.elapsedMs } ?: 0L
        )
        max(durationSeconds * 1_000L, sampleMax).coerceAtLeast(1_000L)
    }

    val convertedDown = remember(downloadSamples, unit) {
        downloadSamples.map { it.elapsedMs to SpeedMath.convertMbpsForUnit(it.mbps, unit) }
    }
    val convertedUp = remember(uploadSamples, unit) {
        uploadSamples.map { it.elapsedMs to SpeedMath.convertMbpsForUnit(it.mbps, unit) }
    }

    val rawPeakValue = remember(convertedDown, convertedUp) {
        max(
            convertedDown.maxOfOrNull { it.second } ?: 0.0,
            convertedUp.maxOfOrNull { it.second } ?: 0.0
        )
    }
    val yCeiling = remember(rawPeakValue, unit) {
        val floorVal = when (unit) {
            SpeedUnit.MBPS -> 20.0
            SpeedUnit.MB_PER_SEC -> 4.0
            SpeedUnit.GBPS -> 0.1
        }
        computeNiceAxisMax(rawPeakValue, minFloor = floorVal)
    }

    val scrubElapsedMs = scrubFraction?.let { frac ->
        (frac.coerceIn(0f, 1f) * maxDurationMs.toFloat()).toLong()
    }
    val scrubbedDown = remember(convertedDown, scrubElapsedMs) {
        scrubElapsedMs?.let { nearestSampleValue(convertedDown, it) }
    }
    val scrubbedUp = remember(convertedUp, scrubElapsedMs) {
        scrubElapsedMs?.let { nearestSampleValue(convertedUp, it) }
    }

    val latestDown = convertedDown.lastOrNull()?.second
    val latestUp = convertedUp.lastOrNull()?.second
    val peakDown = convertedDown.maxOfOrNull { it.second }
    val peakUp = convertedUp.maxOfOrNull { it.second }

    val textMeasurer = rememberTextMeasurer()
    val axisTextStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 10.sp,
            color = SlateMuted
        )
    }
    val warmUpTextStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            color = SlateDim
        )
    }

    val stateSummary = buildString {
        append("Download ")
        append(latestDown?.let { String.format(Locale.US, "%.1f", it) } ?: "none")
        append(" ")
        append(unitStr)
        append(", Upload ")
        append(latestUp?.let { String.format(Locale.US, "%.1f", it) } ?: "none")
        append(" ")
        append(unitStr)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("realtime_bandwidth_chart")
            .semantics {
                contentDescription = chartCd
                stateDescription = stateSummary
            }
    ) {
        // Header row: title + mode-specific live legend badges
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (chartMode == TelemetryChartMode.THROUGHPUT) {
                    stringResource(R.string.chart_live_title)
                } else {
                    stringResource(R.string.chart_latency_title)
                },
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (chartMode == TelemetryChartMode.THROUGHPUT) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SeriesLegendPill(
                        label = stringResource(R.string.chart_legend_down),
                        value = if (scrubElapsedMs != null) scrubbedDown else (latestDown ?: peakDown),
                        unitStr = unitStr,
                        color = ElectricCyan,
                        active = activeSeries == ChartActiveSeries.DOWNLOAD
                    )
                    SeriesLegendPill(
                        label = stringResource(R.string.chart_legend_up),
                        value = if (scrubElapsedMs != null) scrubbedUp else (latestUp ?: peakUp),
                        unitStr = unitStr,
                        color = SignalEmerald,
                        active = activeSeries == ChartActiveSeries.UPLOAD
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SeriesLegendPill(
                        label = stringResource(R.string.chart_legend_idle_ping),
                        value = idlePingMs,
                        unitStr = stringResource(R.string.unit_ms),
                        color = AmberPulse,
                        active = false
                    )
                    SeriesLegendPill(
                        label = stringResource(R.string.chart_legend_loaded_down),
                        value = loadedDownloadLatencySamples.lastOrNull()?.rttMs,
                        unitStr = stringResource(R.string.unit_ms),
                        color = ElectricCyan,
                        active = activeSeries == ChartActiveSeries.DOWNLOAD
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Dual-mode segmented switcher (Throughput vs. Latency & Bloat)
        ChartModeSegmentedBar(
            selectedMode = chartMode,
            onSelectMode = { next ->
                chartMode = next
                scrubFraction = null
            }
        )

        if (chartMode == TelemetryChartMode.LATENCY_BLOAT) {
            Spacer(modifier = Modifier.height(8.dp))
            LatencyOscilloscopePlot(
                idlePingMs = idlePingMs,
                pingProbeSamples = pingProbeSamples,
                loadedDownloadSamples = loadedDownloadLatencySamples,
                loadedUploadSamples = loadedUploadLatencySamples,
                durationSeconds = durationSeconds,
                activeSeries = activeSeries,
                scrubFraction = scrubFraction,
                onScrubChange = { scrubFraction = it },
                pulseRadiusScale = pulseRadiusScale,
                pulseAlpha = pulseAlpha
            )
            return@Column
        }

        // Interactive crosshair tooltip strip (visible while inspecting a point)
        if (scrubElapsedMs != null && (convertedDown.isNotEmpty() || convertedUp.isNotEmpty())) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(CardSubtle)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("chart_tooltip_strip")
            ) {
                Text(
                    text = String.format(Locale.US, "t = %.1fs", scrubElapsedMs / 1_000.0),
                    style = MaterialTheme.typography.labelSmall,
                    color = InkPrimary
                )
                val fmt = if (unit == SpeedUnit.GBPS) "%.2f" else "%.1f"
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    scrubbedDown?.let { value ->
                        Text(
                            text = String.format(Locale.US, "↓ $fmt %s", value, unitStr),
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                    scrubbedUp?.let { value ->
                        Text(
                            text = String.format(Locale.US, "↑ $fmt %s", value, unitStr),
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val hasAnyData = convertedDown.isNotEmpty() || convertedUp.isNotEmpty()
        val warmUpLabel = stringResource(R.string.chart_warmup_label)

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ObsidianBg.copy(alpha = 0.65f))
                .border(1.dp, GraphiteBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
        ) {
            val leftAxisPadDp = 42.dp
            val rightPadDp = 12.dp
            val topPadDp = 12.dp
            val bottomAxisPadDp = 22.dp

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(hasAnyData) {
                        if (!hasAnyData) return@pointerInput
                        detectTapGestures { offset ->
                            val leftPx = leftAxisPadDp.toPx()
                            val plotW = (size.width - leftPx - rightPadDp.toPx()).coerceAtLeast(1f)
                            val frac = ((offset.x - leftPx) / plotW).coerceIn(0f, 1f)
                            // Tap near the same position dismisses the crosshair; otherwise snaps
                            val currentScrub = scrubFraction
                            scrubFraction = if (currentScrub != null && abs(currentScrub - frac) < 0.05f) {
                                null
                            } else {
                                frac
                            }
                        }
                    }
                    .pointerInput(hasAnyData) {
                        if (!hasAnyData) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val leftPx = leftAxisPadDp.toPx()
                                val plotW = (size.width - leftPx - rightPadDp.toPx()).coerceAtLeast(1f)
                                scrubFraction = ((offset.x - leftPx) / plotW).coerceIn(0f, 1f)
                            },
                            onHorizontalDrag = { change, _ ->
                                val leftPx = leftAxisPadDp.toPx()
                                val plotW = (size.width - leftPx - rightPadDp.toPx()).coerceAtLeast(1f)
                                scrubFraction = ((change.position.x - leftPx) / plotW).coerceIn(0f, 1f)
                            }
                        )
                    }
            ) {
                val leftPx = leftAxisPadDp.toPx()
                val rightPx = size.width - rightPadDp.toPx()
                val topPx = topPadDp.toPx()
                val bottomPx = size.height - bottomAxisPadDp.toPx()
                val plotWidth = (rightPx - leftPx).coerceAtLeast(1f)
                val plotHeight = (bottomPx - topPx).coerceAtLeast(1f)

                val gridDash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                // 1. Horizontal Cartesian gridlines + Y-axis labels (4 intervals)
                val yTicks = 4
                for (i in 0..yTicks) {
                    val frac = i.toFloat() / yTicks.toFloat()
                    val y = bottomPx - frac * plotHeight
                    drawLine(
                        color = GraphiteBorder.copy(alpha = if (i == 0) 0.9f else 0.55f),
                        start = Offset(leftPx, y),
                        end = Offset(rightPx, y),
                        strokeWidth = if (i == 0) 1.dp.toPx() else 0.8.dp.toPx(),
                        pathEffect = if (i == 0) null else gridDash
                    )
                    val tickVal = yCeiling * frac
                    val label = formatAxisValue(tickVal)
                    val measured = textMeasurer.measure(label, style = axisTextStyle)
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(
                            x = (leftPx - measured.size.width - 6.dp.toPx()).coerceAtLeast(2f),
                            y = (y - measured.size.height / 2f).coerceIn(0f, size.height - measured.size.height)
                        )
                    )
                }

                // 2. Vertical time gridlines + X-axis labels
                val xTicks = 4
                for (i in 0..xTicks) {
                    val frac = i.toFloat() / xTicks.toFloat()
                    val x = leftPx + frac * plotWidth
                    if (i in 1 until xTicks) {
                        drawLine(
                            color = GraphiteBorder.copy(alpha = 0.35f),
                            start = Offset(x, topPx),
                            end = Offset(x, bottomPx),
                            strokeWidth = 0.8.dp.toPx(),
                            pathEffect = gridDash
                        )
                    }
                    val sec = (maxDurationMs / 1_000.0) * frac
                    val label = if (sec == 0.0) "0s" else String.format(Locale.US, "%.0fs", sec)
                    val measured = textMeasurer.measure(label, style = axisTextStyle)
                    val textX = when (i) {
                        0 -> leftPx
                        xTicks -> (rightPx - measured.size.width).coerceAtLeast(leftPx)
                        else -> (x - measured.size.width / 2f).coerceIn(leftPx, rightPx - measured.size.width)
                    }
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(x = textX, y = bottomPx + 4.dp.toPx())
                    )
                }

                // 3. TCP slow-start warm-up shaded region (0 .. warmUpMillis)
                if (hasAnyData && warmUpMillis in 1L until maxDurationMs) {
                    val warmFrac = (warmUpMillis.toFloat() / maxDurationMs.toFloat()).coerceIn(0f, 1f)
                    val warmX = leftPx + warmFrac * plotWidth
                    drawRect(
                        color = SlateDim.copy(alpha = 0.08f),
                        topLeft = Offset(leftPx, topPx),
                        size = Size(width = warmX - leftPx, height = plotHeight)
                    )
                    drawLine(
                        color = SlateDim.copy(alpha = 0.45f),
                        start = Offset(warmX, topPx),
                        end = Offset(warmX, bottomPx),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                    )
                    val warmMeasured = textMeasurer.measure(warmUpLabel, style = warmUpTextStyle)
                    if (warmX + 4.dp.toPx() + warmMeasured.size.width < rightPx) {
                        drawText(
                            textLayoutResult = warmMeasured,
                            topLeft = Offset(x = warmX + 4.dp.toPx(), y = topPx + 2.dp.toPx())
                        )
                    }
                }

                // 4. Plot Download series (Cyan)
                if (convertedDown.isNotEmpty()) {
                    drawSeriesCurve(
                        points = convertedDown,
                        maxDurationMs = maxDurationMs,
                        yCeiling = yCeiling,
                        leftPx = leftPx,
                        topPx = topPx,
                        plotWidth = plotWidth,
                        plotHeight = plotHeight,
                        bottomPx = bottomPx,
                        lineColor = ElectricCyan,
                        isLiveHead = activeSeries == ChartActiveSeries.DOWNLOAD,
                        pulseScale = pulseRadiusScale,
                        pulseAlpha = pulseAlpha
                    )
                }

                // 5. Plot Upload series (Emerald)
                if (convertedUp.isNotEmpty()) {
                    drawSeriesCurve(
                        points = convertedUp,
                        maxDurationMs = maxDurationMs,
                        yCeiling = yCeiling,
                        leftPx = leftPx,
                        topPx = topPx,
                        plotWidth = plotWidth,
                        plotHeight = plotHeight,
                        bottomPx = bottomPx,
                        lineColor = SignalEmerald,
                        isLiveHead = activeSeries == ChartActiveSeries.UPLOAD,
                        pulseScale = pulseRadiusScale,
                        pulseAlpha = pulseAlpha
                    )
                }

                // 6. Interactive crosshair & snapped series points
                val activeScrub = scrubFraction
                if (activeScrub != null && hasAnyData) {
                    val scrubX = leftPx + activeScrub.coerceIn(0f, 1f) * plotWidth
                    drawLine(
                        color = InkPrimary.copy(alpha = 0.6f),
                        start = Offset(scrubX, topPx),
                        end = Offset(scrubX, bottomPx),
                        strokeWidth = 1.2.dp.toPx()
                    )
                    scrubbedDown?.let { v ->
                        val y = bottomPx - ((v / yCeiling).toFloat().coerceIn(0f, 1f) * plotHeight)
                        drawCircle(color = ElectricCyan.copy(alpha = 0.3f), radius = 7.dp.toPx(), center = Offset(scrubX, y))
                        drawCircle(color = ElectricCyan, radius = 3.5.dp.toPx(), center = Offset(scrubX, y))
                    }
                    scrubbedUp?.let { v ->
                        val y = bottomPx - ((v / yCeiling).toFloat().coerceIn(0f, 1f) * plotHeight)
                        drawCircle(color = SignalEmerald.copy(alpha = 0.3f), radius = 7.dp.toPx(), center = Offset(scrubX, y))
                        drawCircle(color = SignalEmerald, radius = 3.5.dp.toPx(), center = Offset(scrubX, y))
                    }
                }
            }

            if (!hasAnyData) {
                Text(
                    text = stringResource(R.string.chart_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateDim,
                    modifier = Modifier.padding(horizontal = 36.dp)
                )
            }
        }
    }
}

@Composable
private fun ChartModeSegmentedBar(
    selectedMode: TelemetryChartMode,
    onSelectMode: (TelemetryChartMode) -> Unit
) {
    val throughputCd = stringResource(R.string.cd_chart_mode_throughput)
    val latencyCd = stringResource(R.string.cd_chart_mode_latency)
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg.copy(alpha = 0.72f))
            .border(1.dp, GraphiteBorder.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .padding(3.dp)
    ) {
        ChartModeSegmentPill(
            label = stringResource(R.string.chart_mode_throughput),
            selected = selectedMode == TelemetryChartMode.THROUGHPUT,
            accent = ElectricCyan,
            cd = throughputCd,
            tag = "chart_mode_throughput_tab",
            onClick = { onSelectMode(TelemetryChartMode.THROUGHPUT) },
            modifier = Modifier.weight(1f)
        )
        ChartModeSegmentPill(
            label = stringResource(R.string.chart_mode_latency),
            selected = selectedMode == TelemetryChartMode.LATENCY_BLOAT,
            accent = AmberPulse,
            cd = latencyCd,
            tag = "chart_mode_latency_tab",
            onClick = { onSelectMode(TelemetryChartMode.LATENCY_BLOAT) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ChartModeSegmentPill(
    label: String,
    selected: Boolean,
    accent: Color,
    cd: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) accent.copy(alpha = 0.45f) else Color.Transparent,
                shape = RoundedCornerShape(9.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(tag)
            .semantics { contentDescription = cd }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) accent else SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SeriesLegendPill(
    label: String,
    value: Double?,
    unitStr: String,
    color: Color,
    active: Boolean
) {
    val valueText = value?.let {
        if (unitStr == "Gbps") String.format(Locale.US, "%.2f", it) else String.format(Locale.US, "%.1f", it)
    } ?: "—"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) color.copy(alpha = 0.14f) else Color.Transparent)
            .padding(horizontal = if (active) 7.dp else 2.dp, vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = "$label $valueText",
            style = MaterialTheme.typography.labelSmall,
            color = if (active) color else InkPrimary,
            maxLines = 1
        )
        if (value != null) {
            Spacer(modifier = Modifier.width(2.dp))
            Text(
                text = unitStr,
                style = MaterialTheme.typography.labelSmall,
                color = SlateDim,
                maxLines = 1
            )
        }
    }
}

private fun DrawScope.drawSeriesCurve(
    points: List<Pair<Long, Double>>,
    maxDurationMs: Long,
    yCeiling: Double,
    leftPx: Float,
    topPx: Float,
    plotWidth: Float,
    plotHeight: Float,
    bottomPx: Float,
    lineColor: Color,
    isLiveHead: Boolean,
    pulseScale: Float,
    pulseAlpha: Float
) {
    if (points.isEmpty()) return

    val coords = points.map { (elapsedMs, value) ->
        val xFrac = (elapsedMs.toFloat() / maxDurationMs.toFloat()).coerceIn(0f, 1f)
        val yFrac = (value / yCeiling).toFloat().coerceIn(0f, 1f)
        Offset(
            x = leftPx + xFrac * plotWidth,
            y = bottomPx - yFrac * plotHeight
        )
    }

    if (coords.size == 1) {
        val pt = coords.first()
        drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = pt)
        return
    }

    val linePath = Path().apply {
        moveTo(coords.first().x, coords.first().y)
        for (i in 0 until coords.size - 1) {
            val p0 = coords[i]
            val p1 = coords[i + 1]
            val midX = (p0.x + p1.x) * 0.5f
            cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
        }
    }

    val fillPath = Path().apply {
        addPath(linePath)
        lineTo(coords.last().x, bottomPx)
        lineTo(coords.first().x, bottomPx)
        close()
    }

    drawPath(
        path = fillPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                lineColor.copy(alpha = 0.26f),
                lineColor.copy(alpha = 0.02f),
                Color.Transparent
            ),
            startY = topPx,
            endY = bottomPx
        )
    )

    drawPath(
        path = linePath,
        color = lineColor,
        style = Stroke(
            width = 2.4.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )

    val head = coords.last()
    if (isLiveHead) {
        drawCircle(
            color = lineColor.copy(alpha = pulseAlpha),
            radius = 5.5.dp.toPx() * pulseScale,
            center = head
        )
        drawCircle(
            color = InkPrimary,
            radius = 3.2.dp.toPx(),
            center = head
        )
    } else {
        drawCircle(
            color = lineColor,
            radius = 2.8.dp.toPx(),
            center = head
        )
    }
}

internal fun computeNiceAxisMax(peakValue: Double, minFloor: Double = 20.0): Double {
    val target = max(peakValue * 1.15, minFloor)
    val exponent = floor(log10(target))
    val magnitude = 10.0.pow(exponent)
    val normalized = target / magnitude
    val niceNormalized = when {
        normalized <= 1.0 -> 1.0
        normalized <= 2.0 -> 2.0
        normalized <= 2.5 -> 2.5
        normalized <= 5.0 -> 5.0
        else -> 10.0
    }
    return ceil(niceNormalized * magnitude)
}

internal fun nearestSampleValue(
    series: List<Pair<Long, Double>>,
    targetElapsedMs: Long
): Double? {
    if (series.isEmpty()) return null
    val first = series.first()
    val last = series.last()
    if (targetElapsedMs < first.first - 500L || targetElapsedMs > last.first + 500L) {
        return null
    }
    return series.minByOrNull { abs(it.first - targetElapsedMs) }?.second
}

private fun formatAxisValue(value: Double): String = when {
    value >= 10.0 -> String.format(Locale.US, "%.0f", value)
    value == 0.0 -> "0"
    value < 1.0 -> String.format(Locale.US, "%.2f", value)
    else -> String.format(Locale.US, "%.1f", value)
}
