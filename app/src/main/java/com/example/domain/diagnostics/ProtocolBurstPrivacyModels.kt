package com.example.domain.diagnostics

import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class ProtocolSuiteTarget(val label: String, val defaultUrl: String) {
    CLOUDFLARE_EDGE("Cloudflare Edge", "https://speed.cloudflare.com/__down?bytes=0"),
    GOOGLE_EDGE("Google Edge", "https://www.google.com/generate_204"),
    CONTROL_PLANE("Control Plane", "")
}

data class ProtocolTimingBreakdown(
    val dnsMs: Double,
    val tcpMs: Double,
    val tlsMs: Double,
    val ttfbMs: Double,
    val totalMs: Double,
    val negotiatedProtocol: String,
    val http3Advertised: Boolean,
    val altSvcSummary: String?,
    val systemDnsMs: Double?,
    val dohDnsMs: Double?,
    val dohProvider: String = "Cloudflare DoH (1.1.1.1)"
)

data class BurstProbeSlot(
    val index: Int,
    val rttMs: Double?,
    val succeeded: Boolean,
    val isJitterSpike: Boolean
)

data class BurstPacketLossMetrics(
    val sentCount: Int,
    val receivedCount: Int,
    val lostCount: Int,
    val lossPercent: Double,
    val p50Ms: Double?,
    val p95Ms: Double?,
    val p99Ms: Double?,
    val jitterMs: Double?,
    val stabilityScore: Int,
    val slots: List<BurstProbeSlot>
)

enum class PrivacyPostureGrade(val label: String) {
    HARDENED("Hardened"),
    PROTECTED("Protected"),
    ADVISORY("Advisory"),
    EXPOSED("Needs Attention")
}

data class NetworkPrivacyPosture(
    val vpnActive: Boolean,
    val privateDnsActive: Boolean,
    val privateDnsHostRedacted: String?,
    val httpProxyDetected: Boolean,
    val httpProxySummaryRedacted: String?,
    val dohReachable: Boolean,
    val grade: PrivacyPostureGrade,
    val summary: String,
    val transportLabel: String,
    val signalSummary: String
)

enum class DataSaverStatus(val label: String) {
    DISABLED("Off"),
    WHITELISTED("Allowed"),
    ENABLED_RESTRICTED("Restricted"),
    UNKNOWN("Unknown")
}

data class BackgroundExecutionDecision(
    val allowed: Boolean,
    val reason: String
)

data class DevicePowerRuntimeSnapshot(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val isPowerSaveMode: Boolean,
    val isDeviceIdleDoze: Boolean,
    val dataSaverStatus: DataSaverStatus,
    val decision: BackgroundExecutionDecision
)

data class ProtocolSuiteAuditResult(
    val target: ProtocolSuiteTarget,
    val targetLabel: String,
    val targetHost: String,
    val protocolTiming: ProtocolTimingBreakdown,
    val burstMetrics: BurstPacketLossMetrics,
    val privacyPosture: NetworkPrivacyPosture,
    val powerRuntime: DevicePowerRuntimeSnapshot,
    val overallScore: Int,
    val recommendations: List<String>,
    val measuredAtMillis: Long
)

/**
 * Pure deterministic evaluator for protocol handshakes, HTTP/3 Alt-Svc headers,
 * burst packet loss / p50-p95-p99 micro-jitter, VPN/Proxy/Private DNS posture,
 * and adaptive Android battery/Data-Saver background execution guardrails.
 */
object ProtocolBurstPrivacyEvaluator {

    const val LOW_BATTERY_DEFER_THRESHOLD_PERCENT = 20

    private val HTTP3_ALT_SVC_REGEX = Regex("""\b(h3(?:-\d+)?)\s*=\s*"([^"]{1,32})"""", RegexOption.IGNORE_CASE)
    private val SAFE_HOST_REGEX = Regex("""^[a-zA-Z0-9.-]{1,128}$""")

    /**
     * Parses an HTTP `Alt-Svc` response header to determine if HTTP/3 (QUIC `h3`) is advertised.
     */
    fun parseAltSvcForHttp3(altSvcHeader: String?): Pair<Boolean, String?> {
        if (altSvcHeader.isNullOrBlank()) return false to null
        val match = HTTP3_ALT_SVC_REGEX.find(altSvcHeader) ?: return false to null
        val proto = match.groupValues[1].lowercase(Locale.US)
        val authority = match.groupValues[2].trim()
        return true to "$proto ($authority)"
    }

    /**
     * Strips any credentials, paths, or query parameters from an HTTP proxy host so sensitive
     * userinfo is never surfaced in UI state, logs, or exported reports.
     */
    fun redactProxySummary(host: String?, port: Int?): String? {
        val raw = host?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val withoutScheme = raw.substringAfter("://", raw)
        val withoutCreds = withoutScheme.substringAfterLast('@')
        val cleanHost = withoutCreds.substringBefore('/').substringBefore('?').substringBefore('#').trim()
        if (cleanHost.isEmpty()) return "Configured proxy (redacted)"
        val safePort = port?.takeIf { it in 1..65535 }
        val maskedHost = if (SAFE_HOST_REGEX.matches(cleanHost)) {
            if (cleanHost.count { it == '.' } == 3 && cleanHost.all { it.isDigit() || it == '.' }) {
                val parts = cleanHost.split('.')
                "${parts[0]}.${parts[1]}.x.x"
            } else {
                cleanHost
            }
        } else {
            "redacted-host"
        }
        return if (safePort != null) "$maskedHost:$safePort" else maskedHost
    }

    /**
     * Sanitizes Android Private DNS (DoT) hostname for safe display.
     */
    fun redactPrivateDnsHost(serverName: String?): String? {
        val raw = serverName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val withoutScheme = raw.substringAfter("://", raw)
        val clean = withoutScheme.substringAfterLast('@').substringBefore('/').substringBefore('?').trim()
        return if (SAFE_HOST_REGEX.matches(clean)) clean else "Private DNS active"
    }

    /**
     * Computes deterministic packet-loss percentage, nearest-rank p50/p95/p99 RTTs,
     * RFC 3550 mean inter-sample jitter, jitter-spike markers, and a 0–100 stability score.
     */
    fun computeBurstMetrics(rawRttsMs: List<Double?>): BurstPacketLossMetrics {
        if (rawRttsMs.isEmpty()) {
            return BurstPacketLossMetrics(
                sentCount = 0,
                receivedCount = 0,
                lostCount = 0,
                lossPercent = 100.0,
                p50Ms = null,
                p95Ms = null,
                p99Ms = null,
                jitterMs = null,
                stabilityScore = 0,
                slots = emptyList()
            )
        }

        val validRtts = rawRttsMs.filterNotNull().filter { it.isFinite() && it >= 0.0 }
        val sorted = validRtts.sorted()
        val sent = rawRttsMs.size
        val received = validRtts.size
        val lost = (sent - received).coerceAtLeast(0)
        val lossPct = (lost.toDouble() / sent.toDouble()) * 100.0

        val p50 = percentile(sorted, 0.50)
        val p95 = percentile(sorted, 0.95)
        val p99 = percentile(sorted, 0.99)

        val jitter = if (validRtts.size >= 2) {
            var deltaSum = 0.0
            for (i in 1 until validRtts.size) {
                deltaSum += abs(validRtts[i] - validRtts[i - 1])
            }
            deltaSum / (validRtts.size - 1)
        } else if (validRtts.size == 1) {
            0.0
        } else {
            null
        }

        val spikeThreshold = if (p50 != null) {
            maxOf(p50 * 1.65, p50 + 15.0)
        } else {
            Double.MAX_VALUE
        }

        val slots = rawRttsMs.mapIndexed { idx, sample ->
            val ok = sample != null && sample.isFinite() && sample >= 0.0
            BurstProbeSlot(
                index = idx,
                rttMs = if (ok) sample else null,
                succeeded = ok,
                isJitterSpike = ok && sample > spikeThreshold
            )
        }

        val score = if (received == 0) {
            0
        } else {
            var s = 100.0
            // Heavy penalty for packet loss
            s -= lossPct * 3.5
            // Moderate penalty for jitter
            val j = jitter ?: 0.0
            s -= (j * 1.4).coerceAtMost(35.0)
            // Tail latency spread penalty (p95 - p50)
            val tailSpread = if (p95 != null && p50 != null) (p95 - p50).coerceAtLeast(0.0) else 0.0
            s -= (tailSpread * 0.45).coerceAtMost(25.0)
            s.roundToInt().coerceIn(0, 100)
        }

        return BurstPacketLossMetrics(
            sentCount = sent,
            receivedCount = received,
            lostCount = lost,
            lossPercent = lossPct,
            p50Ms = p50,
            p95Ms = p95,
            p99Ms = p99,
            jitterMs = jitter,
            stabilityScore = score,
            slots = slots
        )
    }

    fun evaluatePrivacyPosture(
        env: NetworkEnvironment,
        privateDnsActive: Boolean,
        privateDnsServerName: String?,
        httpProxyHost: String?,
        httpProxyPort: Int?,
        dohReachable: Boolean
    ): NetworkPrivacyPosture {
        val redactedDns = if (privateDnsActive) redactPrivateDnsHost(privateDnsServerName) else null
        val redactedProxy = redactProxySummary(httpProxyHost, httpProxyPort)
        val hasProxy = redactedProxy != null
        val vpnActive = env.isVpn

        val transportLabel = when (env.transport) {
            NetworkTransport.WIFI -> "Wi-Fi"
            NetworkTransport.CELLULAR -> "Cellular"
            NetworkTransport.ETHERNET -> "Ethernet"
            NetworkTransport.OFFLINE -> "Offline"
            NetworkTransport.UNKNOWN -> "Network"
        }

        val (grade, summary) = when {
            hasProxy && !vpnActive -> PrivacyPostureGrade.ADVISORY to
                "HTTP proxy detected ($redactedProxy) without an active VPN tunnel; inspect proxy trust."
            vpnActive && (privateDnsActive || dohReachable) -> PrivacyPostureGrade.HARDENED to
                "Active VPN tunnel with encrypted DNS protection minimizes ISP snooping and DNS leaks."
            vpnActive -> PrivacyPostureGrade.PROTECTED to
                "VPN tunnel active; enable Android Private DNS (DoT) for extra split-tunnel DNS protection."
            privateDnsActive && dohReachable -> PrivacyPostureGrade.PROTECTED to
                "System Private DNS (${redactedDns ?: "DoT"}) and DoH are active on direct $transportLabel."
            dohReachable -> PrivacyPostureGrade.ADVISORY to
                "DoH is reachable, but system Private DNS is off — system lookups may use cleartext ISP DNS."
            else -> PrivacyPostureGrade.EXPOSED to
                "No VPN, Private DNS, or DoH detected; DNS queries may be visible to local network operators."
        }

        val signalSummary = when (env.transport) {
            NetworkTransport.WIFI -> {
                val band = env.wifiFrequencyMhz?.let { freq ->
                    when {
                        freq >= 5925 -> "6 GHz"
                        freq >= 4900 -> "5 GHz"
                        freq > 0 -> "2.4 GHz"
                        else -> null
                    }
                }
                val parts = buildList<String> {
                    band?.let { add(it) }
                    env.wifiRssiDbm?.let { add("$it dBm") }
                    env.wifiLinkSpeedMbps?.let { add("$it Mbps PHY") }
                }
                if (parts.isEmpty()) "Wi-Fi active" else parts.joinToString(" • ")
            }
            NetworkTransport.CELLULAR -> if (env.isMetered) "Cellular (Metered)" else "Cellular (Unmetered)"
            NetworkTransport.ETHERNET -> "Ethernet Link"
            NetworkTransport.OFFLINE -> "Offline"
            NetworkTransport.UNKNOWN -> "Active Network"
        }

        return NetworkPrivacyPosture(
            vpnActive = vpnActive,
            privateDnsActive = privateDnsActive,
            privateDnsHostRedacted = redactedDns,
            httpProxyDetected = hasProxy,
            httpProxySummaryRedacted = redactedProxy,
            dohReachable = dohReachable,
            grade = grade,
            summary = summary,
            transportLabel = transportLabel,
            signalSummary = signalSummary
        )
    }

    /**
     * Adaptive background guardrail decision shared by Diagnostics and WorkManager workers.
     */
    fun evaluateBackgroundExecution(
        batteryPercent: Int,
        isCharging: Boolean,
        isPowerSaveMode: Boolean,
        isDeviceIdleDoze: Boolean,
        dataSaverStatus: DataSaverStatus,
        requireBatteryNotLow: Boolean = true,
        requireCharging: Boolean = false
    ): BackgroundExecutionDecision {
        return when {
            isPowerSaveMode -> BackgroundExecutionDecision(
                allowed = false,
                reason = "Deferred (Android Power Saver active)"
            )
            dataSaverStatus == DataSaverStatus.ENABLED_RESTRICTED -> BackgroundExecutionDecision(
                allowed = false,
                reason = "Deferred (Data Saver restricts background)"
            )
            requireCharging && !isCharging -> BackgroundExecutionDecision(
                allowed = false,
                reason = "Deferred (waiting for charger)"
            )
            requireBatteryNotLow && !isCharging && batteryPercent in 1 until LOW_BATTERY_DEFER_THRESHOLD_PERCENT ->
                BackgroundExecutionDecision(
                    allowed = false,
                    reason = "Deferred (low battery ${batteryPercent}%)"
                )
            isDeviceIdleDoze && !isCharging -> BackgroundExecutionDecision(
                allowed = false,
                reason = "Deferred (device in Doze idle)"
            )
            else -> BackgroundExecutionDecision(
                allowed = true,
                reason = if (isCharging) {
                    "Cleared (charging • ${batteryPercent.coerceIn(0, 100)}%)"
                } else {
                    "Cleared (battery ${batteryPercent.coerceIn(0, 100)}% • adaptive guardrails OK)"
                }
            )
        }
    }

    fun computeOverallScore(
        timing: ProtocolTimingBreakdown,
        burst: BurstPacketLossMetrics,
        privacy: NetworkPrivacyPosture
    ): Int {
        var protocolScore = 100.0
        if (!timing.http3Advertised) protocolScore -= 12.0
        if (timing.negotiatedProtocol.equals("http/1.1", ignoreCase = true)) protocolScore -= 18.0
        if (timing.dnsMs > 80.0) protocolScore -= 15.0 else if (timing.dnsMs > 35.0) protocolScore -= 6.0
        if (timing.ttfbMs > 250.0) protocolScore -= 15.0 else if (timing.ttfbMs > 120.0) protocolScore -= 6.0

        val privacyScore = when (privacy.grade) {
            PrivacyPostureGrade.HARDENED -> 100.0
            PrivacyPostureGrade.PROTECTED -> 86.0
            PrivacyPostureGrade.ADVISORY -> 68.0
            PrivacyPostureGrade.EXPOSED -> 45.0
        }

        val weighted = (burst.stabilityScore * 0.45) +
            (protocolScore.coerceIn(0.0, 100.0) * 0.35) +
            (privacyScore * 0.20)
        return weighted.roundToInt().coerceIn(0, 100)
    }

    fun buildRecommendations(
        timing: ProtocolTimingBreakdown,
        burst: BurstPacketLossMetrics,
        privacy: NetworkPrivacyPosture,
        power: DevicePowerRuntimeSnapshot
    ): List<String> = buildList {
        if (burst.lossPercent > 0.0) {
            add(
                String.format(
                    Locale.US,
                    "Burst probe observed %.1f%% packet loss (%d/%d lost). Move closer to your 5/6 GHz AP or test wired Ethernet.",
                    burst.lossPercent,
                    burst.lostCount,
                    burst.sentCount
                )
            )
        }
        if ((burst.jitterMs ?: 0.0) > 15.0) {
            add(
                String.format(
                    Locale.US,
                    "Elevated micro-jitter (%.1f ms). Enable SQM/CAKE QoS on your router to reduce gaming and VoIP stutter.",
                    burst.jitterMs
                )
            )
        }
        if (timing.systemDnsMs != null && timing.dohDnsMs != null && timing.systemDnsMs > timing.dohDnsMs + 20.0) {
            add(
                String.format(
                    Locale.US,
                    "System DNS (%.1f ms) is slower than DoH (%.1f ms). Configure Android Private DNS (one.one.one.one or dns.google).",
                    timing.systemDnsMs,
                    timing.dohDnsMs
                )
            )
        }
        if (!timing.http3Advertised) {
            add("Target did not advertise HTTP/3 (Alt-Svc h3). Enabling QUIC/HTTP/3 on edge proxies cuts handshake overhead on lossy mobile links.")
        }
        if (!privacy.privateDnsActive) {
            add("Android Private DNS (DoT) is disabled. Enable Settings > Network > Private DNS to encrypt system DNS lookups.")
        }
        if (privacy.httpProxyDetected) {
            add("An active HTTP proxy (${privacy.httpProxySummaryRedacted}) was detected on this network. Verify it is trusted before signing in.")
        }
        if (!power.decision.allowed) {
            add("Adaptive runtime guardrail is active: ${power.decision.reason}. Scheduled background checks will resume automatically when conditions clear.")
        }
        if (isEmpty()) {
            add("All checks healthy: low-jitter path, encrypted DNS readiness, and adaptive battery guardrails verified.")
        }
    }

    private fun percentile(sorted: List<Double>, p: Double): Double? {
        if (sorted.isEmpty()) return null
        val rank = ceil(p * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}
