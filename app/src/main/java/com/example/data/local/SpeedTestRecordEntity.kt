package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.BufferbloatGrade
import com.example.domain.model.SpeedTestRecord

@Entity(tableName = "speed_test_records")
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
    val cappedByDataLimit: Boolean = false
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
        cappedByDataLimit = cappedByDataLimit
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
            cappedByDataLimit = record.cappedByDataLimit
        )
    }
}
