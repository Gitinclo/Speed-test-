package com.example.domain.diagnostics

import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.domain.model.SpeedTestRecord
import java.util.Locale

/**
 * Pure root-cause analyzer isolating whether latency or throughput degradation originates
 * on the local Wi-Fi/router hop (LAN), router buffer queue (Bufferbloat), or upstream ISP/WAN.
 */
object BottleneckAnalyzer {

    fun formatWifiBand(frequencyMhz: Int?): String? = when {
        frequencyMhz == null -> null
        frequencyMhz in 5925..7125 -> "6 GHz (Wi-Fi 6E/7)"
        frequencyMhz in 4900..5924 -> "5 GHz"
        frequencyMhz in 2400..2500 -> "2.4 GHz"
        else -> "$frequencyMhz MHz"
    }

    fun analyze(
        env: NetworkEnvironment,
        gatewayIp: String?,
        gatewayRttMs: Double?,
        wanRttMs: Double?,
        latestRecord: SpeedTestRecord?,
        measuredAtMillis: Long = System.currentTimeMillis()
    ): LanWanDiagnosticResult {
        val bandLabel = formatWifiBand(env.wifiFrequencyMhz)
        if (!env.isConnected || env.transport == NetworkTransport.OFFLINE) {
            return LanWanDiagnosticResult(
                gatewayIp = gatewayIp,
                gatewayRttMs = gatewayRttMs,
                wanRttMs = wanRttMs,
                wifiBandLabel = bandLabel,
                wifiRssiDbm = env.wifiRssiDbm,
                wifiLinkSpeedMbps = env.wifiLinkSpeedMbps,
                verdict = BottleneckVerdict.OFFLINE,
                explanation = "Device has no active internet transport to compare LAN and WAN hops.",
                recommendation = "Reconnect to Wi-Fi or cellular data and re-run diagnostics.",
                measuredAtMillis = measuredAtMillis
            )
        }

        val isWifi = env.transport == NetworkTransport.WIFI
        val weakRssi = isWifi && env.wifiRssiDbm != null && env.wifiRssiDbm <= -72
        val slowPhy = isWifi && env.wifiLinkSpeedMbps != null && env.wifiLinkSpeedMbps <= 100
        val highGatewayRtt = gatewayRttMs != null && gatewayRttMs >= 15.0
        val severeBufferbloat = latestRecord?.bufferbloatGrade in setOf(
            BufferbloatGrade.C,
            BufferbloatGrade.D,
            BufferbloatGrade.F
        )
        val highWanRtt = wanRttMs != null && wanRttMs >= 70.0
        val healthyGateway = gatewayRttMs == null || gatewayRttMs < 12.0

        val (verdict, explanation, recommendation) = when {
            weakRssi || highGatewayRtt || slowPhy -> {
                val reasons = buildList {
                    if (highGatewayRtt && gatewayRttMs != null) {
                        add(String.format(Locale.US, "router hop is elevated (%.1f ms)", gatewayRttMs))
                    }
                    if (weakRssi && env.wifiRssiDbm != null) {
                        add("weak Wi-Fi signal (${env.wifiRssiDbm} dBm)")
                    }
                    if (slowPhy && env.wifiLinkSpeedMbps != null) {
                        add("low PHY link rate (${env.wifiLinkSpeedMbps} Mbps)")
                    }
                }.joinToString(", ")
                Triple(
                    BottleneckVerdict.LOCAL_WIFI_OR_ROUTER,
                    "Degradation is happening inside your local network: $reasons.",
                    if (env.wifiFrequencyMhz != null && env.wifiFrequencyMhz < 3000) {
                        "Switch from 2.4 GHz to 5 GHz or 6 GHz, or move closer to your access point."
                    } else {
                        "Move closer to the router, reduce wall obstructions, or use a wired mesh node."
                    }
                )
            }
            severeBufferbloat -> {
                Triple(
                    BottleneckVerdict.ROUTER_BUFFERBLOAT,
                    "Idle router hop is clean, but loaded latency spikes under saturation (Grade ${latestRecord?.bufferbloatGrade?.code}).",
                    "Enable SQM (Cake / fq_codel) or QoS bandwidth limits on your router to prevent queue bloat."
                )
            }
            highWanRtt && healthyGateway -> {
                val gwSummary = gatewayRttMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "low"
                val wanSummary = wanRttMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "high"
                Triple(
                    BottleneckVerdict.ISP_OR_WAN,
                    "Local gateway hop is fast ($gwSummary), while WAN edge latency is high ($wanSummary).",
                    "Your Wi-Fi/router is healthy—check for ISP congestion, VPN routing, or try a closer server region."
                )
            }
            else -> {
                val gwSummary = gatewayRttMs?.let { String.format(Locale.US, "%.1f ms LAN", it) } ?: "Local hop clean"
                val wanSummary = wanRttMs?.let { String.format(Locale.US, "%.1f ms WAN", it) } ?: "WAN verified"
                Triple(
                    BottleneckVerdict.HEALTHY,
                    "Both local link and upstream path look balanced ($gwSummary vs. $wanSummary).",
                    "No immediate bottleneck detected. Run a Thorough test to verify stability under sustained load."
                )
            }
        }

        return LanWanDiagnosticResult(
            gatewayIp = gatewayIp,
            gatewayRttMs = gatewayRttMs,
            wanRttMs = wanRttMs,
            wifiBandLabel = bandLabel,
            wifiRssiDbm = env.wifiRssiDbm,
            wifiLinkSpeedMbps = env.wifiLinkSpeedMbps,
            verdict = verdict,
            explanation = explanation,
            recommendation = recommendation,
            measuredAtMillis = measuredAtMillis
        )
    }
}
