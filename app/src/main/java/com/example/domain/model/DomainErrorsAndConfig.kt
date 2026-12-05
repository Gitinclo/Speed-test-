package com.example.domain.model

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException

/**
 * Typed domain error hierarchy for network speed tests and deep diagnostics.
 * Replaces ad-hoc string matching with deterministic error classification.
 */
sealed class NetworkDiagnosticError(val code: String, val userMessage: String) {
    data object Offline : NetworkDiagnosticError(
        code = "NET_OFFLINE",
        userMessage = "No active network connection is available."
    )

    data class BlockedEndpoint(val reason: String) : NetworkDiagnosticError(
        code = "NET_ENDPOINT_BLOCKED",
        userMessage = reason
    )

    data class Timeout(val phase: String) : NetworkDiagnosticError(
        code = "NET_TIMEOUT",
        userMessage = "Timed out while measuring $phase. Check link stability and retry."
    )

    data class HttpFailure(val statusCode: Int, val detail: String) : NetworkDiagnosticError(
        code = "NET_HTTP_$statusCode",
        userMessage = "Server responded with HTTP $statusCode ($detail)."
    )

    data class ProbeFailed(val detail: String) : NetworkDiagnosticError(
        code = "NET_PROBE_FAILED",
        userMessage = detail
    )

    data object Cancelled : NetworkDiagnosticError(
        code = "NET_CANCELLED",
        userMessage = "Measurement was cancelled."
    )

    companion object {
        fun fromThrowable(error: Throwable, phase: String = "network probe"): NetworkDiagnosticError = when (error) {
            is CancellationException -> Cancelled
            is SocketTimeoutException -> Timeout(phase)
            is UnknownHostException -> ProbeFailed("Unable to resolve test server host.")
            is IOException -> {
                val msg = error.message.orEmpty()
                if (msg.contains("Blocked", ignoreCase = true)) {
                    BlockedEndpoint(msg)
                } else {
                    ProbeFailed(msg.ifBlank { "Network I/O error during $phase." })
                }
            }
            else -> ProbeFailed(error.message ?: "Unexpected failure during $phase.")
        }
    }
}

/**
 * Typed domain error hierarchy for subscription lifecycle, Play Billing, and guardrail blocks.
 */
sealed class BillingEntitlementError(val code: String, val userMessage: String) {
    data object LocalPreviewDisabledInRelease : BillingEntitlementError(
        code = "BILLING_PREVIEW_DISABLED",
        userMessage = "Local entitlement preview is disabled in release builds."
    )

    data class DuplicateEventReplay(val idempotencyKey: String) : BillingEntitlementError(
        code = "BILLING_DUPLICATE_REPLAY",
        userMessage = "Billing event $idempotencyKey was already processed."
    )

    data class StaleEventRejected(val eventTimestampMillis: Long) : BillingEntitlementError(
        code = "BILLING_STALE_EVENT",
        userMessage = "Ignored out-of-order billing event ($eventTimestampMillis)."
    )

    data class InvalidStateTransition(val reason: String) : BillingEntitlementError(
        code = "BILLING_INVALID_TRANSITION",
        userMessage = reason
    )

    data class PlayBillingUnavailable(val detail: String) : BillingEntitlementError(
        code = "BILLING_STORE_UNAVAILABLE",
        userMessage = detail
    )

    data class QuotaExceeded(val reason: String) : BillingEntitlementError(
        code = "GUARDRAIL_QUOTA_EXCEEDED",
        userMessage = reason
    )
}

/**
 * Centralized benchmark, timeout, connection pool, and UI sampling constants.
 */
object MeasurementConfig {
    const val MAX_DISPATCHER_REQUESTS = 64
    const val MAX_REQUESTS_PER_HOST = 16
    const val CONNECTION_POOL_MAX_IDLE = 16
    const val CONNECTION_POOL_KEEP_ALIVE_MINUTES = 2L
    const val HTTP2_PING_INTERVAL_SECONDS = 15L
    const val CONNECT_TIMEOUT_SECONDS = 10L
    const val READ_TIMEOUT_SECONDS = 25L
    const val WRITE_TIMEOUT_SECONDS = 25L

    const val SINGLE_STREAM_POOL_MAX_IDLE = 1
    const val SINGLE_STREAM_POOL_KEEP_ALIVE_SECONDS = 30L
    const val SINGLE_STREAM_MAX_REQUESTS = 2
    const val SINGLE_STREAM_MAX_PER_HOST = 1

    const val UI_SAMPLE_INTERVAL_MS = 100L // 10 Hz throttled sampling
    const val ROLLING_THROUGHPUT_WINDOW_MS = 600L
    const val MAX_CHART_SAMPLES = 200
    const val DEFAULT_WARMUP_MS = 1_500L
    const val DEFAULT_PARALLEL_STREAMS = 6
    const val MAX_PARALLEL_STREAMS = 8
    const val DEFAULT_DURATION_SECONDS = 12
}
