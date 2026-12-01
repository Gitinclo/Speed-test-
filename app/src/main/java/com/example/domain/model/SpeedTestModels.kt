package com.example.domain.model

enum class SpeedUnit {
    MBPS,
    MB_PER_SEC
}

enum class BackendMode {
    CLOUDFLARE,
    CUSTOM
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
    val parallelStreams: Int = 6,
    val testDurationSeconds: Int = 12,
    val monitorIntervalHours: Int = 0,
    val wifiOnlyBackground: Boolean = true,
    val notifyOnSlowSpeed: Boolean = false,
    val slowSpeedThresholdMbps: Double = 25.0,
    val lastBackgroundRunMillis: Long = 0L,
    val lastBackgroundStatus: String = "Not scheduled"
)

data class NetworkEnvironment(
    val transport: NetworkTransport = NetworkTransport.UNKNOWN,
    val isConnected: Boolean = false,
    val isMetered: Boolean = false,
    val isValidated: Boolean = false,
    val isVpn: Boolean = false,
    val wifiSsid: String? = null,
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
    val downloadMbps: Double,
    val uploadMbps: Double,
    val bytesTransferred: Long,
    val parallelStreams: Int,
    val durationSeconds: Int,
    val isBackgroundCheck: Boolean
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
        val currentJitterMs: Double?
    ) : SpeedTestUiState

    data class TestingDownload(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata,
        val progress: Float,
        val liveSpeedMbps: Double,
        val pingMs: Double,
        val jitterMs: Double,
        val samples: List<SpeedSample>,
        val bytesTransferred: Long,
        val isWarmUp: Boolean
    ) : SpeedTestUiState

    data class TestingUpload(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata,
        val progress: Float,
        val liveSpeedMbps: Double,
        val downloadMbps: Double,
        val pingMs: Double,
        val jitterMs: Double,
        val samples: List<SpeedSample>,
        val downloadSamples: List<SpeedSample> = emptyList(),
        val bytesTransferred: Long,
        val isWarmUp: Boolean
    ) : SpeedTestUiState

    data class Completed(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata,
        val record: SpeedTestRecord,
        val downloadSamples: List<SpeedSample>,
        val uploadSamples: List<SpeedSample>
    ) : SpeedTestUiState

    data class InterruptedOrError(
        override val networkEnv: NetworkEnvironment,
        override val edgeMetadata: EdgeMetadata,
        val title: String,
        val message: String,
        val isNetworkSwitch: Boolean
    ) : SpeedTestUiState
}
