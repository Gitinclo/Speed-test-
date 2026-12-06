package com.example.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.PulseNetApplication
import com.example.R
import com.example.domain.model.SpeedTestRecord
import com.example.domain.subscription.AuditVerdict
import com.example.domain.subscription.ProFeature
import com.example.domain.subscription.QuotaDecision
import java.util.Locale

class ScheduledSpeedWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as PulseNetApplication).container
        val now = System.currentTimeMillis()
        if (container.isForegroundTestRunning.get()) {
            container.settingsRepository.recordBackgroundRunStatus(
                timestampMillis = now,
                status = "Skipped (manual test active)"
            )
            return Result.success()
        }

        // Guardrail 2.5: Reconcile any expired TRIALING / GRACE_PERIOD / CANCELED window first
        container.subscriptionRepository.runExpirationSweep(nowMillis = now)

        val settings = container.settingsRepository.getCurrentSettings()
        val entitlement = container.subscriptionRepository.getCurrentEntitlement()

        // Guardrail 6.5: Bounded 72-hour offline entitlement verification window
        if (entitlement.isOfflineGraceExpired(now)) {
            container.subscriptionRepository.recordGuardrailAuditEvent(
                verdict = AuditVerdict.OFFLINE_GRACE_LOCKED,
                eventType = "SCHEDULED_SPEED_CHECK",
                note = "Background run paused: 72h offline verification grace window expired",
                nowMillis = now
            )
            container.settingsRepository.recordBackgroundRunStatus(
                timestampMillis = now,
                status = "Paused (72h offline verification required)"
            )
            return Result.success()
        }

        if (!entitlement.canUse(ProFeature.SCHEDULED_MONITORING, nowMillis = now)) {
            container.settingsRepository.recordBackgroundRunStatus(
                timestampMillis = now,
                status = "Paused (PulseNet Pro required)"
            )
            return Result.success()
        }

        val currentMonthKey = java.text.SimpleDateFormat("yyyy-MM", Locale.US)
            .format(java.util.Date(now))
        val effectiveUsedMb = if (settings.monthlyUsageMonthKey == currentMonthKey) {
            settings.monthlyBackgroundUsedMb
        } else {
            0.0
        }
        if (settings.monthlyBackgroundDataCapMb > 0 &&
            effectiveUsedMb >= settings.monthlyBackgroundDataCapMb.toDouble()
        ) {
            container.subscriptionRepository.recordGuardrailAuditEvent(
                verdict = AuditVerdict.QUOTA_BLOCKED,
                eventType = "MONTHLY_DATA_CAP",
                note = "Monthly background data cap (${settings.monthlyBackgroundDataCapMb} MB) reached",
                nowMillis = now
            )
            container.settingsRepository.recordBackgroundRunStatus(
                timestampMillis = now,
                status = "Paused (monthly ${settings.monthlyBackgroundDataCapMb} MB cap reached)"
            )
            return Result.success()
        }

        val env = container.connectivityMonitor.snapshot()
        if (!env.isConnected) {
            return Result.retry()
        }
        if (settings.wifiOnlyBackground && env.isMetered) {
            container.settingsRepository.recordBackgroundRunStatus(
                timestampMillis = now,
                status = "Deferred (Wi-Fi safeguard)"
            )
            return Result.success()
        }

        val powerSnapshot = container.devicePowerRuntimeInspector.captureSnapshot(
            requireBatteryNotLow = settings.requireBatteryNotLow,
            requireCharging = settings.requireChargingForBackground
        )
        if (!powerSnapshot.decision.allowed) {
            container.settingsRepository.recordBackgroundRunStatus(
                timestampMillis = now,
                status = powerSnapshot.decision.reason
            )
            return Result.success()
        }

        // Guardrail 6.1: Enforce daily UTC scheduled background test cap (96 runs/day)
        when (val dailyQuota = container.guardrailQuotaRepository.tryConsumeDailyBackgroundRun(now)) {
            is QuotaDecision.Blocked -> {
                container.subscriptionRepository.recordGuardrailAuditEvent(
                    verdict = AuditVerdict.QUOTA_BLOCKED,
                    eventType = "DAILY_BG_RUN_CAP",
                    note = dailyQuota.reason,
                    nowMillis = now
                )
                container.settingsRepository.recordBackgroundRunStatus(
                    timestampMillis = now,
                    status = "Paused (daily ${dailyQuota.limit}-run cap reached)"
                )
                return Result.success()
            }
            is QuotaDecision.Allowed -> Unit
        }

        return try {
            val record = container.speedTestEngine.runCompactBackgroundCheck(
                settings = settings,
                connectivityMonitor = container.connectivityMonitor
            )
            container.historyRepository.saveRecord(record)
            container.settingsRepository.recordBackgroundDataUsage(
                bytesTransferred = record.bytesTransferred,
                currentMonthKey = currentMonthKey
            )
            val downStr = String.format(Locale.US, "%.1f", record.downloadMbps)
            val slaThreshold = settings.effectiveSlaThresholdMbps
            val isSlaBreach = record.downloadMbps < slaThreshold
            container.settingsRepository.recordBackgroundRunStatus(
                timestampMillis = record.timestampMillis,
                status = if (isSlaBreach) {
                    "SLA Breach • $downStr Mbps (< ${String.format(Locale.US, "%.0f", slaThreshold)} Mbps)"
                } else {
                    "OK • $downStr Mbps down"
                }
            )
            if (settings.notifyOnSlowSpeed && isSlaBreach) {
                postSlowSpeedNotification(record)
            }
            Result.success()
        } catch (e: Exception) {
            container.settingsRepository.recordBackgroundRunStatus(
                timestampMillis = System.currentTimeMillis(),
                status = "Failed (${e.message ?: "network error"})"
            )
            Result.retry()
        }
    }

    private fun postSlowSpeedNotification(record: SpeedTestRecord) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val channelManager =
            applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = applicationContext.getString(R.string.notif_channel_desc)
        }
        channelManager.createNotificationChannel(channel)

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_HISTORY, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val downStr = String.format(Locale.US, "%.1f", record.downloadMbps)
        val upStr = String.format(Locale.US, "%.1f", record.uploadMbps)
        val pingStr = String.format(Locale.US, "%.0f", record.pingMs)

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(applicationContext.getString(R.string.notif_slow_title))
            .setContentText(
                applicationContext.getString(R.string.notif_slow_body, downStr, upStr, pingStr)
            )
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "pulsenet_monitor_alerts"
        const val NOTIFICATION_ID = 2407
        const val EXTRA_OPEN_HISTORY = "extra_open_history"
    }
}
