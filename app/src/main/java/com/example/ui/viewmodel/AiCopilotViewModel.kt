package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiCopilotRepository
import com.example.data.ai.BitmapDownscaler
import com.example.data.export.IspEvidencePdfExporter
import com.example.data.firebase.CloudPdfEvidenceReport
import com.example.data.firebase.FirestorePdfVaultRepository
import com.example.data.firebase.GoogleAuthProviderContract
import com.example.data.firebase.GoogleVaultUser
import com.example.data.firebase.PdfVaultRepository
import com.example.data.local.HistoryRepository
import com.example.data.local.SettingsRepository
import com.example.domain.ai.AdvisorUiState
import com.example.domain.ai.CopilotChatMessage
import com.example.domain.ai.CopilotMode
import com.example.domain.ai.RedactedTelemetryContext
import com.example.domain.ai.StreamTextUiState
import com.example.domain.ai.TelemetryAiRedactor
import com.example.domain.ai.TicketTone
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.UserSettings
import com.example.domain.security.TelemetryIntegritySigner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "AiCopilotViewModel"

data class AiCopilotUiState(
    val selectedMode: CopilotMode = CopilotMode.ADVISOR,
    val activeContext: RedactedTelemetryContext? = null,
    val advisorState: AdvisorUiState = AdvisorUiState.Idle,
    val chatMessages: List<CopilotChatMessage> = emptyList(),
    val isChatStreaming: Boolean = false,
    val chatError: String? = null,
    val selectedTicketTone: TicketTone = TicketTone.SLA_ESCALATION,
    val ticketExtraNotes: String = "",
    val ticketState: StreamTextUiState = StreamTextUiState.Idle,
    val selectedImageUri: Uri? = null,
    val visionPrompt: String = DEFAULT_VISION_PROMPT,
    val visionState: StreamTextUiState = StreamTextUiState.Idle,
    val sessionRedactedCount: Int = 0,
    val vaultUser: GoogleVaultUser? = null,
    val isAuthBusy: Boolean = false,
    val isVaultSaving: Boolean = false,
    val vaultReports: List<CloudPdfEvidenceReport> = emptyList(),
    val vaultStatusMessage: String? = null
) {
    val totalRedactedCount: Int
        get() = (activeContext?.redactedFieldCount ?: 0) + sessionRedactedCount

    companion object {
        const val DEFAULT_VISION_PROMPT =
            "Inspect the router or modem status lights (or speed-test screenshot) and diagnose any issue with clear fix steps."
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AiCopilotViewModel(
    private val aiRepository: AiCopilotRepository,
    private val historyRepository: HistoryRepository,
    private val settingsRepository: SettingsRepository,
    private val googleAuthManager: GoogleAuthProviderContract? = null,
    private val pdfVaultRepository: PdfVaultRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiCopilotUiState())
    val uiState: StateFlow<AiCopilotUiState> = _uiState.asStateFlow()

    private var latestSettings: UserSettings = UserSettings()
    private var latestHistoryRecord: SpeedTestRecord? = null
    private var hasExplicitPinnedContext: Boolean = false

    private var advisorJob: Job? = null
    private var chatJob: Job? = null
    private var ticketJob: Job? = null
    private var visionJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                historyRepository.observeAllRecords(),
                settingsRepository.settingsFlow
            ) { records, settings ->
                records.firstOrNull() to settings
            }.collect { (latestRecord, settings) ->
                latestSettings = settings
                latestHistoryRecord = latestRecord
                if (!hasExplicitPinnedContext && latestRecord != null) {
                    val context = TelemetryAiRedactor.buildFromRecord(
                        record = latestRecord,
                        promisedDownloadMbps = settings.ispPromisedDownloadMbps,
                        slaThresholdPercent = settings.slaAlertThresholdPercent,
                        sourceLabel = "Latest Speed Test"
                    )
                    _uiState.update { it.copy(activeContext = context) }
                }
            }
        }

        val authManager = googleAuthManager
        val vaultRepo = pdfVaultRepository
        if (authManager != null) {
            viewModelScope.launch {
                authManager.observeAuthUser()
                    .flatMapLatest { user ->
                        _uiState.update { it.copy(vaultUser = user) }
                        if (user != null && vaultRepo != null) {
                            vaultRepo.observeUserReports(user.uid)
                        } else {
                            _uiState.update { it.copy(vaultReports = emptyList()) }
                            emptyFlow()
                        }
                    }
                    .collect { reports ->
                        _uiState.update { it.copy(vaultReports = reports) }
                    }
            }
        }
    }

    fun selectMode(mode: CopilotMode) {
        _uiState.update { it.copy(selectedMode = mode) }
    }

    fun inspectSpeedTestRecord(
        record: SpeedTestRecord,
        sourceLabel: String = "Speed Test Result",
        autoRunAdvisor: Boolean = true
    ) {
        hasExplicitPinnedContext = true
        val redacted = TelemetryAiRedactor.buildFromRecord(
            record = record,
            promisedDownloadMbps = latestSettings.ispPromisedDownloadMbps,
            slaThresholdPercent = latestSettings.slaAlertThresholdPercent,
            sourceLabel = sourceLabel
        )
        _uiState.update {
            it.copy(
                selectedMode = CopilotMode.ADVISOR,
                activeContext = redacted,
                advisorState = AdvisorUiState.Idle,
                ticketState = StreamTextUiState.Idle
            )
        }
        if (autoRunAdvisor) {
            runAdvisorAnalysis()
        }
    }

    fun inspectDiagnostics(
        diagState: DiagnosticsUiState,
        latestRecord: SpeedTestRecord? = latestHistoryRecord,
        autoRunAdvisor: Boolean = true
    ) {
        hasExplicitPinnedContext = true
        val redacted = TelemetryAiRedactor.buildFromDiagnostics(
            diagState = diagState,
            latestRecord = latestRecord ?: latestHistoryRecord,
            promisedDownloadMbps = latestSettings.ispPromisedDownloadMbps,
            slaThresholdPercent = latestSettings.slaAlertThresholdPercent
        )
        _uiState.update {
            it.copy(
                selectedMode = CopilotMode.ADVISOR,
                activeContext = redacted,
                advisorState = AdvisorUiState.Idle,
                ticketState = StreamTextUiState.Idle
            )
        }
        if (autoRunAdvisor) {
            runAdvisorAnalysis()
        }
    }

    fun openTicketDrafterForRecord(
        record: SpeedTestRecord,
        sourceLabel: String = "Speed Test Result"
    ) {
        hasExplicitPinnedContext = true
        val redacted = TelemetryAiRedactor.buildFromRecord(
            record = record,
            promisedDownloadMbps = latestSettings.ispPromisedDownloadMbps,
            slaThresholdPercent = latestSettings.slaAlertThresholdPercent,
            sourceLabel = sourceLabel
        )
        _uiState.update {
            it.copy(
                selectedMode = CopilotMode.ISP_TICKET,
                activeContext = redacted,
                ticketState = StreamTextUiState.Idle
            )
        }
        generateIspTicket()
    }

    fun runAdvisorAnalysis() {
        val context = ensureTelemetryContext()
        advisorJob?.cancel()
        advisorJob = viewModelScope.launch {
            _uiState.update { it.copy(advisorState = AdvisorUiState.Loading) }
            try {
                val verdict = aiRepository.analyzeNetwork(context)
                _uiState.update { it.copy(advisorState = AdvisorUiState.Success(verdict)) }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Advisor analysis timed out after fallback attempt", e)
                _uiState.update {
                    it.copy(advisorState = AdvisorUiState.Error("Analysis timed out. Please check your connection and try again."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Advisor analysis failed", e)
                _uiState.update {
                    it.copy(advisorState = AdvisorUiState.Error(e.localizedMessage ?: "AI network analysis failed."))
                }
            }
        }
    }

    fun sendChatMessage(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        val scrubbed = TelemetryAiRedactor.scrubText(
            input = trimmed,
            knownSsids = listOfNotNull(latestHistoryRecord?.wifiSsid)
        )
        val userMessage = CopilotChatMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = scrubbed.text
        )
        val assistantId = UUID.randomUUID().toString()
        val priorHistory = _uiState.value.chatMessages

        chatJob?.cancel()
        _uiState.update { state ->
            state.copy(
                chatMessages = state.chatMessages + userMessage + CopilotChatMessage(
                    id = assistantId,
                    isUser = false,
                    text = "",
                    isStreaming = true
                ),
                isChatStreaming = true,
                chatError = null,
                sessionRedactedCount = state.sessionRedactedCount + scrubbed.redactedCount
            )
        }

        val activeContext = _uiState.value.activeContext
        chatJob = viewModelScope.launch {
            try {
                val (finalText, _) = aiRepository.streamTroubleshootingReply(
                    context = activeContext,
                    history = priorHistory,
                    userMessage = scrubbed.text,
                    onChunk = { accumulated ->
                        _uiState.update { state ->
                            state.copy(
                                chatMessages = state.chatMessages.map { msg ->
                                    if (msg.id == assistantId) {
                                        msg.copy(text = accumulated, isStreaming = true)
                                    } else {
                                        msg
                                    }
                                }
                            )
                        }
                    }
                )
                _uiState.update { state ->
                    state.copy(
                        chatMessages = state.chatMessages.map { msg ->
                            if (msg.id == assistantId) {
                                msg.copy(text = finalText, isStreaming = false)
                            } else {
                                msg
                            }
                        },
                        isChatStreaming = false
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat response timed out after fallback attempt", e)
                removeStreamingPlaceholderAndSetChatError(
                    assistantId,
                    "Response timed out. Please try sending your question again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat troubleshooting failed", e)
                removeStreamingPlaceholderAndSetChatError(
                    assistantId,
                    e.localizedMessage ?: "Troubleshooting reply failed."
                )
            }
        }
    }

    private fun removeStreamingPlaceholderAndSetChatError(assistantId: String, message: String) {
        _uiState.update { state ->
            state.copy(
                chatMessages = state.chatMessages.filterNot { it.id == assistantId && it.text.isBlank() }
                    .map { if (it.id == assistantId) it.copy(isStreaming = false) else it },
                isChatStreaming = false,
                chatError = message
            )
        }
    }

    fun resetChat() {
        chatJob?.cancel()
        _uiState.update {
            it.copy(
                chatMessages = emptyList(),
                isChatStreaming = false,
                chatError = null
            )
        }
    }

    fun selectTicketTone(tone: TicketTone) {
        _uiState.update { it.copy(selectedTicketTone = tone) }
    }

    fun updateTicketExtraNotes(notes: String) {
        _uiState.update { it.copy(ticketExtraNotes = notes) }
    }

    fun generateIspTicket() {
        val context = ensureTelemetryContext()
        val tone = _uiState.value.selectedTicketTone
        val rawNotes = _uiState.value.ticketExtraNotes.trim()
        val scrubbedNotes = TelemetryAiRedactor.scrubText(
            input = rawNotes,
            knownSsids = listOfNotNull(latestHistoryRecord?.wifiSsid)
        )

        ticketJob?.cancel()
        ticketJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    ticketState = StreamTextUiState.Loading,
                    sessionRedactedCount = it.sessionRedactedCount + scrubbedNotes.redactedCount
                )
            }
            try {
                val (fullDraft, modelUsed) = aiRepository.streamIspTicketDraft(
                    context = context,
                    tone = tone,
                    extraNotes = scrubbedNotes.text,
                    onChunk = { accumulated ->
                        if (accumulated.isNotBlank()) {
                            _uiState.update { it.copy(ticketState = StreamTextUiState.Streaming(accumulated)) }
                        }
                    }
                )
                _uiState.update {
                    it.copy(ticketState = StreamTextUiState.Success(fullDraft, modelUsed))
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "ISP ticket generation timed out after fallback attempt", e)
                _uiState.update {
                    it.copy(ticketState = StreamTextUiState.Error("Ticket generation timed out. Please retry."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "ISP ticket generation failed", e)
                _uiState.update {
                    it.copy(ticketState = StreamTextUiState.Error(e.localizedMessage ?: "Failed to draft ISP ticket."))
                }
            }
        }
    }

    fun selectVisionImage(uri: Uri?) {
        _uiState.update {
            it.copy(
                selectedImageUri = uri,
                visionState = StreamTextUiState.Idle
            )
        }
    }

    fun updateVisionPrompt(prompt: String) {
        _uiState.update { it.copy(visionPrompt = prompt) }
    }

    fun analyzeSelectedPhoto(context: Context) {
        val uri = _uiState.value.selectedImageUri
        if (uri == null) {
            _uiState.update {
                it.copy(visionState = StreamTextUiState.Error("Select a router photo or speed-test screenshot first."))
            }
            return
        }

        val rawPrompt = _uiState.value.visionPrompt.ifBlank { AiCopilotUiState.DEFAULT_VISION_PROMPT }
        val scrubbedPrompt = TelemetryAiRedactor.scrubText(
            input = rawPrompt,
            knownSsids = listOfNotNull(latestHistoryRecord?.wifiSsid)
        )
        val telemetryContext = _uiState.value.activeContext

        visionJob?.cancel()
        visionJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    visionState = StreamTextUiState.Loading,
                    sessionRedactedCount = it.sessionRedactedCount + scrubbedPrompt.redactedCount
                )
            }
            var decodedBitmap: android.graphics.Bitmap? = null
            try {
                val bitmap = BitmapDownscaler.decodeAndScaleFromUri(context.applicationContext, uri)
                decodedBitmap = bitmap
                val (fullAnalysis, modelUsed) = aiRepository.streamVisionAnalysis(
                    bitmap = bitmap,
                    userPrompt = scrubbedPrompt.text,
                    context = telemetryContext,
                    onChunk = { accumulated ->
                        if (accumulated.isNotBlank()) {
                            _uiState.update { it.copy(visionState = StreamTextUiState.Streaming(accumulated)) }
                        }
                    }
                )
                _uiState.update {
                    it.copy(visionState = StreamTextUiState.Success(fullAnalysis, modelUsed))
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Vision analysis timed out after fallback attempt", e)
                _uiState.update {
                    it.copy(visionState = StreamTextUiState.Error("Image analysis timed out. Please try again."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Vision analysis failed", e)
                _uiState.update {
                    it.copy(visionState = StreamTextUiState.Error(e.localizedMessage ?: "Failed to analyze image."))
                }
            } finally {
                decodedBitmap?.let { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
        }
    }

    fun trySilentGoogleSignIn(activityContext: Context) {
        val auth = googleAuthManager ?: return
        if (_uiState.value.vaultUser != null || _uiState.value.isAuthBusy) return
        viewModelScope.launch {
            auth.signInSilently(activityContext).onSuccess { user ->
                if (user != null) {
                    _uiState.update { it.copy(vaultUser = user) }
                }
            }
        }
    }

    fun signInWithGoogle(activityContext: Context) {
        val auth = googleAuthManager ?: return
        if (_uiState.value.isAuthBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthBusy = true, vaultStatusMessage = null) }
            auth.signInInteractive(activityContext)
                .onSuccess { user ->
                    _uiState.update {
                        it.copy(
                            vaultUser = user,
                            isAuthBusy = false,
                            vaultStatusMessage = "Signed in as ${user.displayName}"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isAuthBusy = false,
                            vaultStatusMessage = err.localizedMessage ?: "Google Sign-In did not complete."
                        )
                    }
                }
        }
    }

    fun signOutGoogle(context: Context) {
        val auth = googleAuthManager ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthBusy = true) }
            auth.signOut(context)
            _uiState.update {
                it.copy(
                    vaultUser = null,
                    vaultReports = emptyList(),
                    isAuthBusy = false,
                    vaultStatusMessage = "Signed out of Firebase Cloud Vault."
                )
            }
        }
    }

    fun exportAndOptionallySaveCurrentPdf(
        context: Context,
        saveToCloudVault: Boolean = false
    ) {
        val state = _uiState.value
        val record = latestHistoryRecord
        val downloadMbps = record?.downloadMbps ?: 0.0
        val uploadMbps = record?.uploadMbps ?: 0.0
        val latencyMs = record?.pingMs ?: 0.0

        val (title, healthGrade, summaryMarkdown) = buildCurrentPdfReportContent(state)

        viewModelScope.launch {
            _uiState.update { it.copy(isVaultSaving = saveToCloudVault, vaultStatusMessage = null) }
            val shareResult = IspEvidencePdfExporter.shareAiCopilotPdf(
                context = context,
                reportTitle = title,
                reportCategory = "AI_COPILOT_AUDIT",
                downloadMbps = downloadMbps,
                uploadMbps = uploadMbps,
                latencyMs = latencyMs,
                healthGrade = healthGrade,
                summaryMarkdown = summaryMarkdown,
                redactedMode = latestSettings.redactSensitiveExports
            )
            shareResult
                .onSuccess { digest ->
                    val user = state.vaultUser
                    val repo = pdfVaultRepository
                    if (saveToCloudVault && user != null && repo != null) {
                        repo.savePdfReport(
                            userId = user.uid,
                            reportTitle = title,
                            reportCategory = "AI_COPILOT_AUDIT",
                            downloadMbps = downloadMbps,
                            uploadMbps = uploadMbps,
                            latencyMs = latencyMs,
                            healthGrade = healthGrade,
                            summaryMarkdown = summaryMarkdown,
                            integrityHmacHex = digest.hmacSignatureHex,
                            redactedMode = latestSettings.redactSensitiveExports
                        ).onSuccess {
                            _uiState.update {
                                it.copy(
                                    isVaultSaving = false,
                                    vaultStatusMessage = "PDF exported and synced to Firebase Cloud Vault."
                                )
                            }
                        }.onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isVaultSaving = false,
                                    vaultStatusMessage = "PDF exported locally; cloud sync error: ${err.localizedMessage ?: "failed"}"
                                )
                            }
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isVaultSaving = false,
                                vaultStatusMessage = "Signed PDF report ready to share."
                            )
                        }
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isVaultSaving = false,
                            vaultStatusMessage = err.localizedMessage ?: "Failed to export PDF report."
                        )
                    }
                }
        }
    }

    fun saveCurrentReportToCloudVaultOnly(context: Context) {
        val state = _uiState.value
        val user = state.vaultUser ?: return
        val repo = pdfVaultRepository ?: return
        val record = latestHistoryRecord
        val downloadMbps = record?.downloadMbps ?: 0.0
        val uploadMbps = record?.uploadMbps ?: 0.0
        val latencyMs = record?.pingMs ?: 0.0
        val (title, healthGrade, summaryMarkdown) = buildCurrentPdfReportContent(state)
        val signer = TelemetryIntegritySigner.forContext(context)
        val canonicalPayload =
            "v1|cat=AI_COPILOT_AUDIT|title=$title|grade=$healthGrade|dl=$downloadMbps|ul=$uploadMbps|rtt=$latencyMs|body=${summaryMarkdown.take(3500)}"
        val digest = signer.signCanonicalPayload(canonicalPayload)

        viewModelScope.launch {
            _uiState.update { it.copy(isVaultSaving = true, vaultStatusMessage = null) }
            repo.savePdfReport(
                userId = user.uid,
                reportTitle = title,
                reportCategory = "AI_COPILOT_AUDIT",
                downloadMbps = downloadMbps,
                uploadMbps = uploadMbps,
                latencyMs = latencyMs,
                healthGrade = healthGrade,
                summaryMarkdown = summaryMarkdown,
                integrityHmacHex = digest.hmacSignatureHex,
                redactedMode = latestSettings.redactSensitiveExports
            ).onSuccess {
                _uiState.update {
                    it.copy(
                        isVaultSaving = false,
                        vaultStatusMessage = "Signed PDF evidence record saved to Firebase Cloud Vault."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isVaultSaving = false,
                        vaultStatusMessage = err.localizedMessage ?: "Failed to save PDF report to Cloud Vault."
                    )
                }
            }
        }
    }

    fun reExportCloudReportAsPdf(context: Context, report: CloudPdfEvidenceReport) {
        viewModelScope.launch {
            IspEvidencePdfExporter.shareAiCopilotPdf(
                context = context,
                reportTitle = report.reportTitle,
                reportCategory = report.reportCategory,
                downloadMbps = report.downloadMbps,
                uploadMbps = report.uploadMbps,
                latencyMs = report.latencyMs,
                healthGrade = report.healthGrade,
                summaryMarkdown = report.summaryMarkdown,
                redactedMode = report.redactedMode
            ).onFailure { err ->
                _uiState.update {
                    it.copy(vaultStatusMessage = err.localizedMessage ?: "Failed to export cloud PDF report.")
                }
            }
        }
    }

    fun deleteCloudReport(reportId: String) {
        val user = _uiState.value.vaultUser ?: return
        val repo = pdfVaultRepository ?: return
        viewModelScope.launch {
            repo.deletePdfReport(user.uid, reportId)
                .onSuccess {
                    _uiState.update { it.copy(vaultStatusMessage = "Removed PDF report from Cloud Vault.") }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(vaultStatusMessage = err.localizedMessage ?: "Failed to delete cloud PDF report.")
                    }
                }
        }
    }

    fun clearVaultStatusMessage() {
        _uiState.update { it.copy(vaultStatusMessage = null) }
    }

    private fun buildCurrentPdfReportContent(state: AiCopilotUiState): Triple<String, String, String> {
        val contextBlock = state.activeContext?.promptPayload ?: "Redacted PulseNet Telemetry Audit"
        val advisorSuccess = state.advisorState as? AdvisorUiState.Success
        val ticketSuccess = state.ticketState as? StreamTextUiState.Success
        val visionSuccess = state.visionState as? StreamTextUiState.Success

        val grade = advisorSuccess?.verdict?.let {
            FirestorePdfVaultRepository.normalizeGradeForFirestore(it.healthGrade)
        } ?: latestHistoryRecord?.bufferbloatGrade?.code?.let {
            FirestorePdfVaultRepository.normalizeGradeForFirestore(it)
        } ?: "A"

        val title = when {
            advisorSuccess != null -> "PulseNet AI Audit (Grade $grade): ${advisorSuccess.verdict.headline}".take(160)
            ticketSuccess != null -> "PulseNet ISP SLA Support & Escalation Evidence".take(160)
            visionSuccess != null -> "PulseNet Router & Hardware Vision Audit".take(160)
            else -> "PulseNet Network Telemetry & SLA Evidence Report"
        }

        val body = buildString {
            appendLine("=== 1. REDACTED TELEMETRY CONTEXT ===")
            appendLine(contextBlock)
            if (advisorSuccess != null) {
                val v = advisorSuccess.verdict
                appendLine()
                appendLine("=== 2. GEMINI AI NETWORK ADVISOR VERDICT ===")
                appendLine("Health Grade: ${v.healthGrade} | Headline: ${v.headline}")
                appendLine("Primary Bottleneck: ${v.primaryBottleneck}")
                appendLine("Summary: ${v.summary}")
                appendLine("Estimated Impact: ${v.estimatedImpact}")
                v.actionSteps.forEachIndexed { idx, step ->
                    appendLine("${idx + 1}. [${step.priority}] ${step.title}: ${step.detail}")
                }
            }
            if (ticketSuccess != null) {
                appendLine()
                appendLine("=== 3. ISP SUPPORT & SLA COMPLAINT DRAFT ===")
                appendLine(ticketSuccess.text)
            }
            if (visionSuccess != null) {
                appendLine()
                appendLine("=== 4. ROUTER & SCREENSHOT VISION ANALYSIS ===")
                appendLine(visionSuccess.text)
            }
        }.trim().take(4000)

        return Triple(title, grade, body)
    }

    private fun ensureTelemetryContext(): RedactedTelemetryContext {
        val current = _uiState.value.activeContext
        if (current != null) return current
        val fallback = latestHistoryRecord?.let { record ->
            TelemetryAiRedactor.buildFromRecord(
                record = record,
                promisedDownloadMbps = latestSettings.ispPromisedDownloadMbps,
                slaThresholdPercent = latestSettings.slaAlertThresholdPercent,
                sourceLabel = "Latest Speed Test"
            )
        } ?: RedactedTelemetryContext(
            sourceLabel = "General Network Audit",
            summaryLine = "No speed test saved yet • General Wi-Fi & Router guidance",
            promptPayload = "No speed test has been recorded yet. Provide a concise baseline Wi-Fi, router QoS, DNS, and latency checklist for a residential broadband link."
        )
        _uiState.update { it.copy(activeContext = fallback) }
        return fallback
    }

    companion object {
        fun factory(
            aiRepository: AiCopilotRepository,
            historyRepository: HistoryRepository,
            settingsRepository: SettingsRepository,
            googleAuthManager: GoogleAuthProviderContract? = null,
            pdfVaultRepository: PdfVaultRepository? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AiCopilotViewModel(
                    aiRepository = aiRepository,
                    historyRepository = historyRepository,
                    settingsRepository = settingsRepository,
                    googleAuthManager = googleAuthManager,
                    pdfVaultRepository = pdfVaultRepository
                ) as T
            }
        }
    }
}
