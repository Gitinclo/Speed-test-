package com.example.domain.model

enum class SpeedUnit {
    MBPS,
    MB_PER_SEC,
    GBPS
}

enum class HttpProtocolPreference(
    val displayName: String,
    val shortLabel: String,
    val description: String
) {
    AUTO_HTTP2(
        displayName = "Auto (HTTP/2)",
        shortLabel = "HTTP/2",
        description = "Multiplexed HTTP/2 with automatic HTTP/1.1 fallback"
    ),
    FORCE_HTTP1_1(
        displayName = "Force HTTP/1.1",
        shortLabel = "HTTP/1.1",
        description = "Dedicated parallel TCP streams without HTTP/2 muxing"
    )
}

enum class BackendMode {
    CLOUDFLARE,
    CUSTOM
}

enum class BufferbloatGrade(
    val code: String,
    val title: String,
    val impactNote: String
) {
    A_PLUS(
        code = "A+",
        title = "Zero Bloat",
        impactNote = "Ideal for competitive gaming, VoIP & 4K video calls under full load."
    ),
    A(
        code = "A",
        title = "Low Bloat",
        impactNote = "Responsive under heavy load; video calls and gaming stay smooth."
    ),
    B(
        code = "B",
        title = "Moderate Bloat",
        impactNote = "Minor latency spikes during big downloads; generally solid for calls."
    ),
    C(
        code = "C",
        title = "Noticeable Bloat",
        impactNote = "Latency rises sharply under load; gaming/VoIP may lag during downloads."
    ),
    D(
        code = "D",
        title = "High Bloat",
        impactNote = "Router queues saturate under load; enable SQM/QoS on your router."
    ),
    F(
        code = "F",
        title = "Severe Bloat",
        impactNote = "Heavy queue congestion causes severe lag spikes when link is busy."
    );

    companion object {
        fun fromCode(code: String?): BufferbloatGrade? = entries.firstOrNull {
            it.name.equals(code, ignoreCase = true) || it.code.equals(code, ignoreCase = true)
        }
    }
}

enum class ServerRegion(
    val displayName: String,
    val code: String,
    val subtitle: String,
    val queryParam: String
) {
    AUTO(
        displayName = "Auto (Nearest Edge)",
        code = "AUTO",
        subtitle = "Global Anycast lowest-latency routing",
        queryParam = "auto"
    ),
    US_EAST(
        displayName = "US East (Ashburn)",
        code = "IAD",
        subtitle = "North America East Coast hub",
        queryParam = "us-east"
    ),
    EU_CENTRAL(
        displayName = "Europe (Frankfurt)",
        code = "FRA",
        subtitle = "Central European IX peering",
        queryParam = "eu-central"
    ),
    AP_SOUTH(
        displayName = "Asia South (Mumbai)",
        code = "BOM",
        subtitle = "India West regional edge",
        queryParam = "ap-south"
    ),
    AP_SOUTHEAST(
        displayName = "Asia Pacific (Singapore)",
        code = "SIN",
        subtitle = "Southeast Asia subsea gateway",
        queryParam = "ap-southeast"
    )
}

enum class TestMode(
    val displayName: String,
    val description: String,
    val parallelStreams: Int,
    val durationSeconds: Int,
    val pingProbes: Int,
    val warmUpMillis: Long
) {
    QUICK(
        displayName = "Quick",
        description = "Fast check • 4 streams • 10s • 10 pings",
        parallelStreams = 4,
        durationSeconds = 10,
        pingProbes = 10,
        warmUpMillis = 1_000L
    ),
    THOROUGH(
        displayName = "Thorough",
        description = "Deep saturation • 8 streams • 15s • 20 pings",
        parallelStreams = 8,
        durationSeconds = 15,
        pingProbes = 20,
        warmUpMillis = 2_000L
    )
}

enum class HardwareTuningProfile(
    val displayName: String,
    val shortLabel: String,
    val description: String,
    val recommendedStreams: Int,
    val downloadScratchBytes: Int,
    val uploadChunkBytes: Long,
    val uploadWriteSliceBytes: Int
) {
    BALANCED(
        displayName = "Balanced Auto",
        shortLabel = "Balanced",
        description = "6 streams • 64 KB I/O • suited for most 5G and Wi-Fi 6 phones",
        recommendedStreams = 6,
        downloadScratchBytes = 64 * 1024,
        uploadChunkBytes = 8L * 1024L * 1024L,
        uploadWriteSliceBytes = 64 * 1024
    ),
    MID_RANGE_ECO(
        displayName = "Mid-Range / 90 Hz Eco",
        shortLabel = "90 Hz Eco",
        description = "4 streams • 32 KB I/O • 4 MB chunks to prevent GC pauses on Dimensity/mid-tier SoCs",
        recommendedStreams = 4,
        downloadScratchBytes = 32 * 1024,
        uploadChunkBytes = 4L * 1024L * 1024L,
        uploadWriteSliceBytes = 32 * 1024
    ),
    FLAGSHIP_WIFI7(
        displayName = "Flagship / Wi-Fi 7 120 Hz",
        shortLabel = "Wi-Fi 7 120Hz",
        description = "8 streams • 128 KB I/O • 16 MB chunks to saturate multi-gig Wi-Fi 7 & 5G SA links",
        recommendedStreams = 8,
        downloadScratchBytes = 128 * 1024,
        uploadChunkBytes = 16L * 1024L * 1024L,
        uploadWriteSliceBytes = 128 * 1024
    )
}

enum class NetworkTransport {
    WIFI,
    CELLULAR,
    ETHERNET,
    OFFLINE,
    UNKNOWN
}

data class UserSettings(
    val speedUnit: SpeedUnit = SpeedUnit.MBPS,
    val backendMode: BackendMode = BackendMode.CLOUDFLARE,
    val customBaseUrl: String = "",
    val serverRegion: ServerRegion = ServerRegion.AUTO,
    val testMode: TestMode = TestMode.QUICK,
    val parallelStreams: Int = 6,
    val testDurationSeconds: Int = 12,
    val dataCapMb: Int = 0, // 0 = Unlimited
    val saveHistoryEnabled: Boolean = true,
    val redactSensitiveExports: Boolean = true,
    val hardwareTuningProfile: HardwareTuningProfile = HardwareTuningProfile.BALANCED,
    val httpProtocolPreference: HttpProtocolPreference = HttpProtocolPreference.AUTO_HTTP2,
    val singleStreamComparisonEnabled: Boolean = false,
    val monitorIntervalHours: Int = 0,
    val monitorIntervalMinutes: Int = 0,
    val wifiOnlyBackground: Boolean = true,
    val requireBatteryNotLow: Boolean = true,
    val requireChargingForBackground: Boolean = false,
    val monthlyBackgroundDataCapMb: Int = 500,
    val monthlyBackgroundUsedMb: Double = 0.0,
    val monthlyUsageMonthKey: String = "",
    val notifyOnSlowSpeed: Boolean = false,
    val slowSpeedThresholdMbps: Double = 25.0,
    val ispPromisedDownloadMbps: Double = 100.0,
    val slaAlertThresholdPercent: Int = 70,
    val lastBackgroundRunMillis: Long = 0L,
    val lastBackgroundStatus: String = "Not scheduled"
) {
    val effectiveMonitorMinutes: Int
        get() = when {
            monitorIntervalMinutes > 0 -> monitorIntervalMinutes
            monitorIntervalHours > 0 -> monitorIntervalHours * 60
            else -> 0
        }

    val effectiveSlaThresholdMbps: Double
        get() = (ispPromisedDownloadMbps.coerceAtLeast(1.0) * slaAlertThresholdPercent.coerceIn(10, 100) / 100.0)
}

data class NetworkEnvironment(
    val transport: NetworkTransport = NetworkTransport.UNKNOWN,
    val isConnected: Boolean = false,
    val isMetered: Boolean = false,
    val isValidated: Boolean = false,
    val isVpn: Boolean = false,
    val wifiSsid: String? = null,
    val wifiRssiDbm: Int? = null,
    val wifiLinkSpeedMbps: Int? = null,
    val wifiFrequencyMhz: Int? = null,
    val hasLocationPermission: Boolean = false,
    val networkHandle: Long = -1L
)

data class EdgeMetadata(
    val clientIp: String = "",
    val ispName: String = "Detecting…",
    val asn: Int? = null,
    val edgeColo: String? = null,
    val city: String? = null,
    val country: String? = null,
    val httpProtocol: String? = null
) {
    val formattedEdge: String?
        get() = when {
            !edgeColo.isNullOrBlank() && !city.isNullOrBlank() -> "$edgeColo • $city"
            !edgeColo.isNullOrBlank() -> edgeColo
            !city.isNullOrBlank() -> city
            else -> null
        }
}

data class SpeedSample(
    val elapsedMs: Long,
    val mbps: Double,
    val isWarmUp: Boolean
)

enum class LatencySamplePhase {
    IDLE_PING,
    LOADED_DOWNLOAD,
    LOADED_UPLOAD
}

data class LatencySample(
    val elapsedMs: Long,
    val rttMs: Double,
    val phase: LatencySamplePhase
)

enum class StabilityGrade {
    CALIBRATING,
    STEADY,
    VARIABLE,
    UNSTABLE
}

data class ThroughputStability(
    val coefficientOfVariationPercent: Double = 0.0,
    val grade: StabilityGrade = StabilityGrade.CALIBRATING,
    val sampleCount: Int = 0
)

enum class HealthStatus {
    HEALTHY,
    DEGRADED,
    METERED_FALLBACK,
    OFFLINE
}

data class WifiLinkMetrics(
    val rssiDbm: Int? = null,
    val linkSpeedMbps: Int? = null,
    val frequencyMhz: Int? = null,
    val downstreamBandwidthKbps: Int = 0,
    val upstreamBandwidthKbps: Int = 0
)

data class NetworkHealthLog(
    val id: Long = 0L,
    val timestampMillis: Long,
    val isWifiConnected: Boolean,
    val transportType: String,
    val wifiSsid: String?,
    val rssiDbm: Int?,
    val linkSpeedMbps: Int?,
    val frequencyMhz: Int?,
    val downstreamBandwidthKbps: Int,
    val upstreamBandwidthKbps: Int,
    val isMetered: Boolean,
    val isValidated: Boolean,
    val pingMs: Double?,
    val healthStatus: HealthStatus,
    val notes: String
)

data class SpeedTestRecord(
    val id: Long = 0L,
    val timestampMillis: Long,
    val networkType: String,
    val wifiSsid: String?,
    val ispName: String,
    val serverHost: String,
    val edgeColo: String?,
    val pingMs: Double,
    val jitterMs: Double,
    val loadedDownloadPingMs: Double? = null,
    val loadedUploadPingMs: Double? = null,
    val bufferbloatGrade: BufferbloatGrade? = null,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val bytesTransferred: Long,
    val parallelStreams: Int,
    val durationSeconds: Int,
    val isBackgroundCheck: Boolean,
    val cappedByDataLimit: Boolean = false,
    val singleStreamDownloadMbps: Double? = null,
    val p50DownloadMbps: Double? = null,
    val p95DownloadMbps: Double? = null,
    val p99DownloadMbps: Double? = null,
    val peakDownloadMbps: Double? = null,
    val rfc3550JitterMs: Double? = null,
    val packetLossPercent: Double? = null,
    val httpProtocol: String? = null,
    val mosScore: Double? = null
)

sealed interface SpeedTestUiState {
    val networkEnv: NetworkEnvironment
    val edgeMetadata: EdgeMetadata

    val isRunning: Boolean
        get() = this is ResolvingEdge ||
            this is TestingPing ||
            this is TestingDownload ||
            this is TestingUpload

    data class Idle(
        override val networkEnv: NetworkEnvironment = NetworkEnvironment(),
        override val edgeMetadata: EdgeMetadata = EdgeMetadata(),
        val lastRecord: SpeedTestRecord? = null
    ) : SpeedTestUiState

    data class ResolvingEdge(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata
    ) : SpeedTestUiState

    data class TestingPing(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata,
        val progress: Float,
        val completedProbes: Int,
        val totalProbes: Int,
        val currentPingMs: Double?,
        val currentJitterMs: Double?,
        val probeSamples: List<LatencySample> = emptyList(),
        val packetLossPercent: Double = 0.0
    ) : SpeedTestUiState

    data class TestingDownload(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata,
        val progress: Float,
        val liveSpeedMbps: Double,
        val pingMs: Double,
        val jitterMs: Double,
        val loadedPingMs: Double? = null,
        val samples: List<SpeedSample>,
        val bytesTransferred: Long,
        val isWarmUp: Boolean,
        val isSingleStreamPhase: Boolean = false,
        val streamThroughputMbps: List<Double> = emptyList(),
        val loadedLatencySamples: List<LatencySample> = emptyList(),
        val pingProbeSamples: List<LatencySample> = emptyList(),
        val stability: ThroughputStability = ThroughputStability(),
        val negotiatedProtocol: String? = null,
        val remainingMillis: Long = 0L
    ) : SpeedTestUiState

    data class TestingUpload(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata,
        val progress: Float,
        val liveSpeedMbps: Double,
        val downloadMbps: Double,
        val pingMs: Double,
        val jitterMs: Double,
        val loadedDownloadPingMs: Double? = null,
        val loadedPingMs: Double? = null,
        val samples: List<SpeedSample>,
        val downloadSamples: List<SpeedSample> = emptyList(),
        val bytesTransferred: Long,
        val isWarmUp: Boolean,
        val streamThroughputMbps: List<Double> = emptyList(),
        val loadedLatencySamples: List<LatencySample> = emptyList(),
        val downloadLoadedLatencySamples: List<LatencySample> = emptyList(),
        val pingProbeSamples: List<LatencySample> = emptyList(),
        val stability: ThroughputStability = ThroughputStability(),
        val negotiatedProtocol: String? = null,
        val remainingMillis: Long = 0L
    ) : SpeedTestUiState

    data class Completed(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata,
        val record: SpeedTestRecord,
        val downloadSamples: List<SpeedSample>,
        val uploadSamples: List<SpeedSample>,
        val savedToHistory: Boolean = true,
        val pingProbeSamples: List<LatencySample> = emptyList(),
        val loadedDownloadLatencySamples: List<LatencySample> = emptyList(),
        val loadedUploadLatencySamples: List<LatencySample> = emptyList(),
        val downloadStability: ThroughputStability? = null,
        val uploadStability: ThroughputStability? = null
    ) : SpeedTestUiState

    data class InterruptedOrError(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata,
        val title: String,
        val message: String,
        val isNetworkSwitch: Boolean
    ) : SpeedTestUiState
}
