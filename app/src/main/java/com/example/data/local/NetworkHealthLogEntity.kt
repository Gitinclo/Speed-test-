package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.model.HealthStatus
import com.example.domain.model.NetworkHealthLog

@Entity(
    tableName = "network_health_logs",
    indices = [
        Index(value = ["timestampMillis"])
    ]
)
data class NetworkHealthLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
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
    val healthStatus: String,
    val notes: String
) {
    fun toDomain(): NetworkHealthLog = NetworkHealthLog(
        id = id,
        timestampMillis = timestampMillis,
        isWifiConnected = isWifiConnected,
        transportType = transportType,
        wifiSsid = wifiSsid,
        rssiDbm = rssiDbm,
        linkSpeedMbps = linkSpeedMbps,
        frequencyMhz = frequencyMhz,
        downstreamBandwidthKbps = downstreamBandwidthKbps,
        upstreamBandwidthKbps = upstreamBandwidthKbps,
        isMetered = isMetered,
        isValidated = isValidated,
        pingMs = pingMs,
        healthStatus = runCatching { HealthStatus.valueOf(healthStatus) }
            .getOrDefault(HealthStatus.OFFLINE),
        notes = notes
    )

    companion object {
        fun fromDomain(log: NetworkHealthLog): NetworkHealthLogEntity = NetworkHealthLogEntity(
            id = log.id,
            timestampMillis = log.timestampMillis,
            isWifiConnected = log.isWifiConnected,
            transportType = log.transportType,
            wifiSsid = log.wifiSsid,
            rssiDbm = log.rssiDbm,
            linkSpeedMbps = log.linkSpeedMbps,
            frequencyMhz = log.frequencyMhz,
            downstreamBandwidthKbps = log.downstreamBandwidthKbps,
            upstreamBandwidthKbps = log.upstreamBandwidthKbps,
            isMetered = log.isMetered,
            isValidated = log.isValidated,
            pingMs = log.pingMs,
            healthStatus = log.healthStatus.name,
            notes = log.notes
        )
    }
}
