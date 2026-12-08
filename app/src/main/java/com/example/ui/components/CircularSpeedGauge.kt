package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.math.SpeedMath
import com.example.domain.model.SpeedUnit
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PulseNetTheme
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateDim
import com.example.ui.theme.SlateMuted
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class GaugeScaleMark(
    val mbpsValue: Double,
    val mbpsLabel: String,
    val mbPerSecLabel: String,
    val gbpsLabel: String
)

private val CALIBRATED_MARKS = listOf(
    GaugeScaleMark(0.0, "0", "0", "0"),
    GaugeScaleMark(10.0, "10", "1.2", ".01"),
    GaugeScaleMark(25.0, "25", "3", ".02"),
    GaugeScaleMark(50.0, "50", "6", ".05"),
    GaugeScaleMark(100.0, "100", "12", ".10"),
    GaugeScaleMark(250.0, "250", "31", ".25"),
    GaugeScaleMark(500.0, "500", "62", ".50"),
    GaugeScaleMark(1000.0, "1G", "125", "1.0")
)

/**
 * Precision real-time circular speedometer gauge in Jetpack Compose.
 *
 * Renders a 270-degree calibrated non-linear dial (`0`–`1 Gbps`), rotated seamless sweep gradient,
 * outer neon glow, tapered perimeter pointer needle, peak-hold marker, pulsing active halo, and
 * spring-interpolated tabular numeric readout synchronized with the sweep angle.
 */
@Composable
fun CircularSpeedGauge(
    displaySpeedMbps: Double,
    unit: SpeedUnit,
    phaseLabel: String,
    phaseProgress: Float,
    accentColor: Color,
    isActive: Boolean,
    isWarmUp: Boolean = false,
    peakSpeedMbps: Double? = null,
    loadedLatencyDeltaMs: Double? = null,
    modifier: Modifier = Modifier
) {
    val safeSpeedMbps = displaySpeedMbps.coerceAtLeast(0.0)
    val targetFraction = SpeedMath.speedToGaugeProgress(safeSpeedMbps)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(
            stiffness = Spring.StiffnessLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "circular_gauge_fraction"
    )
    val animatedSpeedMbps by animateFloatAsState(
        targetValue = safeSpeedMbps.toFloat(),
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "circular_gauge_numeric"
    )
    val peakFraction = remember(peakSpeedMbps) {
        peakSpeedMbps?.takeIf { it > 0.0 }?.let { SpeedMath.speedToGaugeProgress(it) }
    }
    val animatedPeakFraction by animateFloatAsState(
        targetValue = peakFraction ?: 0f,
        animationSpec = spring(
            stiffness = Spring.StiffnessLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "circular_gauge_peak"
    )
    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(durationMillis = 260),
        label = "circular_gauge_accent"
    )

    val pulseTransition = rememberInfiniteTransition(label = "circular_gauge_pulse")
    val activePulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val unitLabel = when (unit) {
        SpeedUnit.MBPS -> stringResource(R.string.unit_mbps)
        SpeedUnit.MB_PER_SEC -> stringResource(R.string.unit_mb_per_sec)
        SpeedUnit.GBPS -> stringResource(R.string.unit_gbps)
    }
    val convertedValue = SpeedMath.convertMbpsForUnit(animatedSpeedMbps.toDouble(), unit)
    val formattedValue = when {
        unit == SpeedUnit.GBPS && convertedValue < 0.005 && !isActive -> "0.00"
        unit == SpeedUnit.GBPS -> String.format(Locale.US, "%.2f", convertedValue)
        convertedValue < 0.05 && !isActive -> "0.0"
        convertedValue >= 1000.0 -> String.format(Locale.US, "%.0f", convertedValue)
        else -> String.format(Locale.US, "%.1f", convertedValue)
    }
    val formattedPeak = peakSpeedMbps?.takeIf { it > 0.1 }?.let { peak ->
        SpeedMath.formatSpeedForUnit(peak, unit)
    }

    val textMeasurer = rememberTextMeasurer()
    val scaleLabelStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 10.sp,
            color = SlateMuted
        )
    }
    val activeScaleLabelStyle = remember(animatedAccent) {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            color = animatedAccent
        )
    }
    val gaugeDesc = stringResource(R.string.cd_speedometer_gauge)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .sizeIn(maxWidth = 324.dp, maxHeight = 324.dp)
            .aspectRatio(1f)
            .testTag("circular_speed_gauge")
            .semantics {
                contentDescription = gaugeDesc
                stateDescription = "$phaseLabel $formattedValue $unitLabel"
            }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val strokePx = 14.dp.toPx()
            val outerRingInset = 10.dp.toPx()
            val arcDiameter = (size.minDimension - strokePx - outerRingInset * 2f).coerceAtLeast(1f)
            val topLeft = Offset(
                x = (size.width - arcDiameter) / 2f,
                y = (size.height - arcDiameter) / 2f
            )
            val arcSize = Size(arcDiameter, arcDiameter)
            val arcRadius = arcDiameter / 2f

            val startAngle = 135f
            val fullSweep = 270f

            // 1. Ambient radial halo (pulses subtly while benchmarking)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = if (isActive) activePulseAlpha else 0.06f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.52f
                ),
                radius = size.minDimension * 0.52f,
                center = center
            )

            // 2. Subtle inner instrument bezel ring
            val innerBezelRadius = (arcRadius - strokePx * 1.9f).coerceAtLeast(1f)
            drawCircle(
                color = CardElevated.copy(alpha = 0.72f),
                radius = innerBezelRadius,
                center = center
            )
            drawCircle(
                color = GraphiteBorder.copy(alpha = 0.85f),
                radius = innerBezelRadius,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            // 3. Recessed outer track groove
            drawArc(
                color = ObsidianBg,
                startAngle = startAngle,
                sweepAngle = fullSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx + 4.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = GraphiteBorder,
                startAngle = startAngle,
                sweepAngle = fullSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // 4. Fine radial graduation ticks along inner edge of arc
            val tickCount = 48
            val tickOuterR = arcRadius - strokePx * 0.78f
            for (i in 0..tickCount) {
                val frac = i.toFloat() / tickCount.toFloat()
                val angleDeg = startAngle + frac * fullSweep
                val angleRad = angleDeg * PI / 180.0
                val isMajor = i % 6 == 0
                val tickLen = if (isMajor) 8.dp.toPx() else 4.dp.toPx()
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
                        lit -> animatedAccent.copy(alpha = 0.9f)
                        isMajor -> SlateMuted.copy(alpha = 0.65f)
                        else -> GraphiteBorder.copy(alpha = 0.9f)
                    },
                    start = p1,
                    end = p2,
                    strokeWidth = if (isMajor) 1.8.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 5. Calibrated numeric scale markings around the dial
            val labelRadius = arcRadius - strokePx * 1.52f
            CALIBRATED_MARKS.forEach { mark ->
                val frac = SpeedMath.speedToGaugeProgress(mark.mbpsValue)
                val angleDeg = startAngle + frac * fullSweep
                val angleRad = angleDeg * PI / 180.0
                val label = when (unit) {
                    SpeedUnit.MBPS -> mark.mbpsLabel
                    SpeedUnit.MB_PER_SEC -> mark.mbPerSecLabel
                    SpeedUnit.GBPS -> mark.gbpsLabel
                }
                val isLit = frac <= animatedFraction && animatedFraction > 0.01f
                val measured = textMeasurer.measure(
                    text = label,
                    style = if (isLit) activeScaleLabelStyle else scaleLabelStyle
                )
                val cx = center.x + (labelRadius * cos(angleRad)).toFloat()
                val cy = center.y + (labelRadius * sin(angleRad)).toFloat()
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        x = cx - measured.size.width / 2f,
                        y = cy - measured.size.height / 2f
                    )
                )
            }

            // 6. Active glowing progress sweep (rotated so sweepGradient flows cleanly from startAngle)
            val activeSweep = (fullSweep * animatedFraction).coerceIn(0f, fullSweep)
            if (activeSweep > 0.5f) {
                val sweepFractionOfCircle = (activeSweep / 360f).coerceIn(0.01f, 0.76f)
                rotate(degrees = startAngle, pivot = center) {
                    // Outer neon bloom layer
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to animatedAccent.copy(alpha = 0.06f),
                            (sweepFractionOfCircle * 0.6f) to animatedAccent.copy(alpha = 0.20f),
                            sweepFractionOfCircle to animatedAccent.copy(alpha = 0.35f),
                            center = center
                        ),
                        startAngle = 0f,
                        sweepAngle = activeSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx + 9.dp.toPx(), cap = StrokeCap.Round)
                    )
                    // Primary razor-sharp luminous arc
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to animatedAccent.copy(alpha = 0.25f),
                            (sweepFractionOfCircle * 0.5f) to animatedAccent.copy(alpha = 0.85f),
                            sweepFractionOfCircle to animatedAccent,
                            center = center
                        ),
                        startAngle = 0f,
                        sweepAngle = activeSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }

            // 7. Peak-hold notch indicator along the arc
            if (peakFraction != null && animatedPeakFraction > 0.02f) {
                val peakAngleDeg = startAngle + animatedPeakFraction * fullSweep
                val peakRad = peakAngleDeg * PI / 180.0
                val notchInnerR = arcRadius - strokePx * 0.62f
                val notchOuterR = arcRadius + strokePx * 0.62f
                drawLine(
                    color = AmberPulse,
                    start = Offset(
                        x = center.x + (notchInnerR * cos(peakRad)).toFloat(),
                        y = center.y + (notchInnerR * sin(peakRad)).toFloat()
                    ),
                    end = Offset(
                        x = center.x + (notchOuterR * cos(peakRad)).toFloat(),
                        y = center.y + (notchOuterR * sin(peakRad)).toFloat()
                    ),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 8. Tapered precision pointer needle + luminous tip orb
            val needleAngleDeg = startAngle + activeSweep
            val needleRad = needleAngleDeg * PI / 180.0
            val tipR = arcRadius + strokePx * 0.56f
            val baseR = arcRadius - strokePx * 0.52f
            val halfBaseSpread = 0.036 // radians for crisp tapered triangle

            val tipPt = Offset(
                x = center.x + (tipR * cos(needleRad)).toFloat(),
                y = center.y + (tipR * sin(needleRad)).toFloat()
            )
            val baseLeft = Offset(
                x = center.x + (baseR * cos(needleRad - halfBaseSpread)).toFloat(),
                y = center.y + (baseR * sin(needleRad - halfBaseSpread)).toFloat()
            )
            val baseRight = Offset(
                x = center.x + (baseR * cos(needleRad + halfBaseSpread)).toFloat(),
                y = center.y + (baseR * sin(needleRad + halfBaseSpread)).toFloat()
            )
            val needlePath = Path().apply {
                moveTo(tipPt.x, tipPt.y)
                lineTo(baseLeft.x, baseLeft.y)
                lineTo(baseRight.x, baseRight.y)
                close()
            }
            val tipCenter = Offset(
                x = center.x + (arcRadius * cos(needleRad)).toFloat(),
                y = center.y + (arcRadius * sin(needleRad)).toFloat()
            )
            if (activeSweep > 0.5f || isActive) {
                drawCircle(
                    color = animatedAccent.copy(alpha = 0.34f),
                    radius = 12.dp.toPx(),
                    center = tipCenter
                )
            }
            drawPath(
                path = needlePath,
                color = if (activeSweep > 0.5f || isActive) InkPrimary else SlateMuted
            )
            drawCircle(
                color = animatedAccent,
                radius = 3.2.dp.toPx(),
                center = tipCenter
            )
        }

        // Central digital telemetry readout
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 44.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(animatedAccent.copy(alpha = 0.14f))
                    .border(
                        width = 1.dp,
                        color = animatedAccent.copy(alpha = 0.38f),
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

            Spacer(modifier = Modifier.height(8.dp))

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

            if (formattedPeak != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.label_peak_fmt, formattedPeak, unitLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberPulse,
                    maxLines = 1
                )
            }

            if (isActive) {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { phaseProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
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
                if (loadedLatencyDeltaMs != null && loadedLatencyDeltaMs.isFinite()) {
                    val deltaColor = when {
                        loadedLatencyDeltaMs < 30.0 -> SignalEmerald
                        loadedLatencyDeltaMs < 80.0 -> AmberPulse
                        else -> SignalCoral
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.gauge_loaded_delta_fmt, loadedLatencyDeltaMs.coerceAtLeast(0.0)),
                        style = MaterialTheme.typography.labelSmall,
                        color = deltaColor,
                        maxLines = 1,
                        modifier = Modifier.testTag("gauge_loaded_delta_label")
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF070B12)
@Composable
private fun CircularSpeedGaugePreview() {
    PulseNetTheme {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .background(ObsidianBg)
                .padding(16.dp)
        ) {
            CircularSpeedGauge(
                displaySpeedMbps = 342.6,
                unit = SpeedUnit.MBPS,
                phaseLabel = "DOWNLOAD",
                phaseProgress = 0.62f,
                accentColor = ElectricCyan,
                isActive = true,
                isWarmUp = false,
                peakSpeedMbps = 389.4
            )
        }
    }
}
