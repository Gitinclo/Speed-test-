package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.ai.DecisionScoringUiState
import com.example.domain.ai.DecisionTier
import com.example.domain.ai.EvaluationSource
import com.example.domain.ai.NetworkDecisionEvaluation
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.CyanDeep
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SurfaceBase

fun tierAccentColor(tier: DecisionTier): Color = when (tier) {
    DecisionTier.S -> SignalEmerald
    DecisionTier.A -> ElectricCyan
    DecisionTier.B -> ElectricCyan
    DecisionTier.C -> AmberPulse
    DecisionTier.D -> SignalCoral
    DecisionTier.F -> SignalCoral
}

@Composable
fun DecisionVerdictCard(
    evaluation: NetworkDecisionEvaluation,
    scoringState: DecisionScoringUiState = DecisionScoringUiState.Idle,
    onScoreWithGemini: (() -> Unit)? = null,
    onDraftIspTicket: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tierColor = tierAccentColor(evaluation.tierGrade)
    val isLoadingThis = scoringState is DecisionScoringUiState.Loading &&
        scoringState.recordId == evaluation.recordId
    val errorForThis = (scoringState as? DecisionScoringUiState.Error)
        ?.takeIf { it.recordId == evaluation.recordId }

    val animatedProgress by animateFloatAsState(
        targetValue = (evaluation.overallScore / 100f).coerceIn(0f, 1f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "decision_score_arc"
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("decision_verdict_card")
    ) {
        // Header row: title + source chip + S-F tier badge
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.decision_card_title),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = evaluation.category,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("decision_category_label")
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isGemini = evaluation.evaluationSource == EvaluationSource.GEMINI_AI
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isGemini) SignalEmerald.copy(alpha = 0.16f) else CardSubtle)
                        .border(
                            1.dp,
                            if (isGemini) SignalEmerald.copy(alpha = 0.55f) else GraphiteBorder,
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("decision_source_badge")
                ) {
                    Text(
                        text = stringResource(
                            if (isGemini) R.string.decision_source_gemini else R.string.decision_source_local
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isGemini) SignalEmerald else SlateMuted
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(tierColor.copy(alpha = 0.18f))
                        .border(1.dp, tierColor.copy(alpha = 0.7f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                        .testTag("decision_tier_badge")
                ) {
                    Text(
                        text = evaluation.tierGrade.badgeText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = tierColor
                    )
                }
            }
        }

        // Radial 0-100 Score Meter + Summary Rationale
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            val gaugeCd = stringResource(R.string.cd_decision_score_gauge)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(76.dp)
                    .semantics { contentDescription = "$gaugeCd: ${evaluation.overallScore}" }
                    .testTag("decision_score_gauge")
            ) {
                Canvas(modifier = Modifier.size(76.dp)) {
                    val strokePx = 7.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    val topLeft = Offset(inset, inset)
                    drawArc(
                        color = SurfaceBase,
                        startAngle = 135f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = tierColor,
                        startAngle = 135f,
                        sweepAngle = 270f * animatedProgress,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = evaluation.overallScore.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = InkPrimary,
                        modifier = Modifier.testTag("decision_score_value")
                    )
                    Text(
                        text = stringResource(R.string.decision_score_suffix),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = evaluation.summaryReason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkPrimary
                )
                Text(
                    text = evaluation.recommendedAction,
                    style = MaterialTheme.typography.bodySmall,
                    color = ElectricCyan
                )
                Text(
                    text = stringResource(R.string.decision_confidence_fmt, evaluation.confidencePercent),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                if (evaluation.evaluationSource == EvaluationSource.GEMINI_AI) {
                    Text(
                        text = stringResource(R.string.decision_ai_advisory_footnote),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted,
                        modifier = Modifier.testTag("decision_ai_advisory_footnote")
                    )
                }
            }
        }

        // 2x2 Yes/No Readiness Checks
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            DecisionYesNoPill(
                label = stringResource(R.string.decision_check_gaming),
                isYes = evaluation.gamingReady,
                positiveWhenYes = true,
                tag = "decision_pill_gaming",
                modifier = Modifier.weight(1f)
            )
            DecisionYesNoPill(
                label = stringResource(R.string.decision_check_calls),
                isYes = evaluation.videoCallReady,
                positiveWhenYes = true,
                tag = "decision_pill_calls",
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            DecisionYesNoPill(
                label = stringResource(R.string.decision_check_4k),
                isYes = evaluation.streaming4kReady,
                positiveWhenYes = true,
                tag = "decision_pill_4k",
                modifier = Modifier.weight(1f)
            )
            DecisionYesNoPill(
                label = stringResource(R.string.decision_check_sla),
                isYes = evaluation.slaDisputeRecommended,
                positiveWhenYes = false,
                tag = "decision_pill_sla",
                modifier = Modifier.weight(1f)
            )
        }

        // High-contrast SLA Dispute escalation banner when triggered
        AnimatedVisibility(visible = evaluation.slaDisputeRecommended) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SignalCoral.copy(alpha = 0.14f))
                    .border(1.dp, SignalCoral.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(10.dp)
                    .testTag("decision_sla_callout_banner")
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = SignalCoral,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.decision_sla_callout),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Real AI error banner (no mock fallback)
        AnimatedVisibility(visible = errorForThis != null) {
            if (errorForThis != null) {
                Text(
                    text = errorForThis.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalCoral,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SignalCoral.copy(alpha = 0.12f))
                        .border(1.dp, SignalCoral.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                        .testTag("decision_ai_error_banner")
                )
            }
        }

        // Action Buttons (Verify with Gemini AI + 1-tap Draft ISP Ticket)
        if (onScoreWithGemini != null || (evaluation.slaDisputeRecommended && onDraftIspTicket != null)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (onScoreWithGemini != null) {
                    OutlinedButton(
                        onClick = onScoreWithGemini,
                        enabled = !isLoadingThis,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("decision_verify_ai_button")
                    ) {
                        if (isLoadingThis) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = ElectricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.decision_action_scoring),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (evaluation.evaluationSource == EvaluationSource.GEMINI_AI) {
                                        R.string.decision_action_rescore_ai
                                    } else {
                                        R.string.decision_action_verify_ai
                                    }
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (evaluation.slaDisputeRecommended && onDraftIspTicket != null) {
                    Button(
                        onClick = onDraftIspTicket,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalCoral,
                            contentColor = CyanDeep
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("decision_draft_sla_ticket_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Gavel,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.decision_action_draft_ticket),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DecisionYesNoPill(
    label: String,
    isYes: Boolean,
    positiveWhenYes: Boolean,
    tag: String,
    modifier: Modifier = Modifier
) {
    val isHealthyState = if (positiveWhenYes) isYes else !isYes
    val accent = if (isHealthyState) SignalEmerald else SignalCoral
    val verdictText = stringResource(if (isYes) R.string.decision_yes else R.string.decision_no)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceBase)
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (isHealthyState) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                contentDescription = "$label: $verdictText",
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = verdictText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompactDecisionBadgeRow(
    evaluation: NetworkDecisionEvaluation,
    modifier: Modifier = Modifier
) {
    val tierColor = tierAccentColor(evaluation.tierGrade)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        // Score & Tier chip
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(tierColor.copy(alpha = 0.16f))
                .border(1.dp, tierColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .testTag("history_score_badge_${evaluation.recordId}")
        ) {
            Text(
                text = "${evaluation.tierGrade.label} • ${evaluation.overallScore}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = tierColor
            )
        }
        CompactFlagChip(
            label = stringResource(R.string.decision_check_gaming),
            active = evaluation.gamingReady,
            activeColor = SignalEmerald
        )
        CompactFlagChip(
            label = stringResource(R.string.decision_check_calls),
            active = evaluation.videoCallReady,
            activeColor = SignalEmerald
        )
        CompactFlagChip(
            label = stringResource(R.string.decision_check_4k),
            active = evaluation.streaming4kReady,
            activeColor = ElectricCyan
        )
        if (evaluation.slaDisputeRecommended) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(SignalCoral.copy(alpha = 0.18f))
                    .border(1.dp, SignalCoral.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("history_sla_flag_${evaluation.recordId}")
            ) {
                Text(
                    text = stringResource(R.string.decision_sla_flag_short),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = SignalCoral
                )
            }
        }
    }
}

@Composable
private fun CompactFlagChip(
    label: String,
    active: Boolean,
    activeColor: Color
) {
    val tint = if (active) activeColor else SlateMuted
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) activeColor.copy(alpha = 0.10f) else CardSubtle)
            .border(1.dp, tint.copy(alpha = if (active) 0.45f else 0.25f), RoundedCornerShape(50))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = if (active) "$label ✓" else "$label ✕",
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}
