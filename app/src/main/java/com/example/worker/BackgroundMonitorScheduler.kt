package com.example.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class BackgroundMonitorScheduler(private val context: Context) {

    fun updateSchedule(intervalHours: Int, wifiOnlySafeguard: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (intervalHours <= 0) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }

        val networkType = if (wifiOnlySafeguard) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        val request = PeriodicWorkRequestBuilder<ScheduledSpeedWorker>(
            intervalHours.toLong(),
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun ensureWifiHealthMonitorScheduled(
        intervalMinutes: Long = NetworkMonitorWorker.DEFAULT_INTERVAL_MINUTES
    ) {
        NetworkMonitorWorker.schedulePeriodic(context, intervalMinutes)
    }

    fun runWifiHealthCheckNow() {
        NetworkMonitorWorker.runOneTimeNow(context)
    }

    fun cancelWifiHealthMonitor() {
        NetworkMonitorWorker.cancel(context)
    }

    companion object {
        const val WORK_NAME = "pulsenet_scheduled_monitor"
    }
}
