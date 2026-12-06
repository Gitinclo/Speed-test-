package com.example.domain.ai

import org.json.JSONObject

enum class CopilotMode(val label: String) {
    ADVISOR("Advisor"),
    CHAT("Chat"),
    ISP_TICKET("ISP Ticket"),
    VISION("Vision")
}

enum class TicketTone(
    val label: String,
    val guidance: String
) {
    STANDARD_SUPPORT(
        label = "Standard Support",
        guidance = "Polite, clear, structured customer support ticket with measured metrics and clear requested next steps."
    ),
    SLA_ESCALATION(
        label = "SLA Escalation",
        guidance = "Firm, evidence-driven formal SLA breach escalation citing measured shortfall against subscribed plan speed and requesting credit or line remediation."
    ),
    TECHNICAL_TIER2(
        label = "Tier-2 NOC",
        guidance = "Concise engineering handoff for Tier-2/NOC technicians highlighting latency under load, bufferbloat, packet loss, DNS/routing, and dual-stack observations."
    )
}

data class RedactedTelemetryContext(
    val sourceLabel: String,
    val summaryLine: String,
    val promptPayload: String,
    val redactedFieldCount: Int = 0,
    val redactedCategories: List<String> = emptyList(),
    val hasSpeedTestData: Boolean = false,
    val hasDiagnosticsData: Boolean = false
)

data class AdvisorActionStep(
    val title: String,
    val detail: String,
    val priority: String
)

data class NetworkAdvisorVerdict(
    val healthGrade: String,
    val headline: String,
    val primaryBottleneck: String,
    val summary: String,
    val estimatedImpact: String,
    val actionSteps: List<AdvisorActionStep>,
    val modelUsed: String
)

data class CopilotChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val isStreaming: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis()
)

sealed interface AdvisorUiState {
    data object Idle : AdvisorUiState
    data object Loading : AdvisorUiState
    data class Success(val verdict: NetworkAdvisorVerdict) : AdvisorUiState
    data class Error(val message: String) : AdvisorUiState
}

sealed interface StreamTextUiState {
    data object Idle : StreamTextUiState
    data object Loading : StreamTextUiState
    data class Streaming(val text: String) : StreamTextUiState
    data class Success(val text: String, val modelUsed: String) : StreamTextUiState
    data class Error(val message: String) : StreamTextUiState
}

object AdvisorVerdictParser {
    private val allowedGrades = setOf("A+", "A", "B", "C", "D", "F")

    /**
     * Parses raw schema-enforced JSON directly from Gemini without regex or markdown fence stripping.
     */
    fun parse(rawJson: String, modelUsed: String): NetworkAdvisorVerdict {
        val json = JSONObject(rawJson.trim())
        val rawGrade = json.optString("healthGrade", "B").trim().uppercase()
        val healthGrade = if (rawGrade in allowedGrades) rawGrade else "B"
        val headline = json.getString("headline").trim()
        val primaryBottleneck = json.getString("primaryBottleneck").trim()
        val summary = json.getString("summary").trim()
        val estimatedImpact = json.optString("estimatedImpact", "Improved throughput stability and responsiveness").trim()
        val stepsArray = json.getJSONArray("actionSteps")
        val steps = buildList {
            for (i in 0 until stepsArray.length()) {
                val obj = stepsArray.getJSONObject(i)
                add(
                    AdvisorActionStep(
                        title = obj.getString("title").trim(),
                        detail = obj.getString("detail").trim(),
                        priority = obj.optString("priority", "MEDIUM").trim().uppercase()
                    )
                )
            }
        }
        return NetworkAdvisorVerdict(
            healthGrade = healthGrade,
            headline = headline,
            primaryBottleneck = primaryBottleneck,
            summary = summary,
            estimatedImpact = estimatedImpact,
            actionSteps = steps,
            modelUsed = modelUsed
        )
    }
}
