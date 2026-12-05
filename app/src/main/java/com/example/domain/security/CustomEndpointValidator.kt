package com.example.domain.security

import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.util.Locale

sealed interface EndpointValidationResult {
    data class Allowed(
        val normalizedUrl: String,
        val host: String
    ) : EndpointValidationResult

    data class Rejected(val reason: String) : EndpointValidationResult

    val isAllowed: Boolean
        get() = this is Allowed
}

/**
 * Strict public-only custom endpoint validator and OkHttp SSRF/redirect defense layer.
 *
 * Blocks:
 * - Non-HTTP(S) schemes (`file://`, `ftp://`, `javascript:`, etc.)
 * - Embedded URL credentials (`user:pass@host`)
 * - Loopback (`localhost`, `127.0.0.0/8`, `::1`), RFC 1918 private LAN (`10/8`, `172.16/12`,
 *   `192.168/16`), CGNAT (`100.64/10`), link-local / cloud metadata (`169.254/16`, `fe80::/10`),
 *   IPv6 ULA (`fc00::/7`), multicast, unspecified, and IPv4-mapped IPv6 addresses
 * - Local/internal DNS suffixes (`.local`, `.localhost`, `.internal`, `.home.arpa`)
 * - DNS rebinding and HTTP 3xx redirects pointing to restricted targets
 */
object CustomEndpointValidator {

    private val RESTRICTED_HOST_EXACT = setOf(
        "localhost",
        "ip6-localhost",
        "ip6-loopback",
        "metadata.google.internal",
        "metadata"
    )

    private val RESTRICTED_HOST_SUFFIXES = listOf(
        ".localhost",
        ".local",
        ".internal",
        ".localdomain",
        ".home.arpa"
    )

    private val INTEGER_OR_HEX_HOST_REGEX = Regex("""^(?:0x[0-9a-fA-F]+|\d+)$""")

    fun normalizeUrl(rawUrl: String): String = rawUrl.trim().trimEnd('/')

    fun validateUrl(rawUrl: String): EndpointValidationResult {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isBlank()) {
            return EndpointValidationResult.Rejected("Enter a public http:// or https:// server URL.")
        }
        if (normalized.any { it.isISOControl() || it.isWhitespace() }) {
            return EndpointValidationResult.Rejected("URL must not contain whitespace or control characters.")
        }

        val uri = try {
            URI(normalized)
        } catch (_: Exception) {
            return EndpointValidationResult.Rejected("Malformed URL syntax.")
        }

        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") {
            return EndpointValidationResult.Rejected("Only http:// and https:// endpoints are supported.")
        }

        if (!uri.rawUserInfo.isNullOrEmpty() || uri.rawAuthority?.contains('@') == true) {
            return EndpointValidationResult.Rejected("Embedded URL credentials are not allowed.")
        }

        val rawHost = uri.host?.trim().orEmpty()
        if (rawHost.isBlank()) {
            return EndpointValidationResult.Rejected("Server hostname is missing.")
        }

        if (uri.port != -1 && uri.port !in 1..65535) {
            return EndpointValidationResult.Rejected("Server port must be between 1 and 65535.")
        }

        val hostLower = rawHost
            .removePrefix("[")
            .removeSuffix("]")
            .substringBefore('%')
            .trimEnd('.')
            .lowercase(Locale.US)

        if (hostLower.isBlank()) {
            return EndpointValidationResult.Rejected("Server hostname is invalid.")
        }

        if (hostLower in RESTRICTED_HOST_EXACT ||
            RESTRICTED_HOST_SUFFIXES.any { hostLower.endsWith(it) }
        ) {
            return EndpointValidationResult.Rejected(
                "Localhost and private internal hostnames are blocked for security."
            )
        }

        // Reject obfuscated single-integer / hex / octal IPv4 forms (e.g., 2130706433 or 0x7f000001)
        if (INTEGER_OR_HEX_HOST_REGEX.matches(hostLower)) {
            return EndpointValidationResult.Rejected("Numeric IP shorthand hostnames are blocked.")
        }

        parseLiteralIpAddress(hostLower)?.let { literalAddress ->
            val restrictionReason = checkAddressRestriction(literalAddress)
            if (restrictionReason != null) {
                return EndpointValidationResult.Rejected(restrictionReason)
            }
        }

        // Reject dotted-quad with octal/hex/out-of-range components that bypass naive parsers
        val dottedParts = hostLower.split('.')
        if (dottedParts.size == 4 && dottedParts.all { part ->
                part.isNotEmpty() && (part.all { it.isDigit() } || part.startsWith("0x"))
            }
        ) {
            if (dottedParts.any { (it.length > 1 && it.startsWith("0")) || it.startsWith("0x") }) {
                return EndpointValidationResult.Rejected("Non-canonical IPv4 literal notation is blocked.")
            }
        }

        return EndpointValidationResult.Allowed(
            normalizedUrl = normalized,
            host = hostLower
        )
    }

    fun isAllowedPublicUrl(rawUrl: String): Boolean = validateUrl(rawUrl).isAllowed

    fun isRestrictedAddress(address: InetAddress): Boolean = checkAddressRestriction(address) != null

    /**
     * Returns null when [address] is a globally routable public IP address, or a human-readable
     * rejection reason if it belongs to a loopback, private, link-local, CGNAT, ULA, or special range.
     */
    fun checkAddressRestriction(address: InetAddress): String? {
        if (address.isAnyLocalAddress) {
            return "Unspecified local addresses (0.0.0.0 / ::) are blocked."
        }
        if (address.isLoopbackAddress) {
            return "Loopback addresses (127.0.0.0/8, ::1) are blocked."
        }
        if (address.isLinkLocalAddress) {
            return "Link-local and cloud metadata addresses (169.254.0.0/16, fe80::/10) are blocked."
        }
        if (address.isSiteLocalAddress) {
            return "Private LAN addresses (10/8, 172.16/12, 192.168/16) are blocked."
        }
        if (address.isMulticastAddress) {
            return "Multicast addresses are blocked."
        }

        val bytes = address.address
        if (address is Inet4Address || bytes.size == 4) {
            return checkIpv4Bytes(bytes)
        }

        if (address is Inet6Address || bytes.size == 16) {
            return checkIpv6Bytes(bytes)
        }

        return "Unrecognized network address family is blocked."
    }

    private fun checkIpv4Bytes(bytes: ByteArray): String? {
        if (bytes.size != 4) return "Invalid IPv4 address."
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF

        return when {
            b0 == 0 -> "Current-network 0.0.0.0/8 addresses are blocked."
            b0 == 10 -> "Private RFC 1918 (10.0.0.0/8) addresses are blocked."
            b0 == 100 && b1 in 64..127 -> "Carrier-Grade NAT (100.64.0.0/10) addresses are blocked."
            b0 == 127 -> "Loopback (127.0.0.0/8) addresses are blocked."
            b0 == 169 && b1 == 254 -> "Link-local / metadata (169.254.0.0/16) addresses are blocked."
            b0 == 172 && b1 in 16..31 -> "Private RFC 1918 (172.16.0.0/12) addresses are blocked."
            b0 == 192 && b1 == 0 && b2 == 0 -> "IETF protocol assignment (192.0.0.0/24) addresses are blocked."
            b0 == 192 && b1 == 0 && b2 == 2 -> "TEST-NET-1 documentation addresses are blocked."
            b0 == 192 && b1 == 168 -> "Private RFC 1918 (192.168.0.0/16) addresses are blocked."
            b0 == 198 && b1 in 18..19 -> "Benchmarking (198.18.0.0/15) addresses are blocked."
            b0 == 198 && b1 == 51 && b2 == 100 -> "TEST-NET-2 documentation addresses are blocked."
            b0 == 203 && b1 == 0 && b2 == 113 -> "TEST-NET-3 documentation addresses are blocked."
            b0 >= 224 -> "Multicast/reserved IPv4 addresses (224.0.0.0/4+) are blocked."
            b0 == 255 && b1 == 255 && b2 == 255 && b3 == 255 -> "Broadcast address is blocked."
            else -> null
        }
    }

    private fun checkIpv6Bytes(bytes: ByteArray): String? {
        if (bytes.size != 16) return "Invalid IPv6 address."
        val first = bytes[0].toInt() and 0xFF
        val second = bytes[1].toInt() and 0xFF

        // Unique Local Addresses (fc00::/7 -> fc00..fdff)
        if ((first and 0xFE) == 0xFC) {
            return "IPv6 Unique Local private addresses (fc00::/7) are blocked."
        }
        // Link-local (fe80::/10)
        if (first == 0xFE && (second and 0xC0) == 0x80) {
            return "IPv6 link-local addresses (fe80::/10) are blocked."
        }
        // Deprecated site-local (fec0::/10)
        if (first == 0xFE && (second and 0xC0) == 0xC0) {
            return "IPv6 site-local addresses (fec0::/10) are blocked."
        }
        // Multicast (ff00::/8)
        if (first == 0xFF) {
            return "IPv6 multicast addresses (ff00::/8) are blocked."
        }
        // Documentation prefix 2001:db8::/32
        if (first == 0x20 && second == 0x01 &&
            (bytes[2].toInt() and 0xFF) == 0x0D &&
            (bytes[3].toInt() and 0xFF) == 0xB8
        ) {
            return "IPv6 documentation addresses (2001:db8::/32) are blocked."
        }

        // IPv4-mapped IPv6 (::ffff:a.b.c.d) or IPv4-compatible IPv6 (::a.b.c.d)
        val prefixZeroes = (0 until 10).all { bytes[it] == 0.toByte() }
        val isIpv4Mapped = prefixZeroes &&
            bytes[10] == 0xFF.toByte() &&
            bytes[11] == 0xFF.toByte()
        if (isIpv4Mapped) {
            val mappedV4 = byteArrayOf(bytes[12], bytes[13], bytes[14], bytes[15])
            return checkIpv4Bytes(mappedV4)
        }

        return null
    }

    /**
     * Parses literal IPv4 or IPv6 strings without triggering any DNS lookup.
     */
    internal fun parseLiteralIpAddress(host: String): InetAddress? {
        val clean = host.removePrefix("[").removeSuffix("]").substringBefore('%')
        // Canonical dotted-quad IPv4
        val v4Parts = clean.split('.')
        if (v4Parts.size == 4 && v4Parts.all { part ->
                part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() }
            }
        ) {
            val octets = ByteArray(4)
            for (i in 0 until 4) {
                val value = v4Parts[i].toIntOrNull() ?: return null
                if (value !in 0..255) return null
                octets[i] = value.toByte()
            }
            return runCatching { InetAddress.getByAddress(octets) }.getOrNull()
        }

        // IPv6 literal (contains ':')
        if (clean.contains(':')) {
            val v6Bytes = parseIpv6LiteralBytes(clean) ?: return null
            return runCatching { InetAddress.getByAddress(v6Bytes) }.getOrNull()
        }
        return null
    }

    /**
     * Validates an HTTP 3xx redirect target against [origin], strictly rejecting:
     * 1. HTTPS -> HTTP scheme downgrades
     * 2. Cross-host redirects (different host than [origin])
     * 3. Any non-public IP, unsafe scheme, or embedded credential target
     */
    fun validateRedirectTarget(origin: HttpUrl, locationHeader: String): EndpointValidationResult {
        val trimmed = locationHeader.trim()
        if (trimmed.isEmpty()) {
            return EndpointValidationResult.Rejected("Redirect response contained an empty Location header.")
        }
        val resolved = origin.resolve(trimmed) ?: trimmed.toHttpUrlOrNull()
            ?: return EndpointValidationResult.Rejected("Redirect target is not a valid HTTP/HTTPS URL.")

        if (origin.isHttps && !resolved.isHttps) {
            return EndpointValidationResult.Rejected(
                "HTTPS-to-HTTP redirect downgrade to ${resolved.host} is blocked."
            )
        }
        if (!resolved.host.equals(origin.host, ignoreCase = true)) {
            return EndpointValidationResult.Rejected(
                "Cross-host redirect from ${origin.host} to ${resolved.host} is blocked."
            )
        }
        return validateUrl(resolved.toString())
    }

    private fun parseIpv6LiteralBytes(raw: String): ByteArray? {
        val halves = raw.split("::")
        if (halves.size > 2) return null

        fun parseGroups(segment: String): List<Int>? {
            if (segment.isEmpty()) return emptyList()
            val tokens = segment.split(':')
            val groups = mutableListOf<Int>()
            tokens.forEachIndexed { idx, token ->
                if (token.contains('.')) {
                    // Embedded IPv4 tail only allowed in final position
                    if (idx != tokens.lastIndex) return null
                    val v4 = token.split('.')
                    if (v4.size != 4) return null
                    val o0 = v4[0].toIntOrNull() ?: return null
                    val o1 = v4[1].toIntOrNull() ?: return null
                    val o2 = v4[2].toIntOrNull() ?: return null
                    val o3 = v4[3].toIntOrNull() ?: return null
                    if (listOf(o0, o1, o2, o3).any { it !in 0..255 }) return null
                    groups.add((o0 shl 8) or o1)
                    groups.add((o2 shl 8) or o3)
                } else {
                    if (token.isEmpty() || token.length > 4) return null
                    val value = token.toIntOrNull(16) ?: return null
                    if (value !in 0..0xFFFF) return null
                    groups.add(value)
                }
            }
            return groups
        }

        val left = parseGroups(halves[0]) ?: return null
        val fullGroups: List<Int> = if (halves.size == 2) {
            val right = parseGroups(halves[1]) ?: return null
            val missing = 8 - (left.size + right.size)
            if (missing < 1) return null
            left + List(missing) { 0 } + right
        } else {
            if (left.size != 8) return null
            left
        }

        val out = ByteArray(16)
        fullGroups.forEachIndexed { idx, group ->
            out[idx * 2] = ((group ushr 8) and 0xFF).toByte()
            out[idx * 2 + 1] = (group and 0xFF).toByte()
        }
        return out
    }
}

/**
 * OkHttp [Dns] wrapper that validates every resolved [InetAddress] against
 * [CustomEndpointValidator.checkAddressRestriction] before OkHttp opens any socket,
 * preventing DNS rebinding attacks against loopback, private LAN, or metadata IPs.
 */
class SafePublicEndpointDns(
    private val delegate: Dns = Dns.SYSTEM
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = delegate.lookup(hostname)
        if (addresses.isEmpty()) {
            throw IOException("DNS returned no addresses for $hostname")
        }
        for (addr in addresses) {
            val reason = CustomEndpointValidator.checkAddressRestriction(addr)
            if (reason != null) {
                throw IOException("Blocked restricted endpoint IP for $hostname: $reason")
            }
        }
        return addresses
    }
}

/**
 * OkHttp [Interceptor] that enforces public-only URL validation on every outgoing request
 * and inspects any HTTP 3xx `Location` redirect header before following redirects, blocking
 * HTTPS-to-HTTP downgrades, cross-host redirects, and non-public IP targets.
 */
class SafePublicEndpointInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val requestUrl = request.url.toString()
        when (val check = CustomEndpointValidator.validateUrl(requestUrl)) {
            is EndpointValidationResult.Rejected -> {
                throw IOException("Blocked unsafe endpoint URL: ${check.reason}")
            }
            is EndpointValidationResult.Allowed -> Unit
        }

        // Also validate the connected socket remote IP if running as a network interceptor
        chain.connection()?.socket()?.inetAddress?.let { remoteAddr ->
            val reason = CustomEndpointValidator.checkAddressRestriction(remoteAddr)
            if (reason != null) {
                throw IOException("Blocked connection to restricted IP: $reason")
            }
        }

        val response = chain.proceed(request)

        // Guard every HTTP 3xx redirect hop before OkHttp follows Location
        if (response.isRedirect) {
            val location = response.header("Location")
            if (!location.isNullOrBlank()) {
                when (val redirectCheck = CustomEndpointValidator.validateRedirectTarget(request.url, location)) {
                    is EndpointValidationResult.Rejected -> {
                        response.close()
                        throw IOException("Blocked unsafe redirect target: ${redirectCheck.reason}")
                    }
                    is EndpointValidationResult.Allowed -> Unit
                }
            }
        }

        return response
    }
}
