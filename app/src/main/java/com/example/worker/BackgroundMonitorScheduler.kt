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
        updateScheduleMinutes(
            intervalMinutes = intervalHours * 60,
            wifiOnlySafeguard = wifiOnlySafeguard,
            requireBatteryNotLow = true,
            requireCharging = false
        )
    }

    fun updateScheduleMinutes(
        intervalMinutes: Int,
        wifiOnlySafeguard: Boolean,
        requireBatteryNotLow: Boolean = true,
        requireCharging: Boolean = false
    ) {
        val workManager = WorkManager.getInstance(context)
        if (intervalMinutes <= 0) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }

        val safeMinutes = intervalMinutes.coerceAtLeast(15).toLong()
        val networkType = if (wifiOnlySafeguard) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresBatteryNotLow(requireBatteryNotLow)
            .setRequiresCharging(requireCharging)
            .build()

        val request = PeriodicWorkRequestBuilder<ScheduledSpeedWorker>(
            safeMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    /**
     * Immediately cancels scheduled Pro speed monitoring (invoked automatically on REVOKED/EXPIRED/PAUSED).
     */
    fun cancelScheduledSpeedMonitor() {
        runCatching {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }

    fun ensureExpirationSweeperScheduled() {
        runCatching {
            SubscriptionExpirationWorker.schedulePeriodic(context)
        }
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
