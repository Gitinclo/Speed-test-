package com.example.domain.security

import java.security.MessageDigest
import java.util.Locale

/**
 * Centralized PII & sensitive credential redactor ensuring emails, IP addresses, Wi-Fi SSIDs,
 * and raw Google Play purchase tokens are never written in plaintext to logs or audit trails.
 */
object PiiRedactor {

    private val EMAIL_REGEX = Regex("""([A-Za-z0-9._%+-]{1,64})@([A-Za-z0-9.-]+\.[A-Za-z]{2,})""")
    private val IPV4_REGEX = Regex("""\b(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)\b""")
    private val IPV6_REGEX = Regex("""\b(?:[0-9a-fA-F]{1,4}:){2,7}[0-9a-fA-F]{1,4}\b""")
    private val TOKEN_KEY_VALUE_REGEX = Regex(
        """(?i)\b(purchaseToken|token|bearer|authorization|secret|api_key)\s*[:=]\s*([^\s,;]+)""",
    )

    /**
     * Scrubs free-form diagnostic or billing text before logging or storing in the audit ledger.
     */
    fun redactText(raw: String): String {
        if (raw.isBlank()) return raw
        var sanitized = raw
        sanitized = EMAIL_REGEX.replace(sanitized) { match ->
            val local = match.groupValues[1]
            val domain = match.groupValues[2]
            val prefix = local.take(1)
            "${prefix}***@$domain"
        }
        sanitized = IPV4_REGEX.replace(sanitized) { match ->
            val octets = match.value.split('.')
            if (octets.size == 4) "${octets[0]}.${octets[1]}.*.*" else "[REDACTED_IP]"
        }
        sanitized = IPV6_REGEX.replace(sanitized, "[REDACTED_IPV6]")
        sanitized = TOKEN_KEY_VALUE_REGEX.replace(sanitized) { match ->
            val key = match.groupValues[1]
            val value = match.groupValues[2]
            "$key=${hashToken(value)}"
        }
        return sanitized
    }

    /**
     * Converts a raw Google Play purchase token or sensitive identifier into a deterministic,
     * irreversible truncated SHA-256 fingerprint safe for audit trails.
     */
    fun hashToken(rawToken: String?): String {
        val clean = rawToken?.trim().orEmpty()
        if (clean.isBlank()) return "none"
        val digest = sha256Hex(clean)
        return "tok_${digest.take(12)}"
    }

    /**
     * Masks a Wi-Fi SSID for audit logs while keeping a short deterministic hash for correlation.
     */
    fun redactSsid(ssid: String?): String {
        val clean = ssid?.trim().orEmpty()
        if (clean.isBlank()) return "unknown"
        return "SSID#${sha256Hex(clean).take(8)}"
    }

    fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { byte ->
            String.format(Locale.US, "%02x", byte.toInt() and 0xFF)
        }
    }
}
