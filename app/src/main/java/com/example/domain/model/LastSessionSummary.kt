package com.example.domain.model

import java.util.Locale

data class NetworkUptimeSnapshot(
    val uptimePercent: Double? = null,
    val healthyChecksCount: Int = 0,
    val onlineChecksCount: Int = 0,
    val totalChecksCount: Int = 0,
    val consecutiveOnlineChecks: Int = 0,
    val continuousUptimeMillis: Long = 0L,
    val latestHealthStatus: HealthStatus? = null,
    val latestCheckTimestampMillis: Long? = null,
    val recentTimelineStatuses: List<HealthStatus> = emptyList()
)

data class LastSessionSummary(
    val latestRecord: SpeedTestRecord? = null,
    val uptime: NetworkUptimeSnapshot = NetworkUptimeSnapshot()
) {
    val hasAnyData: Boolean
        get() = latestRecord != null || uptime.totalChecksCount > 0
}

object LastSessionSummaryCalculator {

    private const val MAX_TIMELINE_SEGMENTS = 16

    fun compute(
        latestRecord: SpeedTestRecord?,
        healthLogs: List<NetworkHealthLog>
    ): LastSessionSummary {
        if (healthLogs.isEmpty()) {
            return LastSessionSummary(
                latestRecord = latestRecord,
                uptime = NetworkUptimeSnapshot()
            )
        }

        val sortedDesc = healthLogs.sortedByDescending { it.timestampMillis }
        val totalChecks = sortedDesc.size
        val onlineChecks = sortedDesc.count { it.healthStatus != HealthStatus.OFFLINE }
        val healthyChecks = sortedDesc.count { it.healthStatus == HealthStatus.HEALTHY }
        val uptimePercent = (onlineChecks.toDouble() / totalChecks.toDouble()) * 100.0

        var streakCount = 0
        var oldestOnlineInStreakMillis: Long? = null
        val newestTimestampMillis = sortedDesc.first().timestampMillis
        for (log in sortedDesc) {
            if (log.healthStatus == HealthStatus.OFFLINE) break
            streakCount += 1
            oldestOnlineInStreakMillis = log.timestampMillis
        }

        val continuousUptimeMillis = if (streakCount >= 2 && oldestOnlineInStreakMillis != null) {
            (newestTimestampMillis - oldestOnlineInStreakMillis).coerceAtLeast(0L)
        } else {
            0L
        }

        val timeline = sortedDesc
            .take(MAX_TIMELINE_SEGMENTS)
            .reversed()
            .map { it.healthStatus }

        return LastSessionSummary(
            latestRecord = latestRecord,
            uptime = NetworkUptimeSnapshot(
                uptimePercent = uptimePercent,
                healthyChecksCount = healthyChecks,
                onlineChecksCount = onlineChecks,
                totalChecksCount = totalChecks,
                consecutiveOnlineChecks = streakCount,
                continuousUptimeMillis = continuousUptimeMillis,
                latestHealthStatus = sortedDesc.first().healthStatus,
                latestCheckTimestampMillis = newestTimestampMillis,
                recentTimelineStatuses = timeline
            )
        )
    }

    fun formatDurationCompact(durationMillis: Long): String {
        if (durationMillis <= 0L) return "0m"
        val totalMinutes = durationMillis / 60_000L
        if (totalMinutes < 1L) {
            val seconds = (durationMillis / 1_000L).coerceAtLeast(1L)
            return "${seconds}s"
        }
        val days = totalMinutes / (60L * 24L)
        val hours = (totalMinutes % (60L * 24L)) / 60L
        val minutes = totalMinutes % 60L
        return when {
            days > 0L -> String.format(Locale.US, "%dd %dh", days, hours)
            hours > 0L -> String.format(Locale.US, "%dh %dm", hours, minutes)
            else -> String.format(Locale.US, "%dm", minutes)
        }
    }
}
