package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.SpeedTestRecord

@Entity(
    tableName = "speed_test_records",
    indices = [
        Index(value = ["timestampMillis"]),
        Index(value = ["networkType", "timestampMillis"])
    ]
)
data class SpeedTestRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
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
    val bufferbloatGrade: String? = null,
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
) {
    fun toDomain(): SpeedTestRecord = SpeedTestRecord(
        id = id,
        timestampMillis = timestampMillis,
        networkType = networkType,
        wifiSsid = wifiSsid,
        ispName = ispName,
        serverHost = serverHost,
        edgeColo = edgeColo,
        pingMs = pingMs,
        jitterMs = jitterMs,
        loadedDownloadPingMs = loadedDownloadPingMs,
        loadedUploadPingMs = loadedUploadPingMs,
        bufferbloatGrade = BufferbloatGrade.fromCode(bufferbloatGrade),
        downloadMbps = downloadMbps,
        uploadMbps = uploadMbps,
        bytesTransferred = bytesTransferred,
        parallelStreams = parallelStreams,
        durationSeconds = durationSeconds,
        isBackgroundCheck = isBackgroundCheck,
        cappedByDataLimit = cappedByDataLimit,
        singleStreamDownloadMbps = singleStreamDownloadMbps,
        p50DownloadMbps = p50DownloadMbps,
        p95DownloadMbps = p95DownloadMbps,
        p99DownloadMbps = p99DownloadMbps,
        peakDownloadMbps = peakDownloadMbps,
        rfc3550JitterMs = rfc3550JitterMs,
        packetLossPercent = packetLossPercent,
        httpProtocol = httpProtocol,
        mosScore = mosScore
    )

    companion object {
        fun fromDomain(record: SpeedTestRecord): SpeedTestRecordEntity = SpeedTestRecordEntity(
            id = record.id,
            timestampMillis = record.timestampMillis,
            networkType = record.networkType,
            wifiSsid = record.wifiSsid,
            ispName = record.ispName,
            serverHost = record.serverHost,
            edgeColo = record.edgeColo,
            pingMs = record.pingMs,
            jitterMs = record.jitterMs,
            loadedDownloadPingMs = record.loadedDownloadPingMs,
            loadedUploadPingMs = record.loadedUploadPingMs,
            bufferbloatGrade = record.bufferbloatGrade?.name,
            downloadMbps = record.downloadMbps,
            uploadMbps = record.uploadMbps,
            bytesTransferred = record.bytesTransferred,
            parallelStreams = record.parallelStreams,
            durationSeconds = record.durationSeconds,
            isBackgroundCheck = record.isBackgroundCheck,
            cappedByDataLimit = record.cappedByDataLimit,
            singleStreamDownloadMbps = record.singleStreamDownloadMbps,
            p50DownloadMbps = record.p50DownloadMbps,
            p95DownloadMbps = record.p95DownloadMbps,
            p99DownloadMbps = record.p99DownloadMbps,
            peakDownloadMbps = record.peakDownloadMbps,
            rfc3550JitterMs = record.rfc3550JitterMs,
            packetLossPercent = record.packetLossPercent,
            httpProtocol = record.httpProtocol,
            mosScore = record.mosScore
        )
    }
}
