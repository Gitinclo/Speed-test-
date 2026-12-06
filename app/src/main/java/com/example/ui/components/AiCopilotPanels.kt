package com.example.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ai.BitmapDownscaler
import com.example.domain.ai.AdvisorActionStep
import com.example.domain.ai.AdvisorUiState
import com.example.domain.ai.CopilotChatMessage
import com.example.domain.ai.NetworkAdvisorVerdict
import com.example.domain.ai.StreamTextUiState
import com.example.domain.ai.TicketTone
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

@Composable
fun CopilotAdvisorPanel(
    state: AdvisorUiState,
    onRunAnalysis: () -> Unit,
    onAskFollowUp: (String) -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("copilot_advisor_panel")
    ) {
        Text(
            text = stringResource(R.string.copilot_advisor_title),
            style = MaterialTheme.typography.titleMedium,
            color = InkPrimary
        )
        Text(
            text = stringResource(R.string.copilot_advisor_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )

        Button(
            onClick = onRunAnalysis,
            enabled = state !is AdvisorUiState.Loading,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = ElectricCyan,
                contentColor = CyanDeep
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .minimumInteractiveComponentSize()
                .testTag("copilot_run_advisor_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (state is AdvisorUiState.Success) {
                    stringResource(R.string.copilot_action_reanalyze)
                } else {
                    stringResource(R.string.copilot_action_analyze)
                },
                style = MaterialTheme.typography.titleMedium
            )
        }

        when (state) {
            is AdvisorUiState.Idle -> {
                Text(
                    text = stringResource(R.string.copilot_advisor_idle_hint),
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted
                )
            }
            is AdvisorUiState.Loading -> {
                CopilotLoadingBanner(stringResource(R.string.copilot_advisor_loading))
            }
            is AdvisorUiState.Error -> {
                CopilotErrorBanner(message = state.message, onRetry = onRunAnalysis)
            }
            is AdvisorUiState.Success -> {
                AdvisorVerdictCard(
                    verdict = state.verdict,
                    onAskFollowUp = onAskFollowUp
                )
            }
        }
    }
}

@Composable
private fun AdvisorVerdictCard(
    verdict: NetworkAdvisorVerdict,
    onAskFollowUp: (String) -> Unit
) {
    val gradeColor = when (verdict.healthGrade) {
        "A+", "A" -> SignalEmerald
        "B" -> ElectricCyan
        "C" -> AmberPulse
        else -> SignalCoral
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("copilot_advisor_verdict_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(gradeColor.copy(alpha = 0.12f))
                .border(1.dp, gradeColor.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(gradeColor.copy(alpha = 0.2f))
                    .border(1.5.dp, gradeColor, CircleShape)
            ) {
                Text(
                    text = verdict.healthGrade,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = gradeColor
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = verdict.headline,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Primary Bottleneck: ${verdict.primaryBottleneck}",
                    style = MaterialTheme.typography.labelLarge,
                    color = gradeColor
                )
            }
        }

        Text(
            text = verdict.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = InkPrimary
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ObsidianBg)
                .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                .padding(10.dp)
        ) {
            Text(
                text = "Expected Impact: ${verdict.estimatedImpact}",
                style = MaterialTheme.typography.labelLarge,
                color = SignalEmerald
            )
        }

        verdict.actionSteps.forEachIndexed { index, step ->
            AdvisorStepRow(index = index + 1, step = step)
        }

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Model: ${verdict.modelUsed}",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
            OutlinedButton(
                onClick = {
                    onAskFollowUp("Help me walk through fixing: ${verdict.primaryBottleneck}")
                },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("copilot_advisor_followup_button")
            ) {
                Text(
                    text = stringResource(R.string.copilot_action_ask_followup),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun AdvisorStepRow(index: Int, step: AdvisorActionStep) {
    val priorityColor = when (step.priority) {
        "HIGH" -> SignalCoral
        "MEDIUM" -> AmberPulse
        else -> ElectricCyan
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "$index. ${step.title}",
                style = MaterialTheme.typography.titleSmall,
                color = InkPrimary,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(priorityColor.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = step.priority,
                    style = MaterialTheme.typography.labelSmall,
                    color = priorityColor
                )
            }
        }
        Text(
            text = step.detail,
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )
    }
}

@Composable
fun CopilotChatPanel(
    messages: List<CopilotChatMessage>,
    isStreaming: Boolean,
    error: String?,
    onSendMessage: (String) -> Unit,
    onResetChat: () -> Unit
) {
    var draftText by remember { mutableStateOf("") }
    val starterPrompts = remember {
        listOf(
            "Why does my ping spike while downloading?",
            "Best router QoS & SQM settings for gaming",
            "How do I reduce 5 GHz Wi-Fi congestion?"
        )
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("copilot_chat_panel")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.copilot_chat_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Text(
                    text = stringResource(R.string.copilot_chat_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
            }
            if (messages.isNotEmpty()) {
                IconButton(
                    onClick = onResetChat,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("copilot_chat_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_copilot_reset_chat),
                        tint = SlateMuted
                    )
                }
            }
        }

        if (messages.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.copilot_chat_starters_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricCyan
                )
                starterPrompts.forEachIndexed { idx, prompt ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianBg)
                            .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                            .clickable(enabled = !isStreaming) { onSendMessage(prompt) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("copilot_chat_starter_$idx")
                    ) {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                messages.forEach { msg ->
                    ChatBubbleItem(message = msg)
                }
            }
        }

        if (!error.isNullOrBlank()) {
            CopilotErrorBanner(
                message = error,
                onRetry = {
                    val lastUser = messages.lastOrNull { it.isUser }?.text
                    if (!lastUser.isNullOrBlank()) onSendMessage(lastUser)
                }
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = draftText,
                onValueChange = { draftText = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.copilot_chat_input_hint),
                        color = SlateMuted
                    )
                },
                maxLines = 3,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ElectricCyan,
                    unfocusedBorderColor = GraphiteBorder,
                    focusedTextColor = InkPrimary,
                    unfocusedTextColor = InkPrimary,
                    cursorColor = ElectricCyan
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("copilot_chat_input")
            )
            IconButton(
                onClick = {
                    val text = draftText.trim()
                    if (text.isNotEmpty()) {
                        draftText = ""
                        onSendMessage(text)
                    }
                },
                enabled = !isStreaming && draftText.isNotBlank(),
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (!isStreaming && draftText.isNotBlank()) ElectricCyan else CardSubtle)
                    .testTag("copilot_chat_send_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = stringResource(R.string.cd_copilot_send_chat),
                    tint = if (!isStreaming && draftText.isNotBlank()) CyanDeep else SlateMuted
                )
            }
        }
    }
}

@Composable
private fun ChatBubbleItem(message: CopilotChatMessage) {
    val bgColor = if (message.isUser) ElectricCyan.copy(alpha = 0.14f) else ObsidianBg
    val borderColor = if (message.isUser) ElectricCyan.copy(alpha = 0.45f) else GraphiteBorder
    val roleLabel = if (message.isUser) "You" else "PulseNet AI"
    val roleColor = if (message.isUser) ElectricCyan else SignalEmerald

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Text(
            text = roleLabel,
            style = MaterialTheme.typography.labelSmall,
            color = roleColor
        )
        if (message.isStreaming && message.text.isBlank()) {
            CopilotLoadingBanner("Thinking…")
        } else {
            Text(
                text = if (message.isStreaming) "${message.text} ▍" else message.text,
                style = MaterialTheme.typography.bodyMedium,
                color = InkPrimary
            )
        }
    }
}

@Composable
fun CopilotIspTicketPanel(
    selectedTone: TicketTone,
    extraNotes: String,
    state: StreamTextUiState,
    onSelectTone: (TicketTone) -> Unit,
    onUpdateExtraNotes: (String) -> Unit,
    onGenerateTicket: () -> Unit,
    onCopyTicket: (String) -> Unit
) {
    val context = LocalContext.current

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("copilot_ticket_panel")
    ) {
        Text(
            text = stringResource(R.string.copilot_ticket_title),
            style = MaterialTheme.typography.titleMedium,
            color = InkPrimary
        )
        Text(
            text = stringResource(R.string.copilot_ticket_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            TicketTone.entries.forEach { tone ->
                val selected = tone == selectedTone
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) ElectricCyan.copy(alpha = 0.18f) else ObsidianBg)
                        .border(
                            width = 1.dp,
                            color = if (selected) ElectricCyan else GraphiteBorder,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectTone(tone) }
                        .padding(horizontal = 6.dp, vertical = 10.dp)
                        .testTag("copilot_ticket_tone_${tone.name.lowercase()}")
                ) {
                    Text(
                        text = tone.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) ElectricCyan else SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        OutlinedTextField(
            value = extraNotes,
            onValueChange = onUpdateExtraNotes,
            label = { Text(stringResource(R.string.copilot_ticket_notes_label)) },
            placeholder = { Text(stringResource(R.string.copilot_ticket_notes_hint), color = SlateMuted) },
            maxLines = 3,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ElectricCyan,
                unfocusedBorderColor = GraphiteBorder,
                focusedTextColor = InkPrimary,
                unfocusedTextColor = InkPrimary,
                focusedLabelColor = ElectricCyan,
                unfocusedLabelColor = SlateMuted,
                cursorColor = ElectricCyan
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("copilot_ticket_notes_input")
        )

        Button(
            onClick = onGenerateTicket,
            enabled = state !is StreamTextUiState.Loading && state !is StreamTextUiState.Streaming,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = ElectricCyan,
                contentColor = CyanDeep
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .minimumInteractiveComponentSize()
                .testTag("copilot_generate_ticket_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.copilot_action_generate_ticket),
                style = MaterialTheme.typography.titleMedium
            )
        }

        when (state) {
            is StreamTextUiState.Idle -> {
                Text(
                    text = stringResource(R.string.copilot_ticket_idle_hint),
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted
                )
            }
            is StreamTextUiState.Loading -> {
                CopilotLoadingBanner(stringResource(R.string.copilot_ticket_loading))
            }
            is StreamTextUiState.Streaming -> {
                StreamOutputBox(text = "${state.text} ▍", modelUsed = null)
            }
            is StreamTextUiState.Success -> {
                StreamOutputBox(text = state.text, modelUsed = state.modelUsed)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = { onCopyTicket(state.text) },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("copilot_copy_ticket_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.copilot_action_copy_ticket))
                    }
                    Button(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "PulseNet ISP Support & SLA Ticket")
                                putExtra(Intent.EXTRA_TEXT, state.text)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Share ISP Ticket"))
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalEmerald,
                            contentColor = CyanDeep
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("copilot_share_ticket_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.copilot_action_share_ticket))
                    }
                }
            }
            is StreamTextUiState.Error -> {
                CopilotErrorBanner(message = state.message, onRetry = onGenerateTicket)
            }
        }
    }
}

@Composable
fun CopilotVisionPanel(
    selectedImageUri: Uri?,
    visionPrompt: String,
    state: StreamTextUiState,
    onPickPhoto: () -> Unit,
    onUpdatePrompt: (String) -> Unit,
    onAnalyzePhoto: () -> Unit
) {
    val context = LocalContext.current
    var previewBitmap by remember(selectedImageUri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(selectedImageUri) {
        previewBitmap = if (selectedImageUri != null) {
            runCatching {
                BitmapDownscaler.decodeAndScaleFromUri(context, selectedImageUri, maxEdgePx = 720)
            }.getOrNull()
        } else {
            null
        }
    }

    val quickVisionPresets = remember {
        listOf(
            "Router LEDs" to "Inspect the router or modem LED status lights, explain what each color/blink indicates, and provide troubleshooting steps.",
            "Speed Screenshot" to "Read the speed test results in this screenshot, spot any latency/throughput anomalies, and recommend improvements.",
            "Hardware & Cables" to "Inspect the router ports, Ethernet/coax/fiber cabling, and placement shown in this photo for obvious bottlenecks."
        )
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("copilot_vision_panel")
    ) {
        Text(
            text = stringResource(R.string.copilot_vision_title),
            style = MaterialTheme.typography.titleMedium,
            color = InkPrimary
        )
        Text(
            text = stringResource(R.string.copilot_vision_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )

        OutlinedButton(
            onClick = onPickPhoto,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .minimumInteractiveComponentSize()
                .testTag("copilot_pick_photo_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.PhotoLibrary,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (selectedImageUri == null) {
                    stringResource(R.string.copilot_action_pick_photo)
                } else {
                    stringResource(R.string.copilot_action_change_photo)
                },
                style = MaterialTheme.typography.titleMedium
            )
        }

        val bitmap = previewBitmap
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.cd_copilot_selected_photo),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            quickVisionPresets.forEachIndexed { idx, (label, promptText) ->
                val selected = visionPrompt == promptText
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) ElectricCyan.copy(alpha = 0.16f) else ObsidianBg)
                        .border(
                            width = 1.dp,
                            color = if (selected) ElectricCyan else GraphiteBorder,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onUpdatePrompt(promptText) }
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                        .testTag("copilot_vision_preset_$idx")
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) ElectricCyan else SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        OutlinedTextField(
            value = visionPrompt,
            onValueChange = onUpdatePrompt,
            label = { Text(stringResource(R.string.copilot_vision_prompt_label)) },
            maxLines = 3,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ElectricCyan,
                unfocusedBorderColor = GraphiteBorder,
                focusedTextColor = InkPrimary,
                unfocusedTextColor = InkPrimary,
                focusedLabelColor = ElectricCyan,
                unfocusedLabelColor = SlateMuted,
                cursorColor = ElectricCyan
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("copilot_vision_prompt_input")
        )

        Button(
            onClick = onAnalyzePhoto,
            enabled = selectedImageUri != null && state !is StreamTextUiState.Loading && state !is StreamTextUiState.Streaming,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = ElectricCyan,
                contentColor = CyanDeep
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .minimumInteractiveComponentSize()
                .testTag("copilot_analyze_vision_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.copilot_action_analyze_photo),
                style = MaterialTheme.typography.titleMedium
            )
        }

        when (state) {
            is StreamTextUiState.Idle -> {
                Text(
                    text = stringResource(R.string.copilot_vision_idle_hint),
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted
                )
            }
            is StreamTextUiState.Loading -> {
                CopilotLoadingBanner(stringResource(R.string.copilot_vision_loading))
            }
            is StreamTextUiState.Streaming -> {
                StreamOutputBox(text = "${state.text} ▍", modelUsed = null)
            }
            is StreamTextUiState.Success -> {
                StreamOutputBox(text = state.text, modelUsed = state.modelUsed)
            }
            is StreamTextUiState.Error -> {
                CopilotErrorBanner(message = state.message, onRetry = onAnalyzePhoto)
            }
        }
    }
}

@Composable
private fun StreamOutputBox(text: String, modelUsed: String?) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag("copilot_stream_output_box")
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = InkPrimary
        )
        if (!modelUsed.isNullOrBlank()) {
            Text(
                text = "Model: $modelUsed",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
    }
}

@Composable
private fun CopilotLoadingBanner(message: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianBg)
            .border(1.dp, ElectricCyan.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = ElectricCyan
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = ElectricCyan
        )
    }
}

@Composable
private fun CopilotErrorBanner(
    message: String,
    onRetry: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SignalCoral.copy(alpha = 0.12f))
            .border(1.dp, SignalCoral.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("copilot_error_banner")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = SignalCoral,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = InkPrimary,
                modifier = Modifier.weight(1f)
            )
        }
        OutlinedButton(
            onClick = onRetry,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalCoral),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("copilot_retry_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.copilot_action_retry))
        }
    }
}
