package com.example.domain.subscription

import com.example.domain.model.SpeedTestRecord
import java.util.Calendar
import java.util.TimeZone

enum class TimeOfDayWindow(
    val label: String,
    val rangeLabel: String
) {
    OVERNIGHT("Overnight", "00:00–06:00"),
    MORNING("Morning", "06:00–12:00"),
    AFTERNOON("Afternoon", "12:00–18:00"),
    EVENING_PEAK("Evening Peak", "18:00–24:00")
}

data class TimeOfDayStats(
    val window: TimeOfDayWindow,
    val sampleCount: Int,
    val avgDownloadMbps: Double,
    val avgUploadMbps: Double,
    val avgPingMs: Double,
    val breachCount: Int
)

data class IspSlaReport(
    val promisedDownloadMbps: Double,
    val thresholdPercent: Int,
    val thresholdMbps: Double,
    val totalTests: Int,
    val passingTests: Int,
    val breachCount: Int,
    val compliancePercent: Double,
    val avgDownloadMbps: Double,
    val minDownloadMbps: Double,
    val maxDownloadMbps: Double,
    val avgUploadMbps: Double,
    val avgPingMs: Double,
    val worstBreachRecord: SpeedTestRecord?,
    val timeOfDayBreakdown: List<TimeOfDayStats>
)

/**
 * Pure domain evaluator computing ISP SLA compliance, breach counts, and time-of-day congestion breakdown.
 */
object IspSlaAnalyzer {

    fun effectiveThresholdMbps(promisedDownloadMbps: Double, thresholdPercent: Int): Double {
        val safePromised = promisedDownloadMbps.coerceAtLeast(1.0)
        val safePercent = thresholdPercent.coerceIn(10, 100)
        return safePromised * (safePercent / 100.0)
    }

    fun isSlaBreach(
        record: SpeedTestRecord,
        promisedDownloadMbps: Double,
        thresholdPercent: Int
    ): Boolean = record.downloadMbps < effectiveThresholdMbps(promisedDownloadMbps, thresholdPercent)

    fun evaluate(
        records: List<SpeedTestRecord>,
        promisedDownloadMbps: Double,
        thresholdPercent: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): IspSlaReport {
        val safePromised = promisedDownloadMbps.coerceAtLeast(1.0)
        val safePercent = thresholdPercent.coerceIn(10, 100)
        val thresholdMbps = effectiveThresholdMbps(safePromised, safePercent)

        if (records.isEmpty()) {
            return IspSlaReport(
                promisedDownloadMbps = safePromised,
                thresholdPercent = safePercent,
                thresholdMbps = thresholdMbps,
                totalTests = 0,
                passingTests = 0,
                breachCount = 0,
                compliancePercent = 100.0,
                avgDownloadMbps = 0.0,
                minDownloadMbps = 0.0,
                maxDownloadMbps = 0.0,
                avgUploadMbps = 0.0,
                avgPingMs = 0.0,
                worstBreachRecord = null,
                timeOfDayBreakdown = TimeOfDayWindow.entries.map { window ->
                    TimeOfDayStats(
                        window = window,
                        sampleCount = 0,
                        avgDownloadMbps = 0.0,
                        avgUploadMbps = 0.0,
                        avgPingMs = 0.0,
                        breachCount = 0
                    )
                }
            )
        }

        val breaches = records.filter { it.downloadMbps < thresholdMbps }
        val passing = records.size - breaches.size
        val compliancePercent = (passing.toDouble() / records.size.toDouble()) * 100.0

        val bucketMap = TimeOfDayWindow.entries.associateWith { mutableListOf<SpeedTestRecord>() }
        val cal = Calendar.getInstance(timeZone)
        records.forEach { rec ->
            cal.timeInMillis = rec.timestampMillis
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val window = when (hour) {
                in 0..5 -> TimeOfDayWindow.OVERNIGHT
                in 6..11 -> TimeOfDayWindow.MORNING
                in 12..17 -> TimeOfDayWindow.AFTERNOON
                else -> TimeOfDayWindow.EVENING_PEAK
            }
            bucketMap.getValue(window).add(rec)
        }

        val breakdown = TimeOfDayWindow.entries.map { window ->
            val list = bucketMap.getValue(window)
            if (list.isEmpty()) {
                TimeOfDayStats(
                    window = window,
                    sampleCount = 0,
                    avgDownloadMbps = 0.0,
                    avgUploadMbps = 0.0,
                    avgPingMs = 0.0,
                    breachCount = 0
                )
            } else {
                TimeOfDayStats(
                    window = window,
                    sampleCount = list.size,
                    avgDownloadMbps = list.map { it.downloadMbps }.average(),
                    avgUploadMbps = list.map { it.uploadMbps }.average(),
                    avgPingMs = list.map { it.pingMs }.average(),
                    breachCount = list.count { it.downloadMbps < thresholdMbps }
                )
            }
        }

        return IspSlaReport(
            promisedDownloadMbps = safePromised,
            thresholdPercent = safePercent,
            thresholdMbps = thresholdMbps,
            totalTests = records.size,
            passingTests = passing,
            breachCount = breaches.size,
            compliancePercent = compliancePercent,
            avgDownloadMbps = records.map { it.downloadMbps }.average(),
            minDownloadMbps = records.minOf { it.downloadMbps },
            maxDownloadMbps = records.maxOf { it.downloadMbps },
            avgUploadMbps = records.map { it.uploadMbps }.average(),
            avgPingMs = records.map { it.pingMs }.average(),
            worstBreachRecord = breaches.minByOrNull { it.downloadMbps },
            timeOfDayBreakdown = breakdown
        )
    }
}
