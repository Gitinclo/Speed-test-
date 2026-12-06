package com.example.data.network

import com.example.domain.diagnostics.PqcScanTarget
import com.example.domain.diagnostics.TlsPqcAuditResult
import com.example.domain.diagnostics.TlsPqcReadinessEvaluator
import com.example.domain.model.UserSettings
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.EndpointValidationResult
import com.example.domain.security.HybridTlsTransportPolicy
import com.example.domain.security.SafePublicEndpointDns
import com.example.domain.security.SafePublicEndpointInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@Serializable
private data class ControlPlaneCryptoPostureDto(
    val preferredKeyExchangeGroups: List<String> = emptyList(),
    val negotiatedTlsPolicy: String = "",
    val payloadEncryptionMode: String = ""
)

/**
 * Performs live HTTPS handshake, X.509 certificate, and hybrid Post-Quantum key exchange
 * inspection against validated public endpoints (Cloudflare Edge, PulseNet Control Plane,
 * or user-configured Custom Server).
 */
class TlsPqcReadinessInspector {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun inspectTarget(
        target: PqcScanTarget,
        settings: UserSettings,
        controlPlaneBaseUrl: String,
        payloadEnvelopeEncryptionActive: Boolean
    ): TlsPqcAuditResult = withContext(Dispatchers.IO) {
        val rawUrl = when (target) {
            PqcScanTarget.CLOUDFLARE_EDGE -> "https://speed.cloudflare.com/cdn-cgi/trace"
            PqcScanTarget.CONTROL_PLANE -> {
                val base = controlPlaneBaseUrl.trim().trimEnd('/')
                if (base.isBlank()) {
                    throw IllegalStateException("Configure and save an HTTPS Control Plane URL in Settings first.")
                }
                "$base/v1/security/crypto-posture"
            }
            PqcScanTarget.CUSTOM_SERVER -> {
                val custom = settings.customBaseUrl.trim()
                if (custom.isBlank()) {
                    throw IllegalStateException("Configure an HTTPS Custom Speed Server URL in Settings first.")
                }
                custom
            }
        }

        val validation = CustomEndpointValidator.validateUrl(rawUrl)
        if (validation is EndpointValidationResult.Rejected) {
            throw SecurityException(validation.reason)
        }
        val allowed = validation as EndpointValidationResult.Allowed
        if (!allowed.normalizedUrl.startsWith("https://", ignoreCase = true)) {
            throw SecurityException("TLS & PQC inspection requires an HTTPS endpoint.")
        }

        val capturedHandshake = AtomicReference<Handshake?>(null)
        val tlsStartNs = AtomicLong(0L)
        val tlsDurationNs = AtomicLong(0L)

        val client = OkHttpClient.Builder()
            .connectionSpecs(HybridTlsTransportPolicy.connectionSpecs())
            .dns(SafePublicEndpointDns())
            .addInterceptor(SafePublicEndpointInterceptor())
            .addNetworkInterceptor(SafePublicEndpointInterceptor())
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .eventListener(object : EventListener() {
                override fun secureConnectStart(call: Call) {
                    tlsStartNs.set(System.nanoTime())
                }

                override fun secureConnectEnd(call: Call, handshake: Handshake?) {
                    val start = tlsStartNs.get()
                    if (start > 0L) {
                        tlsDurationNs.set((System.nanoTime() - start).coerceAtLeast(0L))
                    }
                    capturedHandshake.set(handshake)
                }
            })
            .build()

        val request = Request.Builder()
            .url(allowed.normalizedUrl)
            .get()
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")
            .build()

        var responseBodyText = ""
        var serverCryptoPolicyHeader: String? = null
        var finalHandshake: Handshake? = null

        try {
            client.newCall(request).execute().use { response ->
                finalHandshake = response.handshake ?: capturedHandshake.get()
                serverCryptoPolicyHeader = response.header("X-PulseNet-Crypto-Policy")
                responseBodyText = response.body?.string().orEmpty().take(8_192)
            }
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }

        val handshake = finalHandshake
            ?: throw IllegalStateException("TLS handshake metadata was unavailable for ${allowed.host}.")

        var tlsProtocol = handshake.tlsVersion.javaName
        val cipherSuite = handshake.cipherSuite.javaName
        val leafCert = handshake.peerCertificates.firstOrNull() as? X509Certificate
        val (certAlgo, certBits) = describePublicKey(leafCert)
        val certDaysRemaining = computeCertDaysRemaining(leafCert)

        var kexGroup = if (tlsProtocol == "TLSv1.3") "X25519 / ECDHE (Classical)" else "ECDHE (TLS 1.2)"
        var kexSource = "Android TLS Handshake"

        // 1. Cloudflare live `/cdn-cgi/trace` exposes exact negotiated `kex=` (e.g., X25519MLKEM768)
        if (target == PqcScanTarget.CLOUDFLARE_EDGE || allowed.host.endsWith("cloudflare.com", ignoreCase = true)) {
            val (traceKex, traceTls) = TlsPqcReadinessEvaluator.parseCloudflareTrace(responseBodyText)
            if (!traceKex.isNullOrBlank()) {
                kexGroup = traceKex
                kexSource = "Cloudflare Live Trace"
            }
            if (!traceTls.isNullOrBlank()) {
                tlsProtocol = traceTls
            }
        }

        // 2. PulseNet Control Plane `/v1/security/crypto-posture` advertises supported hybrid PQC groups
        if (target == PqcScanTarget.CONTROL_PLANE && responseBodyText.startsWith("{")) {
            val posture = runCatching {
                json.decodeFromString<ControlPlaneCryptoPostureDto>(responseBodyText)
            }.getOrNull()
            val pqcGroup = posture?.preferredKeyExchangeGroups?.firstOrNull {
                TlsPqcReadinessEvaluator.isHybridPqcGroup(it)
            }
            if (!pqcGroup.isNullOrBlank() && tlsProtocol == "TLSv1.3") {
                kexGroup = "$pqcGroup (Edge Policy)"
                kexSource = "Control-Plane Crypto Posture"
            } else if (!serverCryptoPolicyHeader.isNullOrBlank()) {
                kexSource = "Control-Plane Header"
            }
        }

        val handshakeMs = tlsDurationNs.get() / 1_000_000.0

        TlsPqcReadinessEvaluator.evaluate(
            targetLabel = target.label,
            targetHost = allowed.host,
            targetUrl = allowed.normalizedUrl,
            tlsProtocol = tlsProtocol,
            cipherSuite = cipherSuite,
            keyExchangeGroup = kexGroup,
            kexEvidenceSource = kexSource,
            certificateKeyAlgorithm = certAlgo,
            certificateKeyBits = certBits,
            certificateDaysRemaining = certDaysRemaining,
            payloadEnvelopeEncryptionActive = payloadEnvelopeEncryptionActive,
            handshakeLatencyMs = handshakeMs
        )
    }

    private fun describePublicKey(cert: X509Certificate?): Pair<String, Int> {
        val pubKey = cert?.publicKey ?: return "Unknown" to 0
        return when (pubKey) {
            is ECPublicKey -> {
                val bits = pubKey.params?.order?.bitLength() ?: 256
                "ECDSA P-$bits" to bits
            }
            is RSAPublicKey -> {
                val bits = pubKey.modulus.bitLength()
                "RSA-$bits" to bits
            }
            else -> pubKey.algorithm to 0
        }
    }

    private fun computeCertDaysRemaining(cert: X509Certificate?): Int {
        val notAfter = cert?.notAfter?.time ?: return -1
        val deltaMs = notAfter - System.currentTimeMillis()
        return (deltaMs / TimeUnit.DAYS.toMillis(1)).toInt()
    }
}
