package com.example.data.network

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.example.domain.diagnostics.DataSaverStatus
import com.example.domain.diagnostics.DevicePowerRuntimeSnapshot
import com.example.domain.diagnostics.ProtocolBurstPrivacyEvaluator

/**
 * Zero-permission Android system inspector for battery level, charging state, Power Saver,
 * Doze idle state, and ConnectivityManager Data Saver restrictions.
 *
 * Shared by both Diagnostics (live efficiency audit) and WorkManager background workers
 * (adaptive deferral to protect user battery and metered data).
 */
class DevicePowerRuntimeInspector(private val context: Context) {

    fun captureSnapshot(
        requireBatteryNotLow: Boolean = true,
        requireCharging: Boolean = false
    ): DevicePowerRuntimeSnapshot {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

        val stickyBatteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val batteryPercent = resolveBatteryPercent(batteryManager, stickyBatteryIntent)
        val isCharging = resolveIsCharging(batteryManager, stickyBatteryIntent)
        val isPowerSaveMode = runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)
        val isDeviceIdleDoze = runCatching {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && powerManager?.isDeviceIdleMode == true
        }.getOrDefault(false)
        val dataSaverStatus = resolveDataSaverStatus(connectivityManager)

        val decision = ProtocolBurstPrivacyEvaluator.evaluateBackgroundExecution(
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            isPowerSaveMode = isPowerSaveMode,
            isDeviceIdleDoze = isDeviceIdleDoze,
            dataSaverStatus = dataSaverStatus,
            requireBatteryNotLow = requireBatteryNotLow,
            requireCharging = requireCharging
        )

        return DevicePowerRuntimeSnapshot(
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            isPowerSaveMode = isPowerSaveMode,
            isDeviceIdleDoze = isDeviceIdleDoze,
            dataSaverStatus = dataSaverStatus,
            decision = decision
        )
    }

    private fun resolveBatteryPercent(
        batteryManager: BatteryManager?,
        batteryIntent: Intent?
    ): Int {
        val fromProp = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        }.getOrNull()
        if (fromProp != null && fromProp in 1..100) {
            return fromProp
        }
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) {
            ((level.toDouble() / scale.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else {
            100
        }
    }

    private fun resolveIsCharging(
        batteryManager: BatteryManager?,
        batteryIntent: Intent?
    ): Boolean {
        val fromApi = runCatching { batteryManager?.isCharging }.getOrNull()
        if (fromApi == true) return true
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun resolveDataSaverStatus(cm: ConnectivityManager?): DataSaverStatus {
        if (cm == null) return DataSaverStatus.UNKNOWN
        return runCatching {
            when (cm.restrictBackgroundStatus) {
                ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED -> DataSaverStatus.DISABLED
                ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED -> DataSaverStatus.WHITELISTED
                ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED -> DataSaverStatus.ENABLED_RESTRICTED
                else -> DataSaverStatus.UNKNOWN
            }
        }.getOrDefault(DataSaverStatus.UNKNOWN)
    }
}
