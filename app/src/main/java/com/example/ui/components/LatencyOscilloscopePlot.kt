package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.LatencySample
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateDim
import com.example.ui.theme.SlateMuted
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Interactive Latency & Bufferbloat oscilloscope plotting the dashed Idle Ping baseline,
 * live idle Ping probes (Amber), and live Loaded Download (Cyan) & Loaded Upload (Emerald)
 * RTT traces with subtle severe-bloat severity zone shading and tap/drag crosshair scrubbing.
 */
@Composable
internal fun LatencyOscilloscopePlot(
    idlePingMs: Double?,
    pingProbeSamples: List<LatencySample>,
    loadedDownloadSamples: List<LatencySample>,
    loadedUploadSamples: List<LatencySample>,
    durationSeconds: Int,
    activeSeries: ChartActiveSeries,
    scrubFraction: Float?,
    onScrubChange: (Float?) -> Unit,
    pulseRadiusScale: Float,
    pulseAlpha: Float,
    modifier: Modifier = Modifier
) {
    val idlePoints = remember(pingProbeSamples) {
        pingProbeSamples.map { it.elapsedMs to it.rttMs }
    }
    val downPoints = remember(loadedDownloadSamples) {
        loadedDownloadSamples.map { it.elapsedMs to it.rttMs }
    }
    val upPoints = remember(loadedUploadSamples) {
        loadedUploadSamples.map { it.elapsedMs to it.rttMs }
    }

    val hasAnyData = idlePoints.isNotEmpty() || downPoints.isNotEmpty() || upPoints.isNotEmpty() || idlePingMs != null

    val maxDurationMs = remember(idlePoints, downPoints, upPoints, durationSeconds) {
        val sampleMax = max(
            idlePoints.maxOfOrNull { it.first } ?: 0L,
            max(
                downPoints.maxOfOrNull { it.first } ?: 0L,
                upPoints.maxOfOrNull { it.first } ?: 0L
            )
        )
        max(durationSeconds * 1_000L, sampleMax).coerceAtLeast(1_000L)
    }

    val peakRtt = remember(idlePingMs, idlePoints, downPoints, upPoints) {
        listOfNotNull(
            idlePingMs,
            idlePoints.maxOfOrNull { it.second },
            downPoints.maxOfOrNull { it.second },
            upPoints.maxOfOrNull { it.second }
        ).maxOrNull() ?: 0.0
    }
    val yCeiling = remember(peakRtt) {
        computeNiceAxisMax(peakRtt, minFloor = 50.0)
    }

    val scrubElapsedMs = scrubFraction?.let { frac ->
        (frac.coerceIn(0f, 1f) * maxDurationMs.toFloat()).toLong()
    }
    val scrubbedDownRtt = remember(downPoints, scrubElapsedMs) {
        scrubElapsedMs?.let { nearestSampleValue(downPoints, it) }
    }
    val scrubbedUpRtt = remember(upPoints, scrubElapsedMs) {
        scrubElapsedMs?.let { nearestSampleValue(upPoints, it) }
    }
    val scrubbedIdleRtt = remember(idlePoints, scrubElapsedMs) {
        scrubElapsedMs?.let { nearestSampleValue(idlePoints, it) }
    }

    val textMeasurer = rememberTextMeasurer()
    val axisTextStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 10.sp,
            color = SlateMuted
        )
    }
    val baselineTextStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            color = AmberPulse
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (scrubElapsedMs != null && hasAnyData) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    (scrubbedIdleRtt ?: idlePingMs)?.let { v ->
                        Text(
                            text = String.format(Locale.US, "Idle %.0fms", v),
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberPulse
                        )
                    }
                    scrubbedDownRtt?.let { v ->
                        Text(
                            text = String.format(Locale.US, "↓ %.0fms", v),
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                    scrubbedUpRtt?.let { v ->
                        Text(
                            text = String.format(Locale.US, "↑ %.0fms", v),
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ObsidianBg.copy(alpha = 0.65f))
                .border(1.dp, GraphiteBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                .testTag("latency_oscilloscope_canvas")
        ) {
            val leftAxisPadDp = 44.dp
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
                            val current = scrubFraction
                            onScrubChange(
                                if (current != null && abs(current - frac) < 0.05f) null else frac
                            )
                        }
                    }
                    .pointerInput(hasAnyData) {
                        if (!hasAnyData) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val leftPx = leftAxisPadDp.toPx()
                                val plotW = (size.width - leftPx - rightPadDp.toPx()).coerceAtLeast(1f)
                                onScrubChange(((offset.x - leftPx) / plotW).coerceIn(0f, 1f))
                            },
                            onHorizontalDrag = { change, _ ->
                                val leftPx = leftAxisPadDp.toPx()
                                val plotW = (size.width - leftPx - rightPadDp.toPx()).coerceAtLeast(1f)
                                onScrubChange(((change.position.x - leftPx) / plotW).coerceIn(0f, 1f))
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

                // 1. Subtle high-bloat danger band (> idle + 60ms)
                if (idlePingMs != null && idlePingMs.isFinite() && (idlePingMs + 60.0) < yCeiling) {
                    val thresholdFrac = ((idlePingMs + 60.0) / yCeiling).toFloat().coerceIn(0f, 1f)
                    val thresholdY = bottomPx - thresholdFrac * plotHeight
                    if (thresholdY > topPx) {
                        drawRect(
                            color = SignalCoral.copy(alpha = 0.06f),
                            topLeft = Offset(leftPx, topPx),
                            size = Size(width = plotWidth, height = thresholdY - topPx)
                        )
                    }
                }

                // 2. Horizontal Cartesian gridlines + ms Y-axis labels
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
                    val label = if (tickVal == 0.0) "0" else String.format(Locale.US, "%.0fms", tickVal)
                    val measured = textMeasurer.measure(label, style = axisTextStyle)
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(
                            x = (leftPx - measured.size.width - 5.dp.toPx()).coerceAtLeast(2f),
                            y = (y - measured.size.height / 2f).coerceIn(0f, size.height - measured.size.height)
                        )
                    )
                }

                // 3. Vertical time gridlines + X-axis labels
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

                // 4. Dashed Idle Ping baseline reference line
                if (idlePingMs != null && idlePingMs.isFinite() && idlePingMs >= 0.0) {
                    val yFrac = (idlePingMs / yCeiling).toFloat().coerceIn(0f, 1f)
                    val baseY = bottomPx - yFrac * plotHeight
                    drawLine(
                        color = AmberPulse.copy(alpha = 0.7f),
                        start = Offset(leftPx, baseY),
                        end = Offset(rightPx, baseY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                    val baseLabel = String.format(Locale.US, "Idle %.0fms", idlePingMs)
                    val measured = textMeasurer.measure(baseLabel, style = baselineTextStyle)
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(
                            x = (rightPx - measured.size.width - 4.dp.toPx()).coerceAtLeast(leftPx),
                            y = (baseY - measured.size.height - 2.dp.toPx()).coerceAtLeast(topPx)
                        )
                    )
                }

                // 5. Idle Ping probe scatter/polyline (Amber)
                if (idlePoints.isNotEmpty()) {
                    drawLatencySeries(
                        points = idlePoints,
                        maxDurationMs = maxDurationMs,
                        yCeiling = yCeiling,
                        leftPx = leftPx,
                        plotWidth = plotWidth,
                        plotHeight = plotHeight,
                        bottomPx = bottomPx,
                        color = AmberPulse,
                        isLiveHead = activeSeries == ChartActiveSeries.NONE && downPoints.isEmpty() && upPoints.isEmpty(),
                        pulseScale = pulseRadiusScale,
                        pulseAlpha = pulseAlpha
                    )
                }

                // 6. Loaded Download RTT curve (Cyan)
                if (downPoints.isNotEmpty()) {
                    drawLatencySeries(
                        points = downPoints,
                        maxDurationMs = maxDurationMs,
                        yCeiling = yCeiling,
                        leftPx = leftPx,
                        plotWidth = plotWidth,
                        plotHeight = plotHeight,
                        bottomPx = bottomPx,
                        color = ElectricCyan,
                        isLiveHead = activeSeries == ChartActiveSeries.DOWNLOAD,
                        pulseScale = pulseRadiusScale,
                        pulseAlpha = pulseAlpha
                    )
                }

                // 7. Loaded Upload RTT curve (Emerald)
                if (upPoints.isNotEmpty()) {
                    drawLatencySeries(
                        points = upPoints,
                        maxDurationMs = maxDurationMs,
                        yCeiling = yCeiling,
                        leftPx = leftPx,
                        plotWidth = plotWidth,
                        plotHeight = plotHeight,
                        bottomPx = bottomPx,
                        color = SignalEmerald,
                        isLiveHead = activeSeries == ChartActiveSeries.UPLOAD,
                        pulseScale = pulseRadiusScale,
                        pulseAlpha = pulseAlpha
                    )
                }

                // 8. Interactive crosshair
                if (scrubFraction != null && hasAnyData) {
                    val scrubX = leftPx + scrubFraction.coerceIn(0f, 1f) * plotWidth
                    drawLine(
                        color = InkPrimary.copy(alpha = 0.6f),
                        start = Offset(scrubX, topPx),
                        end = Offset(scrubX, bottomPx),
                        strokeWidth = 1.2.dp.toPx()
                    )
                    scrubbedDownRtt?.let { v ->
                        val y = bottomPx - ((v / yCeiling).toFloat().coerceIn(0f, 1f) * plotHeight)
                        drawCircle(color = ElectricCyan, radius = 3.5.dp.toPx(), center = Offset(scrubX, y))
                    }
                    scrubbedUpRtt?.let { v ->
                        val y = bottomPx - ((v / yCeiling).toFloat().coerceIn(0f, 1f) * plotHeight)
                        drawCircle(color = SignalEmerald, radius = 3.5.dp.toPx(), center = Offset(scrubX, y))
                    }
                }
            }

            if (!hasAnyData) {
                Text(
                    text = stringResource(R.string.chart_latency_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateDim,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        }
    }
}

private fun DrawScope.drawLatencySeries(
    points: List<Pair<Long, Double>>,
    maxDurationMs: Long,
    yCeiling: Double,
    leftPx: Float,
    plotWidth: Float,
    plotHeight: Float,
    bottomPx: Float,
    color: Color,
    isLiveHead: Boolean,
    pulseScale: Float,
    pulseAlpha: Float
) {
    if (points.isEmpty()) return
    val coords = points.map { (elapsedMs, rttMs) ->
        val xFrac = (elapsedMs.toFloat() / maxDurationMs.toFloat()).coerceIn(0f, 1f)
        val yFrac = (rttMs / yCeiling).toFloat().coerceIn(0f, 1f)
        Offset(
            x = leftPx + xFrac * plotWidth,
            y = bottomPx - yFrac * plotHeight
        )
    }

    if (coords.size >= 2) {
        val path = Path().apply {
            moveTo(coords.first().x, coords.first().y)
            for (i in 1 until coords.size) {
                lineTo(coords[i].x, coords[i].y)
            }
        }
        drawPath(
            path = path,
            color = color.copy(alpha = 0.9f),
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }

    coords.forEach { pt ->
        drawCircle(
            color = color,
            radius = 2.6.dp.toPx(),
            center = pt
        )
    }

    val head = coords.last()
    if (isLiveHead) {
        drawCircle(
            color = color.copy(alpha = pulseAlpha),
            radius = 5.5.dp.toPx() * pulseScale,
            center = head
        )
        drawCircle(
            color = InkPrimary,
            radius = 3.dp.toPx(),
            center = head
        )
    }
}
