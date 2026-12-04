package com.example.domain.diagnostics

import com.example.domain.model.ServerRegion

sealed interface DiagnosticModuleState<out T> {
    data object Idle : DiagnosticModuleState<Nothing>
    data class Running(val statusText: String = "Running probe…") : DiagnosticModuleState<Nothing>
    data class Ready<T>(val data: T) : DiagnosticModuleState<T>
    data class Error(val message: String) : DiagnosticModuleState<Nothing>
}

enum class ReadinessTier(val label: String) {
    OPTIMAL("Optimal"),
    GOOD("Good"),
    FAIR("Fair"),
    DEGRADED("Degraded")
}

enum class ReadinessCategory(val title: String) {
    STREAMING_4K("4K HDR Streaming"),
    CLOUD_GAMING("Cloud & Online Gaming"),
    VIDEO_VOIP("Video Calls & VoIP"),
    WEB_BROWSING("Web & Cloud Apps")
}

data class AppReadinessItem(
    val category: ReadinessCategory,
    val tier: ReadinessTier,
    val headline: String,
    val detail: String
)

data class AppReadinessReport(
    val mosScore: Double,
    val mosLabel: String,
    val items: List<AppReadinessItem>
)

enum class BottleneckVerdict(val title: String) {
    HEALTHY("Healthy End-to-End Path"),
    LOCAL_WIFI_OR_ROUTER("Local Wi-Fi / Router Bottleneck"),
    ROUTER_BUFFERBLOAT("Router Queue Bufferbloat"),
    ISP_OR_WAN("ISP / WAN Upstream Bottleneck"),
    OFFLINE("No Active Network")
}

data class LanWanDiagnosticResult(
    val gatewayIp: String?,
    val gatewayRttMs: Double?,
    val wanRttMs: Double?,
    val wifiBandLabel: String?,
    val wifiRssiDbm: Int?,
    val wifiLinkSpeedMbps: Int?,
    val verdict: BottleneckVerdict,
    val explanation: String,
    val recommendation: String,
    val measuredAtMillis: Long
)

enum class NatClassification(val label: String, val summary: String) {
    DIRECT_PUBLIC(
        label = "Direct Public IP",
        summary = "Device holds a globally routable IP without NAT translation."
    ),
    STANDARD_NAT(
        label = "Standard NAT (RFC 1918)",
        summary = "Private LAN IP behind a standard home/office router NAT."
    ),
    CGNAT(
        label = "Carrier-Grade NAT (100.64/10)",
        summary = "ISP shares public IPv4 space; port forwarding & P2P hosting may be blocked."
    ),
    DOUBLE_NAT_OR_VPN(
        label = "VPN / Tunnel NAT",
        summary = "Traffic is routed through an active VPN tunnel masking the local ISP gateway."
    ),
    UNKNOWN(
        label = "Undetermined",
        summary = "Could not inspect both local interface and public edge IP."
    )
}

enum class StackPreference(val label: String) {
    IPV6_PREFERRED("IPv6 Faster (Happy Eyeballs)"),
    IPV4_PREFERRED("IPv4 Faster"),
    IPV4_ONLY("IPv4 Only"),
    IPV6_ONLY("IPv6 Only"),
    UNREACHABLE("No Stack Reachable")
}

data class DualStackNatResult(
    val ipv4Reachable: Boolean,
    val ipv4RttMs: Double?,
    val ipv4ResolvedHost: String?,
    val ipv6Reachable: Boolean,
    val ipv6RttMs: Double?,
    val ipv6ResolvedHost: String?,
    val stackPreference: StackPreference,
    val rttDeltaMs: Double?,
    val localIpv4: String?,
    val localIpv6: String?,
    val publicIp: String?,
    val natClassification: NatClassification,
    val measuredAtMillis: Long
)

data class RegionLatencyProbe(
    val region: ServerRegion,
    val rttMs: Double?,
    val jitterMs: Double?,
    val packetLossPercent: Double,
    val reachable: Boolean
)

data class MultiRegionPathResult(
    val probes: List<RegionLatencyProbe>,
    val fastestRegion: ServerRegion?,
    val fastestRttMs: Double?,
    val measuredAtMillis: Long
)
