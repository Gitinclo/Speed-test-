package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.domain.ai.AdvisorVerdictParser
import com.example.domain.ai.CopilotChatMessage
import com.example.domain.ai.DecisionEvaluationParser
import com.example.domain.ai.NetworkAdvisorVerdict
import com.example.domain.ai.NetworkDecisionEvaluation
import com.example.domain.ai.RedactedTelemetryContext
import com.example.domain.ai.TicketTone
import java.util.Locale
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "PulseNetGeminiRepo"

internal const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
internal const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

interface AiCopilotRepository {
    suspend fun analyzeNetwork(context: RedactedTelemetryContext): NetworkAdvisorVerdict

    suspend fun streamTroubleshootingReply(
        context: RedactedTelemetryContext?,
        history: List<CopilotChatMessage>,
        userMessage: String,
        onChunk: (String) -> Unit
    ): Pair<String, String>

    suspend fun streamIspTicketDraft(
        context: RedactedTelemetryContext,
        tone: TicketTone,
        extraNotes: String,
        onChunk: (String) -> Unit
    ): Pair<String, String>

    suspend fun streamVisionAnalysis(
        bitmap: Bitmap,
        userPrompt: String,
        context: RedactedTelemetryContext?,
        onChunk: (String) -> Unit
    ): Pair<String, String>

    suspend fun evaluateNetworkDecision(
        recordId: Long,
        context: RedactedTelemetryContext,
        promisedDownloadMbps: Double = 100.0,
        slaThresholdPercent: Int = 70
    ): NetworkDecisionEvaluation
}

class FirebaseAiCopilotRepository : AiCopilotRepository {

    private val advisorSystemInstruction = content {
        text(
            "You are PulseNet AI, a principal network diagnostics engineer. Analyze the redacted network " +
                "telemetry objectively using decimal Mbps and millisecond latency units. Identify the most " +
                "likely root cause (Wi-Fi interference, router bufferbloat, WAN/ISP congestion, DNS/protocol " +
                "overhead, or healthy link) and output concise, practical remediation steps."
        )
    }

    private val generalSystemInstruction = content {
        text(
            "You are PulseNet AI, a senior Wi-Fi, routing, and ISP troubleshooting engineer embedded in " +
                "the PulseNet Android speed-test app. Give crisp, actionable, accurate networking guidance. " +
                "Respect redacted placeholders ([REDACTED_SSID], [REDACTED_IP]) and never ask users to " +
                "expose passwords or sensitive credentials."
        )
    }

    private val advisorSchema = Schema.obj(
        properties = mapOf(
            "healthGrade" to Schema.enumeration(
                values = listOf("A+", "A", "B", "C", "D", "F"),
                description = "Overall network health grade from A+ (excellent) to F (severely degraded)"
            ),
            "headline" to Schema.string(
                description = "Short, high-signal 5-10 word diagnosis headline"
            ),
            "primaryBottleneck" to Schema.string(
                description = "Concise bottleneck label, e.g. Router Bufferbloat, Wi-Fi Congestion, ISP Throttling, Healthy Link"
            ),
            "summary" to Schema.string(
                description = "2-3 sentence plain-English root-cause interpretation grounded in the telemetry"
            ),
            "estimatedImpact" to Schema.string(
                description = "Expected real-world improvement after applying the top fixes"
            ),
            "actionSteps" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Actionable step title"),
                        "detail" to Schema.string(description = "Specific instructions to execute the fix"),
                        "priority" to Schema.enumeration(
                            values = listOf("HIGH", "MEDIUM", "LOW"),
                            description = "Execution priority"
                        )
                    )
                ),
                description = "Ordered list of 3 to 5 prioritized fixes"
            )
        )
    )

    private val decisionSystemInstruction = content {
        text(
            "You are PulseNet Decision Engine, a strict calibrated network quality evaluator. " +
                "Given redacted decimal Mbps throughput, idle/loaded latency, jitter, packet loss, " +
                "bufferbloat grade, and ISP SLA floor, return a calibrated JSON scorecard with an " +
                "integer 0-100 overallScore, S/A/B/C/D/F tierGrade, concise category, exact yes/no " +
                "readiness booleans for competitive gaming, HD video calls, 4K streaming, and whether " +
                "an ISP SLA dispute ticket is warranted, plus a 1-sentence reason and 1-sentence action."
        )
    }

    private val decisionSchema = Schema.obj(
        properties = mapOf(
            "overallScore" to Schema.integer(
                description = "Calibrated integer score from 0 to 100 reflecting overall network quality"
            ),
            "tierGrade" to Schema.enumeration(
                values = listOf("S", "A", "B", "C", "D", "F"),
                description = "Tier badge from S (92-100) down to F (<40)"
            ),
            "category" to Schema.string(
                description = "2-3 word classification label such as Ultra-Responsive Link, Balanced Broadband, Bufferbloat Constrained, or ISP SLA Shortfall"
            ),
            "gamingReady" to Schema.boolean(
                description = "True only if ping, jitter, bufferbloat, and loss support low-latency online gaming"
            ),
            "videoCallReady" to Schema.boolean(
                description = "True if download, upload, ping, and jitter reliably sustain HD video conferencing"
            ),
            "streaming4kReady" to Schema.boolean(
                description = "True if sustained download throughput and low packet loss support 4K UHD streaming"
            ),
            "slaDisputeRecommended" to Schema.boolean(
                description = "True if measured throughput breaches the configured ISP SLA floor or exhibits severe line degradation"
            ),
            "confidencePercent" to Schema.integer(
                description = "Calibration confidence percentage from 50 to 100"
            ),
            "summaryReason" to Schema.string(
                description = "Concise 1-sentence evidence-grounded explanation citing measured metrics"
            ),
            "recommendedAction" to Schema.string(
                description = "Single concrete next action for the user or ISP escalation"
            )
        )
    )

    private fun createAdvisorModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = advisorSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = advisorSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private fun createDecisionModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = decisionSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = decisionSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private fun createGeneralModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = generalSystemInstruction,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    // Lazy initialization ensures App Check runs in MainActivity.onCreate() before Firebase.ai is touched.
    private val primaryAdvisorModel by lazy {
        createAdvisorModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW)
    }
    private val fallbackAdvisorModel by lazy {
        createAdvisorModel(FALLBACK_MODEL_NAME, ThinkingLevel.MINIMAL)
    }
    private val primaryDecisionModel by lazy {
        createDecisionModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW)
    }
    private val fallbackDecisionModel by lazy {
        createDecisionModel(FALLBACK_MODEL_NAME, ThinkingLevel.MINIMAL)
    }
    private val primaryGeneralModel by lazy {
        createGeneralModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW)
    }
    private val fallbackGeneralModel by lazy {
        createGeneralModel(FALLBACK_MODEL_NAME, ThinkingLevel.MINIMAL)
    }

    override suspend fun analyzeNetwork(context: RedactedTelemetryContext): NetworkAdvisorVerdict {
        val prompt = buildString {
            appendLine("Diagnose the following redacted PulseNet network telemetry and return the structured JSON assessment.")
            appendLine()
            appendLine(context.promptPayload)
        }

        val (rawJson, modelUsed) = runWithFallback(
            primary = primaryAdvisorModel,
            fallback = fallbackAdvisorModel
        ) { model, modelName ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            val output = buffer.toString()
            if (output.isBlank()) {
                throw IllegalStateException("Gemini returned an empty diagnostic response.")
            }
            output to modelName
        }

        return AdvisorVerdictParser.parse(rawJson = rawJson, modelUsed = modelUsed)
    }

    override suspend fun evaluateNetworkDecision(
        recordId: Long,
        context: RedactedTelemetryContext,
        promisedDownloadMbps: Double,
        slaThresholdPercent: Int
    ): NetworkDecisionEvaluation {
        val slaFloorMbps = promisedDownloadMbps * (slaThresholdPercent / 100.0)
        val prompt = buildString {
            appendLine("Score and classify this redacted PulseNet speed test into the strict JSON decision rubric.")
            appendLine(
                String.format(
                    Locale.US,
                    "ISP Plan Benchmark: %.0f Mbps promised, %d%% SLA alert floor (%.1f Mbps).",
                    promisedDownloadMbps,
                    slaThresholdPercent,
                    slaFloorMbps
                )
            )
            appendLine()
            appendLine(context.promptPayload)
        }

        val (rawJson, modelUsed) = runWithFallback(
            primary = primaryDecisionModel,
            fallback = fallbackDecisionModel
        ) { model, modelName ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            val output = buffer.toString()
            if (output.isBlank()) {
                throw IllegalStateException("Gemini returned an empty decision scorecard.")
            }
            output to modelName
        }

        return DecisionEvaluationParser.parse(
            recordId = recordId,
            rawJson = rawJson,
            modelUsed = modelUsed
        )
    }

    override suspend fun streamTroubleshootingReply(
        context: RedactedTelemetryContext?,
        history: List<CopilotChatMessage>,
        userMessage: String,
        onChunk: (String) -> Unit
    ): Pair<String, String> {
        val sdkHistory = buildList {
            if (context != null) {
                add(
                    content("user") {
                        text(
                            "Here is my latest redacted PulseNet network telemetry context for our conversation:\n" +
                                context.promptPayload
                        )
                    }
                )
                add(
                    content("model") {
                        text("Understood. I have your redacted PulseNet telemetry ready. What network or router issue would you like to troubleshoot?")
                    }
                )
            }
            history
                .filter { !it.isStreaming && it.text.isNotBlank() }
                .takeLast(12)
                .forEach { msg ->
                    add(content(if (msg.isUser) "user" else "model") { text(msg.text) })
                }
        }

        return runWithFallback(
            primary = primaryGeneralModel,
            fallback = fallbackGeneralModel
        ) { model, modelName ->
            val chat = model.startChat(history = sdkHistory)
            val accumulated = StringBuilder()
            chat.sendMessageStream(userMessage).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString())
                }
            }
            val output = accumulated.toString()
            if (output.isBlank()) {
                throw IllegalStateException("Gemini returned an empty chat reply.")
            }
            output to modelName
        }
    }

    override suspend fun streamIspTicketDraft(
        context: RedactedTelemetryContext,
        tone: TicketTone,
        extraNotes: String,
        onChunk: (String) -> Unit
    ): Pair<String, String> {
        val prompt = buildString {
            appendLine("Draft a ready-to-send ISP customer support / SLA complaint ticket based strictly on the redacted PulseNet measurements below.")
            appendLine("Requested Tone: ${tone.label} — ${tone.guidance}")
            appendLine("Include:")
            appendLine("1. A clear Subject line")
            appendLine("2. Concise Summary of Observed Issue")
            appendLine("3. Measured Telemetry Evidence (bullet list using only provided metrics)")
            appendLine("4. Concrete Requested Action / Remediation & SLA Review")
            appendLine("Do not invent account numbers or personal details; use placeholders like [Account ID] where needed.")
            if (extraNotes.isNotBlank()) {
                appendLine()
                appendLine("Additional Customer Context (redacted): $extraNotes")
            }
            appendLine()
            appendLine("Redacted Telemetry:")
            appendLine(context.promptPayload)
        }

        return runWithFallback(
            primary = primaryGeneralModel,
            fallback = fallbackGeneralModel
        ) { model, modelName ->
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString())
                }
            }
            val output = accumulated.toString()
            if (output.isBlank()) {
                throw IllegalStateException("Gemini returned an empty ticket draft.")
            }
            output to modelName
        }
    }

    override suspend fun streamVisionAnalysis(
        bitmap: Bitmap,
        userPrompt: String,
        context: RedactedTelemetryContext?,
        onChunk: (String) -> Unit
    ): Pair<String, String> {
        val safeBitmap = BitmapDownscaler.downscaleBitmap(bitmap)
        val ownsScaledCopy = safeBitmap !== bitmap
        val combinedPrompt = buildString {
            appendLine("Analyze this user-provided photo (router/modem LED status panel, Wi-Fi hardware, or speed test screenshot).")
            appendLine("User Request: $userPrompt")
            appendLine("Provide: (1) What you observe visually, (2) Likely meaning or fault diagnosis, and (3) Step-by-step checks or fixes.")
            if (context != null && (context.hasSpeedTestData || context.hasDiagnosticsData)) {
                appendLine()
                appendLine("Optional Correlated Redacted Telemetry:")
                appendLine(context.promptPayload)
            }
        }

        return try {
            val multimodalInput = content {
                image(safeBitmap)
                text(combinedPrompt)
            }

            runWithFallback(
                primary = primaryGeneralModel,
                fallback = fallbackGeneralModel
            ) { model, modelName ->
                val accumulated = StringBuilder()
                model.generateContentStream(multimodalInput).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        onChunk(accumulated.toString())
                    }
                }
                val output = accumulated.toString()
                if (output.isBlank()) {
                    throw IllegalStateException("Gemini returned an empty visual analysis.")
                }
                output to modelName
            }
        } finally {
            if (ownsScaledCopy && !safeBitmap.isRecycled) {
                safeBitmap.recycle()
            }
        }
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, PRIMARY_MODEL_NAME) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL_NAME) timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model ($PRIMARY_MODEL_NAME) hit transient error; failing over", e)
        }

        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, FALLBACK_MODEL_NAME) }
    }
}

internal fun isTransientAiFailure(e: Exception): Boolean {
    if (e is RequestTimeoutException || e is QuotaExceededException) {
        return true
    }
    if (e is ServerException) {
        return isTransientServerErrorMessage(e.message)
    }
    return false
}

internal fun isTransientServerErrorMessage(rawMessage: String?): Boolean {
    val message = rawMessage.orEmpty().lowercase()
    if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
        return false
    }
    return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
        TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
}
