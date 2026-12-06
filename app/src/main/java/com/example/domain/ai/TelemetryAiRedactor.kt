package com.example.domain.ai

import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.model.SpeedTestRecord
import com.example.ui.viewmodel.DiagnosticsUiState
import java.util.Locale

/**
 * Deterministically redacts Wi-Fi SSIDs, IPv4/IPv6 addresses, local hostnames,
 * embedded URL credentials, and email addresses before telemetry leaves the device for Gemini.
 */
object TelemetryAiRedactor {

    private val IPV4_REGEX = Regex(
        """\b(?:(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(?:/\d{1,2})?\b"""
    )

    // Matches full and compressed IPv6 literals (e.g. 2001:db8:85a3::8a2e:370:7334, fe80::1, ::1)
    private val IPV6_REGEX = Regex(
        """(?<![:\w])(?:(?:[0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}|(?:[0-9a-fA-F]{1,4}:){1,7}:|(?:[0-9a-fA-F]{1,4}:){1,6}:[0-9a-fA-F]{1,4}|(?:[0-9a-fA-F]{1,4}:){1,5}(?::[0-9a-fA-F]{1,4}){1,2}|(?:[0-9a-fA-F]{1,4}:){1,4}(?::[0-9a-fA-F]{1,4}){1,3}|(?:[0-9a-fA-F]{1,4}:){1,3}(?::[0-9a-fA-F]{1,4}){1,4}|(?:[0-9a-fA-F]{1,4}:){1,2}(?::[0-9a-fA-F]{1,4}){1,5}|[0-9a-fA-F]{1,4}:(?::[0-9a-fA-F]{1,4}){1,6}|:(?::[0-9a-fA-F]{1,4}){1,7})(?:%\w+)?(?![:\w])"""
    )

    private val EMAIL_REGEX = Regex(
        """[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""
    )

    private val URL_CREDS_REGEX = Regex(
        """(https?://)([^/\s:@]+:[^/\s@]+)@""",
        RegexOption.IGNORE_CASE
    )

    private val LOCAL_HOST_REGEX = Regex(
        """\b[A-Za-z0-9-]+\.(?:local|lan|home|internal|corp)\b""",
        RegexOption.IGNORE_CASE
    )

    private val SSID_INLINE_REGEX = Regex(
        """(?i)(ssid\s*[:=]\s*)(?:"[^"]+"|'[^']+'|\S+)"""
    )

    data class ScrubResult(
        val text: String,
        val redactedCount: Int,
        val categories: Set<String>
    )

    fun scrubText(input: String, knownSsids: Collection<String> = emptyList()): ScrubResult {
        var result = input
        var count = 0
        val categories = linkedSetOf<String>()

        knownSsids
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
            .forEach { ssid ->
                if (result.contains(ssid, ignoreCase = false)) {
                    val occurrences = result.split(ssid).size - 1
                    result = result.replace(ssid, "[REDACTED_SSID]")
                    count += occurrences
                    categories.add("Wi-Fi SSID")
                }
            }

        result = SSID_INLINE_REGEX.replace(result) { match ->
            count += 1
            categories.add("Wi-Fi SSID")
            "${match.groupValues[1]}[REDACTED_SSID]"
        }

        result = URL_CREDS_REGEX.replace(result) { match ->
            count += 1
            categories.add("Credentials")
            "${match.groupValues[1]}[REDACTED_CREDS]@"
        }

        result = EMAIL_REGEX.replace(result) {
            count += 1
            categories.add("Email")
            "[REDACTED_EMAIL]"
        }

        result = IPV4_REGEX.replace(result) {
            count += 1
            categories.add("IP Addresses")
            "[REDACTED_IP]"
        }

        result = IPV6_REGEX.replace(result) {
            count += 1
            categories.add("IP Addresses")
            "[REDACTED_IPV6]"
        }

        result = LOCAL_HOST_REGEX.replace(result) {
            count += 1
            categories.add("Local Hostnames")
            "[REDACTED_LOCAL_HOST]"
        }

        return ScrubResult(
            text = result,
            redactedCount = count,
            categories = categories
        )
    }

    fun buildFromRecord(
        record: SpeedTestRecord,
        promisedDownloadMbps: Double = 100.0,
        slaThresholdPercent: Int = 70,
        sourceLabel: String = "Speed Test Result"
    ): RedactedTelemetryContext {
        val knownSsids = listOfNotNull(record.wifiSsid)
        var redactions = 0
        val categories = linkedSetOf<String>()

        if (!record.wifiSsid.isNullOrBlank()) {
            redactions += 1
            categories.add("Wi-Fi SSID")
        }

        val slaFloorMbps = promisedDownloadMbps * (slaThresholdPercent / 100.0)
        val meetsSla = record.downloadMbps >= slaFloorMbps
        val slaPercent = if (promisedDownloadMbps > 0.0) {
            (record.downloadMbps / promisedDownloadMbps) * 100.0
        } else {
            100.0
        }

        val rawPayload = buildString {
            appendLine("Source: $sourceLabel")
            appendLine("Network Transport: ${record.networkType} (SSID redacted by privacy guard)")
            appendLine("ISP Label: ${record.ispName}")
            record.edgeColo?.let { appendLine("Edge PoP: $it") }
            appendLine("Server Host: ${record.serverHost}")
            appendLine(String.format(Locale.US, "Download Speed: %.2f Mbps", record.downloadMbps))
            appendLine(String.format(Locale.US, "Upload Speed: %.2f Mbps", record.uploadMbps))
            record.singleStreamDownloadMbps?.let {
                appendLine(String.format(Locale.US, "Single-Stream Download: %.2f Mbps", it))
            }
            if (record.p50DownloadMbps != null && record.p95DownloadMbps != null) {
                appendLine(
                    String.format(
                        Locale.US,
                        "Download Percentiles: p50=%.2f Mbps, p95=%.2f Mbps",
                        record.p50DownloadMbps,
                        record.p95DownloadMbps
                    )
                )
            }
            appendLine(String.format(Locale.US, "Idle Ping: %.1f ms | Jitter: %.1f ms", record.pingMs, record.jitterMs))
            record.rfc3550JitterMs?.let {
                appendLine(String.format(Locale.US, "RFC 3550 Jitter: %.1f ms", it))
            }
            record.packetLossPercent?.let {
                appendLine(String.format(Locale.US, "Packet Loss: %.2f%%", it))
            }
            if (record.loadedDownloadPingMs != null || record.loadedUploadPingMs != null) {
                appendLine(
                    String.format(
                        Locale.US,
                        "Loaded Latency: Down=%s ms, Up=%s ms",
                        record.loadedDownloadPingMs?.let { String.format(Locale.US, "%.1f", it) } ?: "N/A",
                        record.loadedUploadPingMs?.let { String.format(Locale.US, "%.1f", it) } ?: "N/A"
                    )
                )
            }
            record.bufferbloatGrade?.let {
                appendLine("Bufferbloat Grade: ${it.code} (${it.title})")
            }
            record.mosScore?.let {
                appendLine(String.format(Locale.US, "Voice/Video MOS: %.2f / 4.50", it))
            }
            appendLine(
                "Transport Config: ${record.parallelStreams} streams, ${record.httpProtocol ?: "HTTP/2"}, ${record.durationSeconds}s window"
            )
            appendLine(
                String.format(
                    Locale.US,
                    "Configured ISP Plan: %.0f Mbps (SLA Alert Floor: %d%% / %.1f Mbps) -> Delivered %.0f%% (%s)",
                    promisedDownloadMbps,
                    slaThresholdPercent,
                    slaFloorMbps,
                    slaPercent,
                    if (meetsSla) "Within SLA" else "SLA BREACH"
                )
            )
        }

        val scrubbed = scrubText(rawPayload, knownSsids)
        redactions += scrubbed.redactedCount
        categories.addAll(scrubbed.categories)

        val bloatTag = record.bufferbloatGrade?.let { " • Bloat ${it.code}" }.orEmpty()
        val summaryLine = String.format(
            Locale.US,
            "%s • ↓%.1f / ↑%.1f Mbps • %.0f ms ping%s",
            record.networkType,
            record.downloadMbps,
            record.uploadMbps,
            record.pingMs,
            bloatTag
        )

        return RedactedTelemetryContext(
            sourceLabel = sourceLabel,
            summaryLine = summaryLine,
            promptPayload = scrubbed.text.trim(),
            redactedFieldCount = redactions,
            redactedCategories = categories.toList(),
            hasSpeedTestData = true,
            hasDiagnosticsData = false
        )
    }

    fun buildFromDiagnostics(
        diagState: DiagnosticsUiState,
        latestRecord: SpeedTestRecord?,
        promisedDownloadMbps: Double = 100.0,
        slaThresholdPercent: Int = 70
    ): RedactedTelemetryContext {
        val knownSsids = listOfNotNull(latestRecord?.wifiSsid)
        var redactions = 0
        val categories = linkedSetOf<String>()
        var hasDiag = false

        val payload = buildString {
            appendLine("Source: PulseNet Diagnostics & Telemetry Snapshot")

            if (latestRecord != null) {
                val base = buildFromRecord(
                    record = latestRecord,
                    promisedDownloadMbps = promisedDownloadMbps,
                    slaThresholdPercent = slaThresholdPercent,
                    sourceLabel = "Latest Speed Test"
                )
                redactions += base.redactedFieldCount
                categories.addAll(base.redactedCategories)
                appendLine("--- Speed Test Telemetry ---")
                appendLine(base.promptPayload)
            }

            val lanWan = (diagState.lanWan as? DiagnosticModuleState.Ready)?.data
            if (lanWan != null) {
                hasDiag = true
                if (!lanWan.gatewayIp.isNullOrBlank()) {
                    redactions += 1
                    categories.add("IP Addresses")
                }
                appendLine("--- LAN vs WAN Bottleneck Probe ---")
                appendLine("Verdict: ${lanWan.verdict.title}")
                appendLine("Gateway RTT: ${lanWan.gatewayRttMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "N/A"} (Gateway IP redacted)")
                appendLine("WAN Edge RTT: ${lanWan.wanRttMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "N/A"}")
                lanWan.wifiBandLabel?.let { appendLine("Wi-Fi Band: $it") }
                lanWan.wifiRssiDbm?.let { appendLine("Wi-Fi RSSI: $it dBm") }
                lanWan.wifiLinkSpeedMbps?.let { appendLine("Wi-Fi PHY Link Rate: $it Mbps") }
                appendLine("Explanation: ${lanWan.explanation}")
            }

            val dualStack = (diagState.dualStackNat as? DiagnosticModuleState.Ready)?.data
            if (dualStack != null) {
                hasDiag = true
                if (!dualStack.localIpv4.isNullOrBlank()) {
                    redactions += 1
                    categories.add("IP Addresses")
                }
                if (!dualStack.publicIp.isNullOrBlank()) {
                    redactions += 1
                    categories.add("IP Addresses")
                }
                appendLine("--- Dual-Stack & NAT Probe ---")
                appendLine("Stack Preference: ${dualStack.stackPreference.label}")
                appendLine("IPv4 Reachable: ${dualStack.ipv4Reachable} (${dualStack.ipv4RttMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "N/A"})")
                appendLine("IPv6 Reachable: ${dualStack.ipv6Reachable} (${dualStack.ipv6RttMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "N/A"})")
                appendLine(
                    "NAT Classification: ${dualStack.natClassification.label} [${dualStack.natClassification.name}] (LAN & Public IPs redacted)"
                )
            }

            val multiRegion = (diagState.multiRegion as? DiagnosticModuleState.Ready)?.data
            if (multiRegion != null) {
                hasDiag = true
                appendLine("--- Multi-Region Edge Peering ---")
                multiRegion.fastestRegion?.let {
                    appendLine("Fastest Region: ${it.displayName} (${multiRegion.fastestRttMs?.let { r -> String.format(Locale.US, "%.1f ms", r) } ?: "N/A"})")
                }
                multiRegion.probes.forEach { probe ->
                    appendLine(
                        "  ${probe.region.code}: " +
                            if (probe.reachable && probe.rttMs != null) String.format(Locale.US, "%.1f ms", probe.rttMs) else "Timeout"
                    )
                }
            }

            val tlsPqc = (diagState.tlsPqcAudit as? DiagnosticModuleState.Ready)?.data
            if (tlsPqc != null) {
                hasDiag = true
                appendLine("--- TLS 1.3 & Post-Quantum Audit ---")
                appendLine("TLS Version: ${tlsPqc.tlsProtocol} | Cipher: ${tlsPqc.cipherSuite} | KEX: ${tlsPqc.keyExchangeGroup}")
                appendLine("PQC Grade: ${tlsPqc.grade.badge} | Readiness Score: ${tlsPqc.readinessScore}/100")
            }

            val protocolSuite = (diagState.protocolSuiteAudit as? DiagnosticModuleState.Ready)?.data
            if (protocolSuite != null) {
                hasDiag = true
                appendLine("--- Protocol, Burst Loss & Privacy Audit ---")
                appendLine(
                    String.format(
                        Locale.US,
                        "Handshake: DNS %.1fms | TCP %.1fms | TLS %.1fms | TTFB %.1fms | Protocol %s | HTTP/3 Advertised=%s",
                        protocolSuite.protocolTiming.dnsMs,
                        protocolSuite.protocolTiming.tcpMs,
                        protocolSuite.protocolTiming.tlsMs,
                        protocolSuite.protocolTiming.ttfbMs,
                        protocolSuite.protocolTiming.negotiatedProtocol,
                        protocolSuite.protocolTiming.http3Advertised
                    )
                )
                appendLine(
                    String.format(
                        Locale.US,
                        "Burst Loss (%d probes): %.1f%% loss | p95 %s ms | Jitter %s ms | Stability %d/100",
                        protocolSuite.burstMetrics.sentCount,
                        protocolSuite.burstMetrics.lossPercent,
                        protocolSuite.burstMetrics.p95Ms?.let { String.format(Locale.US, "%.1f", it) } ?: "N/A",
                        protocolSuite.burstMetrics.jitterMs?.let { String.format(Locale.US, "%.1f", it) } ?: "N/A",
                        protocolSuite.burstMetrics.stabilityScore
                    )
                )
                appendLine(
                    "Privacy Posture: Grade=${protocolSuite.privacyPosture.grade.label}, VPN=${protocolSuite.privacyPosture.vpnActive}, Proxy=${protocolSuite.privacyPosture.httpProxyDetected}, PrivateDNS=${protocolSuite.privacyPosture.privateDnsActive}"
                )
            }

            if (!hasDiag && latestRecord == null) {
                appendLine("No completed speed test or diagnostic probe captured yet. Provide general high-impact Wi-Fi, router QoS, and latency optimization guidance.")
            }
        }

        val scrubbed = scrubText(payload, knownSsids)
        redactions += scrubbed.redactedCount
        categories.addAll(scrubbed.categories)

        val parts = buildList {
            if (hasDiag) add("Diagnostics")
            if (latestRecord != null) {
                add(String.format(Locale.US, "↓%.1f / ↑%.1f Mbps", latestRecord.downloadMbps, latestRecord.uploadMbps))
            }
            if (isEmpty()) add("General Network Context")
        }

        return RedactedTelemetryContext(
            sourceLabel = if (hasDiag) "Diagnostics + Telemetry" else if (latestRecord != null) "Latest Speed Test" else "Ready for Analysis",
            summaryLine = parts.joinToString(" • "),
            promptPayload = scrubbed.text.trim(),
            redactedFieldCount = redactions,
            redactedCategories = categories.toList(),
            hasSpeedTestData = latestRecord != null,
            hasDiagnosticsData = hasDiag
        )
    }
}
