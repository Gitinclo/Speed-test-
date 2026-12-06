package com.example.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.PulseNetApplication
import com.example.data.network.BackendEndpoints
import com.example.data.system.MemoryAndStorageOptimizer
import com.example.domain.model.HealthStatus
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkHealthLog
import com.example.domain.model.NetworkTransport
import com.example.domain.model.WifiLinkMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * WorkManager background worker that monitors Wi-Fi connectivity status, captures link telemetry
 * (RSSI, PHY link speed, band, bandwidth estimates, and lightweight HTTP/2 ping latency),
 * evaluates overall network health, and persists records into the local Room database.
 */
class NetworkMonitorWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val container = (applicationContext as PulseNetApplication).container
        return@withContext try {
            val env = container.connectivityMonitor.snapshot()
            val linkMetrics = container.connectivityMonitor.captureWifiLinkMetrics()
            val settings = container.settingsRepository.getCurrentSettings()
            val endpoints = BackendEndpoints.resolve(settings)

            val powerSnapshot = container.devicePowerRuntimeInspector.captureSnapshot(
                requireBatteryNotLow = settings.requireBatteryNotLow,
                requireCharging = false
            )

            // Only perform lightweight zero-byte reachability probe when connected, not conflicting
            // with active manual test, and cleared by adaptive battery / Data Saver guardrails.
            val pingMs = if (
                env.isConnected &&
                !container.isForegroundTestRunning.get() &&
                powerSnapshot.decision.allowed
            ) {
                when (val probe = container.latencyTracker.probeOnce(endpoints.pingUrl)) {
                    is com.example.data.network.PingProbeResult.Success -> probe.rttMs
                    is com.example.data.network.PingProbeResult.Failed -> null
                }
            } else {
                null
            }

            val (status, baseNotes) = evaluateHealth(env, linkMetrics, pingMs)
            val notes = if (!powerSnapshot.decision.allowed) {
                "$baseNotes • ${powerSnapshot.decision.reason}"
            } else {
                baseNotes
            }
            val now = System.currentTimeMillis()

            val logEntry = NetworkHealthLog(
                timestampMillis = now,
                isWifiConnected = env.isConnected && env.transport == NetworkTransport.WIFI,
                transportType = env.transport.name,
                wifiSsid = env.wifiSsid,
                rssiDbm = linkMetrics.rssiDbm,
                linkSpeedMbps = linkMetrics.linkSpeedMbps,
                frequencyMhz = linkMetrics.frequencyMhz,
                downstreamBandwidthKbps = linkMetrics.downstreamBandwidthKbps,
                upstreamBandwidthKbps = linkMetrics.upstreamBandwidthKbps,
                isMetered = env.isMetered,
                isValidated = env.isValidated,
                pingMs = pingMs,
                healthStatus = status,
                notes = notes
            )

            container.networkHealthRepository.logHealth(logEntry)

            // Keep Room storage bounded to the trailing 30 days & <= 500 health rows, and compact WAL + share cache
            val cutoffMillis = now - TimeUnit.DAYS.toMillis(RETENTION_DAYS)
            container.networkHealthRepository.pruneOlderThan(cutoffMillis)
            runCatching {
                MemoryAndStorageOptimizer.pruneShareCache(applicationContext.cacheDir)
                container.memoryAndStorageOptimizer.compactRoomDatabase()
            }

            Result.success()
        } catch (_: Exception) {
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                Result.retry()
            } else {
                Result.failure()
            }
        }
    }

    companion object {
        const val PERIODIC_WORK_NAME = "pulsenet_wifi_health_monitor"
        const val ONE_TIME_WORK_NAME = "pulsenet_wifi_health_check_now"
        const val DEFAULT_INTERVAL_MINUTES = 15L
        const val RETENTION_DAYS = 30L
        const val MAX_RETRY_ATTEMPTS = 3

        internal fun evaluateHealth(
            env: NetworkEnvironment,
            metrics: WifiLinkMetrics,
            pingMs: Double?
        ): Pair<HealthStatus, String> {
            if (!env.isConnected || env.transport == NetworkTransport.OFFLINE) {
                return HealthStatus.OFFLINE to "No active internet connectivity"
            }

            if (env.transport != NetworkTransport.WIFI) {
                val pingLabel = pingMs?.let { String.format(Locale.US, " • %.0f ms", it) }.orEmpty()
                return if (env.isMetered) {
                    HealthStatus.METERED_FALLBACK to "Wi-Fi disconnected; on metered ${env.transport.name}$pingLabel"
                } else {
                    HealthStatus.HEALTHY to "Connected via ${env.transport.name}$pingLabel"
                }
            }

            if (!env.isValidated) {
                return HealthStatus.DEGRADED to "Wi-Fi connected without validated internet access"
            }

            val rssi = metrics.rssiDbm
            val weakSignal = rssi != null && rssi < -75
            val highLatency = pingMs != null && pingMs > 120.0
            val pingFailed = pingMs == null

            val details = buildList {
                rssi?.let { add("${it} dBm") }
                metrics.linkSpeedMbps?.let { add("${it} Mbps PHY") }
                metrics.frequencyMhz?.let { freq ->
                    val band = when {
                        freq >= 5925 -> "6 GHz"
                        freq >= 4900 -> "5 GHz"
                        else -> "2.4 GHz"
                    }
                    add(band)
                }
                pingMs?.let { add(String.format(Locale.US, "%.0f ms ping", it)) }
            }.joinToString(" • ")

            return when {
                weakSignal && highLatency -> HealthStatus.DEGRADED to "Weak Wi-Fi signal & high latency ($details)"
                weakSignal -> HealthStatus.DEGRADED to "Weak Wi-Fi signal ($details)"
                highLatency -> HealthStatus.DEGRADED to "Elevated Wi-Fi latency ($details)"
                pingFailed -> HealthStatus.DEGRADED to "Wi-Fi link up; edge ping unreachable${if (details.isNotEmpty()) " ($details)" else ""}"
                else -> HealthStatus.HEALTHY to if (details.isNotEmpty()) {
                    "Wi-Fi healthy ($details)"
                } else {
                    "Wi-Fi connected and validated"
                }
            }
        }

        fun schedulePeriodic(
            context: Context,
            intervalMinutes: Long = DEFAULT_INTERVAL_MINUTES
        ) {
            val safeInterval = intervalMinutes.coerceAtLeast(DEFAULT_INTERVAL_MINUTES)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                .build()

            val request = PeriodicWorkRequestBuilder<NetworkMonitorWorker>(
                safeInterval,
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun runOneTimeNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<NetworkMonitorWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
        }
    }
}
