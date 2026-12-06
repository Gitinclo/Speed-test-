package com.example.domain.diagnostics

import java.util.Locale

enum class PqcScanTarget(val label: String, val subtitle: String) {
    CLOUDFLARE_EDGE("Cloudflare Edge", "speed.cloudflare.com"),
    CONTROL_PLANE("Control Plane", "Cloud Run HTTPS"),
    CUSTOM_SERVER("Custom Server", "Configured Endpoint")
}

enum class QuantumReadinessGrade(val badge: String, val headline: String) {
    QUANTUM_READY(
        badge = "QUANTUM-READY",
        headline = "Hybrid post-quantum key exchange and 256-bit AEAD protect traffic against Harvest-Now-Decrypt-Later."
    ),
    HYBRID_TRANSITION(
        badge = "HYBRID-TRANSITION",
        headline = "TLS 1.3 is active, but classical key exchange remains vulnerable if traffic is harvested today."
    ),
    LEGACY_AT_RISK(
        badge = "LEGACY-AT-RISK",
        headline = "Legacy TLS protocol or weak cipher detected — upgrade endpoint to TLS 1.3 with X25519MLKEM768."
    )
}

data class TlsPqcAuditResult(
    val targetLabel: String,
    val targetHost: String,
    val targetUrl: String,
    val tlsProtocol: String,
    val cipherSuite: String,
    val symmetricEffectiveQuantumBits: Int,
    val keyExchangeGroup: String,
    val isHybridPqcKeyExchange: Boolean,
    val kexEvidenceSource: String,
    val certificateKeyAlgorithm: String,
    val certificateKeyBits: Int,
    val certificateDaysRemaining: Int,
    val payloadEnvelopeEncryptionActive: Boolean,
    val handshakeLatencyMs: Double,
    val readinessScore: Int,
    val grade: QuantumReadinessGrade,
    val hndlExposureSummary: String,
    val recommendations: List<String>,
    val auditedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Deterministic Post-Quantum Cryptography (PQC) & Harvest-Now-Decrypt-Later (HNDL) evaluator.
 *
 * Scoring rubric (0-100):
 * - TLS Protocol: TLSv1.3 = +30, TLSv1.2 = +10, older = 0
 * - Key Exchange (Shor defense): Hybrid ML-KEM / Kyber = +35, Classical ECDHE/X25519 = +10, RSA = 0
 * - Symmetric Cipher (Grover defense): 256-bit AEAD = +20, 128-bit AEAD = +10, non-AEAD = 0
 * - Certificate Hygiene: valid >= 14 days & >= 256-bit EC / >= 2048-bit RSA = +10, expiring soon = +5
 * - App-Layer AES-256-GCM Envelope Encryption (defense-in-depth) = +5
 */
object TlsPqcReadinessEvaluator {

    fun evaluate(
        targetLabel: String,
        targetHost: String,
        targetUrl: String,
        tlsProtocol: String,
        cipherSuite: String,
        keyExchangeGroup: String,
        kexEvidenceSource: String,
        certificateKeyAlgorithm: String,
        certificateKeyBits: Int,
        certificateDaysRemaining: Int,
        payloadEnvelopeEncryptionActive: Boolean,
        handshakeLatencyMs: Double,
        auditedAtMillis: Long = System.currentTimeMillis()
    ): TlsPqcAuditResult {
        val normTls = tlsProtocol.trim()
        val normCipher = cipherSuite.trim().uppercase(Locale.US)
        val normKex = keyExchangeGroup.trim().ifBlank { "ECDHE (Classical)" }

        val isTls13 = normTls.equals("TLSv1.3", ignoreCase = true) || normTls.equals("TLS 1.3", ignoreCase = true)
        val isTls12 = normTls.equals("TLSv1.2", ignoreCase = true) || normTls.equals("TLS 1.2", ignoreCase = true)
        val tlsScore = when {
            isTls13 -> 30
            isTls12 -> 10
            else -> 0
        }

        val hybridPqc = isHybridPqcGroup(normKex)
        val isForwardSecretClassical = normKex.contains("X25519", ignoreCase = true) ||
            normKex.contains("ECDHE", ignoreCase = true) ||
            normKex.contains("P-256", ignoreCase = true) ||
            normKex.contains("P-384", ignoreCase = true) ||
            isTls13
        val kexScore = when {
            hybridPqc -> 35
            isForwardSecretClassical -> 10
            else -> 0
        }

        val symmetricBits = classifyPostGroverQuantumBits(normCipher)
        val cipherScore = when {
            symmetricBits >= 128 -> 20
            symmetricBits >= 64 -> 10
            else -> 0
        }

        val certHealthy = isCertificateStrong(certificateKeyAlgorithm, certificateKeyBits)
        val certScore = when {
            certHealthy && certificateDaysRemaining >= 14 -> 10
            certHealthy && certificateDaysRemaining > 0 -> 5
            else -> 0
        }

        val envelopeScore = if (payloadEnvelopeEncryptionActive) 5 else 0
        val totalScore = (tlsScore + kexScore + cipherScore + certScore + envelopeScore).coerceIn(0, 100)

        val grade = when {
            isTls13 && hybridPqc && symmetricBits >= 128 -> QuantumReadinessGrade.QUANTUM_READY
            isTls13 && totalScore >= 55 -> QuantumReadinessGrade.HYBRID_TRANSITION
            else -> QuantumReadinessGrade.LEGACY_AT_RISK
        }

        val recommendations = buildList {
            if (!isTls13) {
                add("Enforce TLS 1.3 minimum on $targetHost to eliminate legacy TLS 1.2 handshakes.")
            }
            if (!hybridPqc) {
                add("Enable hybrid ML-KEM-768 key exchange (X25519MLKEM768 / NIST FIPS 203) at the edge terminator.")
            }
            if (symmetricBits < 128) {
                add("Prefer 256-bit AEAD suites (TLS_AES_256_GCM_SHA384 or ChaCha20-Poly1305) for 128-bit post-Grover security.")
            }
            if (!payloadEnvelopeEncryptionActive) {
                add("Enable AES-256-GCM payload envelope encryption in Settings → Cloud Control Plane for defense-in-depth.")
            }
            if (certificateDaysRemaining in 0..13) {
                add("Leaf certificate expires in $certificateDaysRemaining days; verify automated ACME renewal.")
            } else if (certificateDaysRemaining < 0) {
                add("Leaf certificate is expired or unverifiable.")
            }
            if (isEmpty()) {
                add("Transport and application layers meet 2026 NIST FIPS 203 hybrid post-quantum targets.")
            }
        }

        val hndlSummary = when (grade) {
            QuantumReadinessGrade.QUANTUM_READY ->
                "Protected: $normKex key agreement + $symmetricBits-bit post-Grover symmetric security block Harvest-Now-Decrypt-Later."
            QuantumReadinessGrade.HYBRID_TRANSITION ->
                if (payloadEnvelopeEncryptionActive) {
                    "Partial HNDL exposure on TLS handshake ($normKex), mitigated for synced telemetry by AES-256-GCM envelopes."
                } else {
                    "Exposed to Harvest-Now-Decrypt-Later: classical $normKex key exchange can be retroactively broken by Shor's algorithm."
                }
            QuantumReadinessGrade.LEGACY_AT_RISK ->
                "High HNDL risk: $normTls / $normKex lacks post-quantum key agreement and modern 256-bit transport guarantees."
        }

        return TlsPqcAuditResult(
            targetLabel = targetLabel,
            targetHost = targetHost,
            targetUrl = targetUrl,
            tlsProtocol = normTls.ifBlank { "Unknown" },
            cipherSuite = cipherSuite.trim().ifBlank { "Unknown" },
            symmetricEffectiveQuantumBits = symmetricBits,
            keyExchangeGroup = normKex,
            isHybridPqcKeyExchange = hybridPqc,
            kexEvidenceSource = kexEvidenceSource,
            certificateKeyAlgorithm = certificateKeyAlgorithm.ifBlank { "Unknown" },
            certificateKeyBits = certificateKeyBits,
            certificateDaysRemaining = certificateDaysRemaining,
            payloadEnvelopeEncryptionActive = payloadEnvelopeEncryptionActive,
            handshakeLatencyMs = handshakeLatencyMs.coerceAtLeast(0.0),
            readinessScore = totalScore,
            grade = grade,
            hndlExposureSummary = hndlSummary,
            recommendations = recommendations,
            auditedAtMillis = auditedAtMillis
        )
    }

    fun isHybridPqcGroup(group: String): Boolean {
        val upper = group.uppercase(Locale.US)
        return upper.contains("MLKEM") ||
            upper.contains("ML-KEM") ||
            upper.contains("KYBER") ||
            upper.contains("HYBRID_PQ")
    }

    /**
     * Under Grover's quantum search algorithm, symmetric key security is effectively halved:
     * AES-256 / ChaCha20-Poly1305 -> 128-bit quantum security; AES-128 -> 64-bit quantum security.
     */
    fun classifyPostGroverQuantumBits(cipherSuite: String): Int {
        val upper = cipherSuite.uppercase(Locale.US)
        return when {
            upper.contains("AES_256_GCM") || upper.contains("CHACHA20_POLY1305") -> 128
            upper.contains("AES_128_GCM") -> 64
            upper.contains("AES_256") -> 96
            else -> 0
        }
    }

    /**
     * Parses Cloudflare's `/cdn-cgi/trace` plain-text key=value response to extract live
     * negotiated `kex` (e.g. `X25519MLKEM768` or `X25519`) and `tls` (`TLSv1.3`).
     */
    fun parseCloudflareTrace(traceBody: String): Pair<String?, String?> {
        var kex: String? = null
        var tls: String? = null
        traceBody.lineSequence().forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) {
                val key = line.substring(0, idx).trim().lowercase(Locale.US)
                val value = line.substring(idx + 1).trim()
                if (key == "kex" && value.isNotBlank()) kex = value
                if (key == "tls" && value.isNotBlank()) tls = value
            }
        }
        return kex to tls
    }

    private fun isCertificateStrong(algorithm: String, bits: Int): Boolean {
        val upper = algorithm.uppercase(Locale.US)
        return when {
            upper.contains("EC") || upper.contains("ED25519") || upper.contains("ED448") -> bits >= 256 || bits == 0
            upper.contains("RSA") -> bits >= 2048
            else -> bits >= 256
        }
    }
}
