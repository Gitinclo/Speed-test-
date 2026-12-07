package com.example.data.cloud

import com.example.domain.cloud.BillingVerifyRequest
import com.example.domain.cloud.BillingVerifyResponse
import com.example.domain.cloud.CloudQuotaStatusResponse
import com.example.domain.cloud.DeviceDataDeletionResponse
import com.example.domain.cloud.RedactedSyncRecord
import com.example.domain.cloud.TelemetrySyncBatchRequest
import com.example.domain.cloud.TelemetrySyncBatchResponse
import com.example.domain.cloud.TelemetrySyncFetchResponse
import com.example.domain.model.NetworkDiagnosticError
import com.example.domain.model.SpeedTestRecord
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.EndpointValidationResult
import com.example.domain.security.PayloadEnvelopeCipher
import com.example.domain.security.PiiRedactor
import com.example.domain.security.TelemetryIntegritySigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID

sealed interface CloudApiResult<out T> {
    data class Success<T>(
        val data: T,
        val bytesSent: Long,
        val bytesReceived: Long
    ) : CloudApiResult<T>

    data class RateLimited(
        val retryAfterSeconds: Int,
        val message: String
    ) : CloudApiResult<Nothing>

    data class Failure(
        val error: NetworkDiagnosticError,
        val httpStatusCode: Int? = null
    ) : CloudApiResult<Nothing>
}

/**
 * Hardened HTTP client communicating with PulseNet's Google Cloud India (asia-south1)
 * Cloud Run control plane.
 *
 * Security invariants:
 * - Enforces HTTPS-only public endpoints (blocks loopback, RFC 1918, CGNAT, link-local,
 *   metadata IPs, HTTPS->HTTP downgrades, and cross-host redirects).
 * - Signs every write request using the per-installation 256-bit HMAC-SHA256 key managed by
 *   [TelemetryIntegritySigner] without embedding server secrets in the APK.
 * - Redacts sensitive SSID/IP/email fields before serializing telemetry batches.
 */
class CloudControlPlaneClient(
    private val okHttpClient: OkHttpClient,
    private val signer: TelemetryIntegritySigner,
    private val allowLoopbackForTests: Boolean = false
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun validateControlPlaneUrl(rawUrl: String): EndpointValidationResult {
        val normalized = CustomEndpointValidator.normalizeUrl(rawUrl)
        if (allowLoopbackForTests && (normalized.startsWith("http://127.0.0.1:") || normalized.startsWith("http://localhost:"))) {
            return EndpointValidationResult.Allowed(normalizedUrl = normalized, host = "127.0.0.1")
        }
        if (!normalized.startsWith("https://", ignoreCase = true)) {
            return EndpointValidationResult.Rejected("Control plane URL must use HTTPS (https://...).")
        }
        return CustomEndpointValidator.validateUrl(normalized)
    }

    suspend fun syncTelemetryBatch(
        baseUrl: String,
        records: List<SpeedTestRecord>,
        redactSensitive: Boolean,
        encryptPayload: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): CloudApiResult<TelemetrySyncBatchResponse> = withContext(Dispatchers.IO) {
        val validated = validateControlPlaneUrl(baseUrl)
        if (validated is EndpointValidationResult.Rejected) {
            return@withContext CloudApiResult.Failure(
                NetworkDiagnosticError.BlockedEndpoint(validated.reason)
            )
        }
        val safeBase = (validated as EndpointValidationResult.Allowed).normalizedUrl
        val path = "/v1/sync/telemetry"
        val nonce = UUID.randomUUID().toString()
        val keyId = signer.keyFingerprint()
        val redactedRecords = records.map { RedactedSyncRecord.fromDomain(it, redactSensitive) }
        val payload = if (encryptPayload) {
            val plaintextRecordsJson = json.encodeToString(redactedRecords)
            val envelope = signer.encryptTelemetryEnvelope(
                plaintextJson = plaintextRecordsJson,
                timestampMillis = nowMillis,
                nonce = nonce,
                method = "POST",
                path = path
            )
            TelemetrySyncBatchRequest(
                deviceKeyId = keyId,
                clientTimestampMillis = nowMillis,
                idempotencyNonce = nonce,
                records = emptyList(),
                encryptedEnvelope = envelope
            )
        } else {
            TelemetrySyncBatchRequest(
                deviceKeyId = keyId,
                clientTimestampMillis = nowMillis,
                idempotencyNonce = nonce,
                records = redactedRecords,
                encryptedEnvelope = null
            )
        }
        val bodyJson = json.encodeToString(payload)
        executeSignedPost(
            url = "$safeBase$path",
            path = path,
            bodyJson = bodyJson,
            keyId = keyId,
            timestampMillis = nowMillis,
            nonce = nonce,
            extraHeaders = if (encryptPayload) {
                mapOf(PayloadEnvelopeCipher.HEADER_PAYLOAD_ENCRYPTION to PayloadEnvelopeCipher.ENVELOPE_VERSION)
            } else {
                emptyMap()
            },
            parser = { json.decodeFromString<TelemetrySyncBatchResponse>(it) }
        )
    }

    suspend fun verifyBillingEntitlement(
        baseUrl: String,
        packageName: String,
        currentTier: String,
        currentStatus: String,
        rawPurchaseToken: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): CloudApiResult<BillingVerifyResponse> = withContext(Dispatchers.IO) {
        val validated = validateControlPlaneUrl(baseUrl)
        if (validated is EndpointValidationResult.Rejected) {
            return@withContext CloudApiResult.Failure(
                NetworkDiagnosticError.BlockedEndpoint(validated.reason)
            )
        }
        val safeBase = (validated as EndpointValidationResult.Allowed).normalizedUrl
        val path = "/v1/billing/verify"
        val nonce = UUID.randomUUID().toString()
        val keyId = signer.keyFingerprint()
        val tokenHash = PiiRedactor.hashToken(rawPurchaseToken)
        val payload = BillingVerifyRequest(
            deviceKeyId = keyId,
            clientTimestampMillis = nowMillis,
            idempotencyNonce = nonce,
            packageName = packageName,
            currentTier = currentTier,
            currentStatus = currentStatus,
            purchaseTokenHash = tokenHash
        )
        val bodyJson = json.encodeToString(payload)
        val result = executeSignedPost(
            url = "$safeBase$path",
            path = path,
            bodyJson = bodyJson,
            keyId = keyId,
            timestampMillis = nowMillis,
            nonce = nonce,
            parser = { json.decodeFromString<BillingVerifyResponse>(it) }
        )
        if (result is CloudApiResult.Success && result.data.verified && !isValidServerSignatureHex(result.data.serverSignatureHex)) {
            return@withContext CloudApiResult.Failure(
                NetworkDiagnosticError.ProbeFailed("Server billing verification signature is missing or malformed.")
            )
        }
        result
    }

    suspend fun fetchSyncedTelemetry(
        baseUrl: String,
        sinceMillis: Long = 0L,
        limit: Int = 50,
        preferEncryptedResponse: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): CloudApiResult<TelemetrySyncFetchResponse> = withContext(Dispatchers.IO) {
        val validated = validateControlPlaneUrl(baseUrl)
        if (validated is EndpointValidationResult.Rejected) {
            return@withContext CloudApiResult.Failure(
                NetworkDiagnosticError.BlockedEndpoint(validated.reason)
            )
        }
        val safeBase = (validated as EndpointValidationResult.Allowed).normalizedUrl
        val path = "/v1/sync/telemetry"
        val safeSince = sinceMillis.coerceAtLeast(0L)
        val safeLimit = limit.coerceIn(1, 200)
        val nonce = UUID.randomUUID().toString()
        val keyId = signer.keyFingerprint()
        val emptyBodySha = PiiRedactor.sha256Hex("")
        val canonicalRequest = "GET|$path|$nowMillis|$nonce|$emptyBodySha"
        val signedDigest = signer.signCanonicalPayload(
            canonicalPayload = canonicalRequest,
            signedAtUtcMillis = nowMillis
        )
        val requestBuilder = Request.Builder()
            .url("$safeBase$path?since=$safeSince&limit=$safeLimit")
            .get()
            .header("Accept", "application/json")
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")
            .header(HEADER_KEY_ID, keyId)
            .header(HEADER_TIMESTAMP, nowMillis.toString())
            .header(HEADER_NONCE, nonce)
            .header(HEADER_BODY_SHA256, emptyBodySha)
            .header(HEADER_SIGNATURE, signedDigest.hmacSignatureHex)
        if (preferEncryptedResponse) {
            requestBuilder.header(
                PayloadEnvelopeCipher.HEADER_ACCEPT_ENCRYPTION,
                PayloadEnvelopeCipher.ENVELOPE_VERSION
            )
        }

        executeJsonCall(
            request = requestBuilder.build(),
            bytesSent = 0L,
            errorDetail = "control plane rejected telemetry read",
            parser = { raw ->
                val parsed = json.decodeFromString<TelemetrySyncFetchResponse>(raw)
                val envelope = parsed.encryptedEnvelope
                if (envelope != null) {
                    val decryptedJson = signer.decryptTelemetryEnvelope(
                        envelope = envelope,
                        timestampMillis = nowMillis,
                        nonce = nonce,
                        method = "GET",
                        path = path
                    )
                    val decryptedRecords = json.decodeFromString<List<RedactedSyncRecord>>(decryptedJson)
                    parsed.copy(records = decryptedRecords, payloadEncrypted = true)
                } else {
                    parsed
                }
            }
        )
    }

    suspend fun fetchQuotaStatus(
        baseUrl: String
    ): CloudApiResult<CloudQuotaStatusResponse> = withContext(Dispatchers.IO) {
        val validated = validateControlPlaneUrl(baseUrl)
        if (validated is EndpointValidationResult.Rejected) {
            return@withContext CloudApiResult.Failure(
                NetworkDiagnosticError.BlockedEndpoint(validated.reason)
            )
        }
        val safeBase = (validated as EndpointValidationResult.Allowed).normalizedUrl
        val path = "/v1/quota/status"
        val request = Request.Builder()
            .url("$safeBase$path")
            .get()
            .header("Accept", "application/json")
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")
            .header(HEADER_KEY_ID, signer.keyFingerprint())
            .build()
        try {
            okHttpClient.newCall(request).execute().use { response ->
                val respBody = response.body?.string().orEmpty()
                val receivedBytes = respBody.toByteArray(Charsets.UTF_8).size.toLong()
                if (response.code == 429) {
                    val retryAfter = response.header("Retry-After")?.toIntOrNull()?.coerceAtLeast(1) ?: 60
                    return@withContext CloudApiResult.RateLimited(
                        retryAfterSeconds = retryAfter,
                        message = "Control plane rate limit active. Retry in ${retryAfter}s."
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext CloudApiResult.Failure(
                        error = NetworkDiagnosticError.HttpFailure(
                            statusCode = response.code,
                            detail = "control plane quota check failed"
                        ),
                        httpStatusCode = response.code
                    )
                }
                val parsed = json.decodeFromString<CloudQuotaStatusResponse>(respBody)
                CloudApiResult.Success(
                    data = parsed,
                    bytesSent = 0L,
                    bytesReceived = receivedBytes
                )
            }
        } catch (t: Throwable) {
            CloudApiResult.Failure(NetworkDiagnosticError.fromThrowable(t))
        }
    }

    suspend fun deleteDeviceData(
        baseUrl: String,
        nowMillis: Long = System.currentTimeMillis()
    ): CloudApiResult<DeviceDataDeletionResponse> = withContext(Dispatchers.IO) {
        val validated = validateControlPlaneUrl(baseUrl)
        if (validated is EndpointValidationResult.Rejected) {
            return@withContext CloudApiResult.Failure(
                NetworkDiagnosticError.BlockedEndpoint(validated.reason)
            )
        }
        val safeBase = (validated as EndpointValidationResult.Allowed).normalizedUrl
        val path = "/v1/devices/data"
        val nonce = UUID.randomUUID().toString()
        val keyId = signer.keyFingerprint()
        val emptyBodySha = PiiRedactor.sha256Hex("")
        val canonicalRequest = "DELETE|$path|$nowMillis|$nonce|$emptyBodySha"
        val signedDigest = signer.signCanonicalPayload(
            canonicalPayload = canonicalRequest,
            signedAtUtcMillis = nowMillis
        )
        val request = Request.Builder()
            .url("$safeBase$path")
            .delete()
            .header("Accept", "application/json")
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")
            .header(HEADER_KEY_ID, keyId)
            .header(HEADER_TIMESTAMP, nowMillis.toString())
            .header(HEADER_NONCE, nonce)
            .header(HEADER_BODY_SHA256, emptyBodySha)
            .header(HEADER_SIGNATURE, signedDigest.hmacSignatureHex)
            .build()

        executeJsonCall(
            request = request,
            bytesSent = 0L,
            errorDetail = "control plane rejected device data deletion",
            parser = { json.decodeFromString<DeviceDataDeletionResponse>(it) }
        )
    }

    private fun <T> executeSignedPost(
        url: String,
        path: String,
        bodyJson: String,
        keyId: String,
        timestampMillis: Long,
        nonce: String,
        extraHeaders: Map<String, String> = emptyMap(),
        parser: (String) -> T
    ): CloudApiResult<T> {
        val bodyBytes = bodyJson.toByteArray(Charsets.UTF_8)
        val bodySha256 = PiiRedactor.sha256Hex(bodyJson)
        val canonicalRequest = "POST|$path|$timestampMillis|$nonce|$bodySha256"
        val signedDigest = signer.signCanonicalPayload(
            canonicalPayload = canonicalRequest,
            signedAtUtcMillis = timestampMillis
        )
        val requestBuilder = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")
            .header(HEADER_KEY_ID, keyId)
            .header(HEADER_TIMESTAMP, timestampMillis.toString())
            .header(HEADER_NONCE, nonce)
            .header(HEADER_BODY_SHA256, bodySha256)
            .header(HEADER_SIGNATURE, signedDigest.hmacSignatureHex)
        extraHeaders.forEach { (k, v) -> requestBuilder.header(k, v) }

        return executeJsonCall(
            request = requestBuilder.build(),
            bytesSent = bodyBytes.size.toLong(),
            errorDetail = "control plane rejected request",
            parser = parser
        )
    }

    private fun <T> executeJsonCall(
        request: Request,
        bytesSent: Long,
        errorDetail: String,
        parser: (String) -> T
    ): CloudApiResult<T> {
        return try {
            okHttpClient.newCall(request).execute().use { response ->
                val respBody = response.body?.string().orEmpty()
                val receivedBytes = respBody.toByteArray(Charsets.UTF_8).size.toLong()
                if (response.code == 429) {
                    val retryAfter = response.header("Retry-After")?.toIntOrNull()?.coerceAtLeast(1) ?: 60
                    return CloudApiResult.RateLimited(
                        retryAfterSeconds = retryAfter,
                        message = "Control plane rate limit active. Retry in ${retryAfter}s."
                    )
                }
                if (!response.isSuccessful) {
                    return CloudApiResult.Failure(
                        error = NetworkDiagnosticError.HttpFailure(
                            statusCode = response.code,
                            detail = errorDetail
                        ),
                        httpStatusCode = response.code
                    )
                }
                val parsed = parser(respBody)
                CloudApiResult.Success(
                    data = parsed,
                    bytesSent = bytesSent,
                    bytesReceived = receivedBytes
                )
            }
        } catch (t: Throwable) {
            CloudApiResult.Failure(NetworkDiagnosticError.fromThrowable(t))
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val SERVER_SIGNATURE_HEX_REGEX = Regex("^[a-f0-9]{64}$")
        const val HEADER_KEY_ID = "X-PulseNet-Key-Id"
        const val HEADER_TIMESTAMP = "X-PulseNet-Timestamp"
        const val HEADER_NONCE = "X-PulseNet-Nonce"
        const val HEADER_BODY_SHA256 = "X-PulseNet-Body-Sha256"
        const val HEADER_SIGNATURE = "X-PulseNet-Signature"

        fun isValidServerSignatureHex(signatureHex: String): Boolean =
            SERVER_SIGNATURE_HEX_REGEX.matches(signatureHex.trim())
    }
}
