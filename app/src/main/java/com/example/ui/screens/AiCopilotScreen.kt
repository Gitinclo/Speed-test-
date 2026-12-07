package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.firebase.CloudPdfEvidenceReport
import com.example.domain.ai.CopilotMode
import com.example.domain.ai.TicketTone
import com.example.ui.components.CopilotAdvisorPanel
import com.example.ui.components.CopilotChatPanel
import com.example.ui.components.CopilotIspTicketPanel
import com.example.ui.components.CopilotVisionPanel
import com.example.ui.components.PdfEvidenceCloudVaultCard
import com.example.ui.theme.CardElevated
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.viewmodel.AiCopilotUiState
import kotlinx.coroutines.launch

@Composable
fun AiCopilotScreen(
    uiState: AiCopilotUiState,
    snackbarHostState: SnackbarHostState,
    onSelectMode: (CopilotMode) -> Unit,
    onRunAdvisor: () -> Unit,
    onSendChat: (String) -> Unit,
    onResetChat: () -> Unit,
    onSelectTicketTone: (TicketTone) -> Unit,
    onUpdateTicketNotes: (String) -> Unit,
    onGenerateTicket: () -> Unit,
    onSelectVisionImage: (Uri?) -> Unit,
    onUpdateVisionPrompt: (String) -> Unit,
    onAnalyzePhoto: (Context) -> Unit,
    onTrySilentSignIn: (Context) -> Unit = {},
    onSignInWithGoogle: (Context) -> Unit = {},
    onSignOutGoogle: (Context) -> Unit = {},
    onExportPdfNow: (Context) -> Unit = {},
    onSaveReportToVault: (Context) -> Unit = {},
    onReExportCloudReportPdf: (Context, CloudPdfEvidenceReport) -> Unit = { _, _ -> },
    onDeleteCloudReport: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        onTrySilentSignIn(context)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSelectVisionImage(uri)
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("ai_copilot_screen")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(26.dp)
                )
                Text(
                    text = stringResource(R.string.copilot_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = InkPrimary
                )
            }
            Text(
                text = stringResource(R.string.copilot_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )

            // Privacy redaction guarantee + AI advisory transparency + active telemetry context pill
            PrivacyAndContextBanner(
                uiState = uiState,
                onClearOutputs = onResetChat
            )

            // 4-mode segmented selector
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CopilotMode.entries.forEach { mode ->
                    val selected = uiState.selectedMode == mode
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) ElectricCyan.copy(alpha = 0.18f) else CardElevated)
                            .border(
                                width = 1.dp,
                                color = if (selected) ElectricCyan else GraphiteBorder,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectMode(mode) }
                            .padding(horizontal = 4.dp, vertical = 12.dp)
                            .testTag("copilot_mode_${mode.name.lowercase()}")
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) ElectricCyan else SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            when (uiState.selectedMode) {
                CopilotMode.ADVISOR -> {
                    CopilotAdvisorPanel(
                        state = uiState.advisorState,
                        onRunAnalysis = onRunAdvisor,
                        onAskFollowUp = { question ->
                            onSelectMode(CopilotMode.CHAT)
                            onSendChat(question)
                        }
                    )
                }
                CopilotMode.CHAT -> {
                    CopilotChatPanel(
                        messages = uiState.chatMessages,
                        isStreaming = uiState.isChatStreaming,
                        error = uiState.chatError,
                        onSendMessage = onSendChat,
                        onResetChat = onResetChat
                    )
                }
                CopilotMode.ISP_TICKET -> {
                    CopilotIspTicketPanel(
                        selectedTone = uiState.selectedTicketTone,
                        extraNotes = uiState.ticketExtraNotes,
                        state = uiState.ticketState,
                        onSelectTone = onSelectTicketTone,
                        onUpdateExtraNotes = onUpdateTicketNotes,
                        onGenerateTicket = onGenerateTicket,
                        onCopyTicket = { ticketText ->
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("PulseNet ISP Ticket", ticketText))
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.copilot_ticket_copied)
                                )
                            }
                        }
                    )
                }
                CopilotMode.VISION -> {
                    CopilotVisionPanel(
                        selectedImageUri = uiState.selectedImageUri,
                        visionPrompt = uiState.visionPrompt,
                        state = uiState.visionState,
                        onPickPhoto = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onUpdatePrompt = onUpdateVisionPrompt,
                        onAnalyzePhoto = { onAnalyzePhoto(context) }
                    )
                }
            }

            // Direct PDF Export & Firebase PDF Evidence Cloud Vault with Google Sign-In
            PdfEvidenceCloudVaultCard(
                vaultUser = uiState.vaultUser,
                isAuthBusy = uiState.isAuthBusy,
                isVaultSaving = uiState.isVaultSaving,
                vaultReports = uiState.vaultReports,
                statusMessage = uiState.vaultStatusMessage,
                onExportPdfNow = { onExportPdfNow(context) },
                onSignInWithGoogle = { onSignInWithGoogle(context) },
                onSignOutGoogle = { onSignOutGoogle(context) },
                onSaveReportToVault = { onSaveReportToVault(context) },
                onReExportCloudReportPdf = { report -> onReExportCloudReportPdf(context, report) },
                onDeleteCloudReport = onDeleteCloudReport
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PrivacyAndContextBanner(
    uiState: AiCopilotUiState,
    onClearOutputs: () -> Unit = {}
) {
    val activeCtx = uiState.activeContext
    val redactedCount = uiState.totalRedactedCount

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardElevated)
            .border(1.dp, SignalEmerald.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .padding(12.dp)
            .testTag("copilot_privacy_banner")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = stringResource(R.string.cd_copilot_privacy_shield),
                tint = SignalEmerald,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = if (redactedCount > 0) {
                    stringResource(R.string.copilot_privacy_active_count_fmt, redactedCount)
                } else {
                    stringResource(R.string.copilot_privacy_active)
                },
                style = MaterialTheme.typography.labelLarge,
                color = SignalEmerald
            )
        }
        if (activeCtx != null) {
            Text(
                text = "${activeCtx.sourceLabel}: ${activeCtx.summaryLine}",
                style = MaterialTheme.typography.bodyMedium,
                color = InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("copilot_active_context_text")
            )
        } else {
            Text(
                text = stringResource(R.string.copilot_context_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("copilot_advisory_banner")
        ) {
            Text(
                text = stringResource(R.string.copilot_advisory_notice),
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                modifier = Modifier.weight(1f)
            )
            if (uiState.chatMessages.isNotEmpty()) {
                TextButton(
                    onClick = onClearOutputs,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("copilot_reset_advisory_button")
                ) {
                    Text(
                        text = stringResource(R.string.copilot_action_clear_outputs),
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan
                    )
                }
            }
        }
    }
}
