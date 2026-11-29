package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.math.SpeedMath
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedUnit
import com.example.ui.theme.CardElevated
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateDim
import com.example.ui.theme.SlateMuted
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

@Composable
fun SpeedometerGauge(
    displaySpeedMbps: Double,
    unit: SpeedUnit,
    phaseLabel: String,
    phaseProgress: Float,
    accentColor: Color,
    isActive: Boolean,
    isWarmUp: Boolean = false,
    modifier: Modifier = Modifier
) {
    val targetFraction = SpeedMath.speedToGaugeProgress(displaySpeedMbps)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(
            stiffness = Spring.StiffnessLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "gauge_sweep"
    )
    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(durationMillis = 250),
        label = "gauge_accent"
    )

    val unitLabel = if (unit == SpeedUnit.MBPS) {
        stringResource(R.string.unit_mbps)
    } else {
        stringResource(R.string.unit_mb_per_sec)
    }
    val convertedValue = SpeedMath.convertMbpsForUnit(displaySpeedMbps, unit)
    val formattedValue = if (convertedValue <= 0.0 && !isActive) {
        "0.0"
    } else {
        String.format(Locale.US, "%.1f", convertedValue)
    }
    val gaugeDesc = stringResource(R.string.cd_speedometer_gauge)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .sizeIn(maxWidth = 310.dp, maxHeight = 310.dp)
            .aspectRatio(1f)
            .testTag("speedometer_gauge")
            .semantics {
                contentDescription = gaugeDesc
                stateDescription = "$phaseLabel $formattedValue $unitLabel"
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            val strokePx = 16.dp.toPx()
            val arcDiameter = size.minDimension - strokePx
            val topLeft = Offset(
                x = (size.width - arcDiameter) / 2f,
                y = (size.height - arcDiameter) / 2f
            )
            val arcSize = Size(arcDiameter, arcDiameter)
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerRadius = arcDiameter / 2f

            // Ambient radial glow behind gauge
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = if (isActive) 0.14f else 0.06f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.52f
                ),
                radius = size.minDimension * 0.52f,
                center = center
            )

            val startAngle = 140f
            val fullSweep = 260f

            // Background track
            drawArc(
                color = GraphiteBorder,
                startAngle = startAngle,
                sweepAngle = fullSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Radial tick marks inside track
            val tickCount = 40
            val tickOuterR = outerRadius - strokePx * 0.88f
            for (i in 0..tickCount) {
                val frac = i.toFloat() / tickCount.toFloat()
                val angleDeg = startAngle + frac * fullSweep
                val angleRad = (angleDeg * PI / 180.0)
                val isMajor = i % 5 == 0
                val tickLen = if (isMajor) 10.dp.toPx() else 5.dp.toPx()
                val tickInnerR = tickOuterR - tickLen
                val lit = frac <= animatedFraction && animatedFraction > 0.005f

                val p1 = Offset(
                    x = center.x + (tickInnerR * cos(angleRad)).toFloat(),
                    y = center.y + (tickInnerR * sin(angleRad)).toFloat()
                )
                val p2 = Offset(
                    x = center.x + (tickOuterR * cos(angleRad)).toFloat(),
                    y = center.y + (tickOuterR * sin(angleRad)).toFloat()
                )
                drawLine(
                    color = when {
                        lit -> animatedAccent.copy(alpha = 0.85f)
                        isMajor -> SlateMuted.copy(alpha = 0.55f)
                        else -> GraphiteBorder.copy(alpha = 0.9f)
                    },
                    start = p1,
                    end = p2,
                    strokeWidth = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Active sweep arc
            val activeSweep = (fullSweep * animatedFraction).coerceIn(0f, fullSweep)
            if (activeSweep > 0.5f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to animatedAccent.copy(alpha = 0.35f),
                        0.5f to animatedAccent.copy(alpha = 0.85f),
                        1.0f to animatedAccent,
                        center = center
                    ),
                    startAngle = startAngle,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                // Luminous sweep tip indicator
                val tipRad = ((startAngle + activeSweep) * PI / 180.0)
                val tipOffset = Offset(
                    x = center.x + (outerRadius * cos(tipRad)).toFloat(),
                    y = center.y + (outerRadius * sin(tipRad)).toFloat()
                )
                drawCircle(
                    color = animatedAccent.copy(alpha = 0.35f),
                    radius = 12.dp.toPx(),
                    center = tipOffset
                )
                drawCircle(
                    color = InkPrimary,
                    radius = 4.5.dp.toPx(),
                    center = tipOffset
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 36.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(animatedAccent.copy(alpha = 0.14f))
                    .border(
                        width = 1.dp,
                        color = animatedAccent.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(50)
                    )
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = phaseLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = animatedAccent
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = formattedValue,
                style = MaterialTheme.typography.displayLarge,
                color = InkPrimary,
                maxLines = 1
            )

            Text(
                text = unitLabel,
                style = MaterialTheme.typography.titleMedium,
                color = SlateMuted
            )

            if (isActive) {
                Spacer(modifier = Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { phaseProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50)),
                    color = animatedAccent,
                    trackColor = GraphiteBorder
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isWarmUp) {
                        stringResource(R.string.phase_warmup_tag)
                    } else {
                        stringResource(R.string.phase_steady_tag)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateDim
                )
            }
        }
    }
}

@Composable
fun LiveSparkline(
    samples: List<SpeedSample>,
    unit: SpeedUnit,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val maxMbps = max(samples.maxOfOrNull { it.mbps } ?: 10.0, 10.0) * 1.15
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        if (samples.size < 2) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "TELEMETRY WAVEFORM",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateDim
                )
                Text(
                    text = if (unit == SpeedUnit.MBPS) "Mbps" else "MB/s",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateDim
                )
            }
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stepX = size.width / (samples.size - 1).coerceAtLeast(1)
                val fillPath = Path()
                val steadyPath = Path()
                val warmPath = Path()
                var startedWarm = false
                var startedSteady = false

                samples.forEachIndexed { index, sample ->
                    val x = index * stepX
                    val yRatio = (sample.mbps / maxMbps).toFloat().coerceIn(0f, 1f)
                    val y = size.height - (yRatio * size.height * 0.9f) - size.height * 0.05f
                    if (index == 0) {
                        fillPath.moveTo(x, size.height)
                        fillPath.lineTo(x, y)
                    } else {
                        fillPath.lineTo(x, y)
                    }
                    if (sample.isWarmUp) {
                        if (!startedWarm) {
                            warmPath.moveTo(x, y)
                            startedWarm = true
                        } else {
                            warmPath.lineTo(x, y)
                        }
                    } else {
                        if (!startedSteady) {
                            if (index > 0) {
                                val prev = samples[index - 1]
                                val prevX = (index - 1) * stepX
                                val prevYRatio = (prev.mbps / maxMbps).toFloat().coerceIn(0f, 1f)
                                val prevY = size.height - (prevYRatio * size.height * 0.9f) - size.height * 0.05f
                                steadyPath.moveTo(prevX, prevY)
                                steadyPath.lineTo(x, y)
                            } else {
                                steadyPath.moveTo(x, y)
                            }
                            startedSteady = true
                        } else {
                            steadyPath.lineTo(x, y)
                        }
                    }
                }
                fillPath.lineTo(size.width, size.height)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.25f),
                            Color.Transparent
                        )
                    )
                )
                if (startedWarm) {
                    drawPath(
                        path = warmPath,
                        color = accentColor.copy(alpha = 0.35f),
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                if (startedSteady) {
                    drawPath(
                        path = steadyPath,
                        color = accentColor,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}

fun phaseAccentColor(isUpload: Boolean, isError: Boolean, isComplete: Boolean): Color = when {
    isError -> SignalCoral
    isUpload -> SignalEmerald
    isComplete -> SignalEmerald
    else -> ElectricCyan
}
