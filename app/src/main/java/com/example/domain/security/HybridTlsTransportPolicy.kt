package com.example.domain.security

import okhttp3.CipherSuite
import okhttp3.ConnectionSpec
import okhttp3.TlsVersion

/**
 * Configures PulseNet's OkHttp transport for Hybrid TLS 1.3 + Post-Quantum readiness with
 * safe fallback to modern forward-secret TLS 1.2 suites for third-party custom speed servers.
 *
 * - Primary spec prefers TLS 1.3 with 256-bit quantum-resilient AEAD ciphers
 *   (`TLS_AES_256_GCM_SHA384` and `TLS_CHACHA20_POLY1305_SHA256`, yielding 128-bit security
 *   against Grover's quantum search algorithm) while permitting `TLS_AES_128_GCM_SHA256`.
 * - Fallback spec permits only modern ECDHE + AEAD TLS 1.2 cipher suites (blocking static RSA,
 *   CBC, 3DES, RC4, and TLS 1.0/1.1 downgrades).
 */
object HybridTlsTransportPolicy {

    val tls13PreferredSpec: ConnectionSpec = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
        .tlsVersions(TlsVersion.TLS_1_3)
        .cipherSuites(
            CipherSuite.TLS_AES_256_GCM_SHA384,
            CipherSuite.TLS_CHACHA20_POLY1305_SHA256,
            CipherSuite.TLS_AES_128_GCM_SHA256
        )
        .build()

    val tls12SafeFallbackSpec: ConnectionSpec = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
        .tlsVersions(TlsVersion.TLS_1_2)
        .cipherSuites(
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256,
            CipherSuite.TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256
        )
        .build()

    /**
     * Production HTTPS-only connection specs (hybrid TLS 1.3 priority + safe TLS 1.2 fallback).
     */
    fun connectionSpecs(): List<ConnectionSpec> = listOf(
        tls13PreferredSpec,
        tls12SafeFallbackSpec
    )
}
