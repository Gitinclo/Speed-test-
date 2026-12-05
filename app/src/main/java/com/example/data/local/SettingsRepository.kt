package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.BackendMode
import com.example.domain.model.HardwareTuningProfile
import com.example.domain.model.HttpProtocolPreference
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

val Context.pulseNetDataStore: DataStore<Preferences> by preferencesDataStore(name = "pulsenet_settings")

class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    private object Keys {
        val SPEED_UNIT = stringPreferencesKey("speed_unit")
        val BACKEND_MODE = stringPreferencesKey("backend_mode")
        val CUSTOM_BASE_URL = stringPreferencesKey("custom_base_url")
        val SERVER_REGION = stringPreferencesKey("server_region")
        val TEST_MODE = stringPreferencesKey("test_mode")
        val PARALLEL_STREAMS = intPreferencesKey("parallel_streams")
        val TEST_DURATION_SECONDS = intPreferencesKey("test_duration_seconds")
        val DATA_CAP_MB = intPreferencesKey("data_cap_mb")
        val SAVE_HISTORY_ENABLED = booleanPreferencesKey("save_history_enabled")
        val REDACT_SENSITIVE_EXPORTS = booleanPreferencesKey("redact_sensitive_exports")
        val HARDWARE_TUNING_PROFILE = stringPreferencesKey("hardware_tuning_profile")
        val HTTP_PROTOCOL_PREFERENCE = stringPreferencesKey("http_protocol_preference")
        val SINGLE_STREAM_COMPARISON_ENABLED = booleanPreferencesKey("single_stream_comparison_enabled")
        val MONITOR_INTERVAL_HOURS = intPreferencesKey("monitor_interval_hours")
        val MONITOR_INTERVAL_MINUTES = intPreferencesKey("monitor_interval_minutes")
        val WIFI_ONLY_BACKGROUND = booleanPreferencesKey("wifi_only_background")
        val REQUIRE_BATTERY_NOT_LOW = booleanPreferencesKey("require_battery_not_low")
        val REQUIRE_CHARGING_BG = booleanPreferencesKey("require_charging_bg")
        val MONTHLY_BG_DATA_CAP_MB = intPreferencesKey("monthly_bg_data_cap_mb")
        val MONTHLY_BG_USED_MB = doublePreferencesKey("monthly_bg_used_mb")
        val MONTHLY_USAGE_MONTH_KEY = stringPreferencesKey("monthly_usage_month_key")
        val NOTIFY_ON_SLOW_SPEED = booleanPreferencesKey("notify_on_slow_speed")
        val SLOW_SPEED_THRESHOLD_MBPS = doublePreferencesKey("slow_speed_threshold_mbps")
        val ISP_PROMISED_DOWNLOAD_MBPS = doublePreferencesKey("isp_promised_download_mbps")
        val SLA_ALERT_THRESHOLD_PERCENT = intPreferencesKey("sla_alert_threshold_percent")
        val LAST_BG_RUN_MILLIS = longPreferencesKey("last_bg_run_millis")
        val LAST_BG_STATUS = stringPreferencesKey("last_bg_status")
    }

    val settingsFlow: Flow<UserSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            val storedHours = prefs[Keys.MONITOR_INTERVAL_HOURS] ?: 0
            val storedMinutes = prefs[Keys.MONITOR_INTERVAL_MINUTES] ?: (storedHours * 60)
            UserSettings(
                speedUnit = prefs[Keys.SPEED_UNIT]?.let {
                    runCatching { SpeedUnit.valueOf(it) }.getOrNull()
                } ?: SpeedUnit.MBPS,
                backendMode = prefs[Keys.BACKEND_MODE]?.let {
                    runCatching { BackendMode.valueOf(it) }.getOrNull()
                } ?: BackendMode.CLOUDFLARE,
                customBaseUrl = prefs[Keys.CUSTOM_BASE_URL] ?: "",
                serverRegion = prefs[Keys.SERVER_REGION]?.let {
                    runCatching { ServerRegion.valueOf(it) }.getOrNull()
                } ?: ServerRegion.AUTO,
                testMode = prefs[Keys.TEST_MODE]?.let {
                    runCatching { TestMode.valueOf(it) }.getOrNull()
                } ?: TestMode.QUICK,
                parallelStreams = (prefs[Keys.PARALLEL_STREAMS] ?: 6).coerceIn(4, 8),
                testDurationSeconds = (prefs[Keys.TEST_DURATION_SECONDS] ?: 12).coerceIn(10, 15),
                dataCapMb = (prefs[Keys.DATA_CAP_MB] ?: 0).coerceAtLeast(0),
                saveHistoryEnabled = prefs[Keys.SAVE_HISTORY_ENABLED] ?: true,
                redactSensitiveExports = prefs[Keys.REDACT_SENSITIVE_EXPORTS] ?: true,
                hardwareTuningProfile = prefs[Keys.HARDWARE_TUNING_PROFILE]?.let {
                    runCatching { HardwareTuningProfile.valueOf(it) }.getOrNull()
                } ?: HardwareTuningProfile.BALANCED,
                httpProtocolPreference = prefs[Keys.HTTP_PROTOCOL_PREFERENCE]?.let {
                    runCatching { HttpProtocolPreference.valueOf(it) }.getOrNull()
                } ?: HttpProtocolPreference.AUTO_HTTP2,
                singleStreamComparisonEnabled = prefs[Keys.SINGLE_STREAM_COMPARISON_ENABLED] ?: false,
                monitorIntervalHours = storedHours,
                monitorIntervalMinutes = storedMinutes,
                wifiOnlyBackground = prefs[Keys.WIFI_ONLY_BACKGROUND] ?: true,
                requireBatteryNotLow = prefs[Keys.REQUIRE_BATTERY_NOT_LOW] ?: true,
                requireChargingForBackground = prefs[Keys.REQUIRE_CHARGING_BG] ?: false,
                monthlyBackgroundDataCapMb = (prefs[Keys.MONTHLY_BG_DATA_CAP_MB] ?: 500).coerceAtLeast(0),
                monthlyBackgroundUsedMb = (prefs[Keys.MONTHLY_BG_USED_MB] ?: 0.0).coerceAtLeast(0.0),
                monthlyUsageMonthKey = prefs[Keys.MONTHLY_USAGE_MONTH_KEY] ?: "",
                notifyOnSlowSpeed = prefs[Keys.NOTIFY_ON_SLOW_SPEED] ?: false,
                slowSpeedThresholdMbps = prefs[Keys.SLOW_SPEED_THRESHOLD_MBPS] ?: 25.0,
                ispPromisedDownloadMbps = (prefs[Keys.ISP_PROMISED_DOWNLOAD_MBPS] ?: 100.0).coerceAtLeast(5.0),
                slaAlertThresholdPercent = (prefs[Keys.SLA_ALERT_THRESHOLD_PERCENT] ?: 70).coerceIn(10, 100),
                lastBackgroundRunMillis = prefs[Keys.LAST_BG_RUN_MILLIS] ?: 0L,
                lastBackgroundStatus = prefs[Keys.LAST_BG_STATUS] ?: "Not scheduled"
            )
        }

    suspend fun getCurrentSettings(): UserSettings = settingsFlow.first()

    suspend fun setSpeedUnit(unit: SpeedUnit) {
        dataStore.edit { it[Keys.SPEED_UNIT] = unit.name }
    }

    suspend fun toggleSpeedUnit() {
        dataStore.edit { prefs ->
            val current = prefs[Keys.SPEED_UNIT]?.let {
                runCatching { SpeedUnit.valueOf(it) }.getOrNull()
            } ?: SpeedUnit.MBPS
            val next = when (current) {
                SpeedUnit.MBPS -> SpeedUnit.MB_PER_SEC
                SpeedUnit.MB_PER_SEC -> SpeedUnit.GBPS
                SpeedUnit.GBPS -> SpeedUnit.MBPS
            }
            prefs[Keys.SPEED_UNIT] = next.name
        }
    }

    suspend fun setBackendMode(mode: BackendMode) {
        dataStore.edit { it[Keys.BACKEND_MODE] = mode.name }
    }

    suspend fun setCustomBaseUrl(url: String) {
        dataStore.edit { it[Keys.CUSTOM_BASE_URL] = url.trim() }
    }

    suspend fun setServerRegion(region: ServerRegion) {
        dataStore.edit { it[Keys.SERVER_REGION] = region.name }
    }

    suspend fun setTestMode(mode: TestMode) {
        dataStore.edit {
            it[Keys.TEST_MODE] = mode.name
            it[Keys.PARALLEL_STREAMS] = mode.parallelStreams
            it[Keys.TEST_DURATION_SECONDS] = mode.durationSeconds
        }
    }

    suspend fun setDataCapMb(capMb: Int) {
        dataStore.edit { it[Keys.DATA_CAP_MB] = capMb.coerceAtLeast(0) }
    }

    suspend fun setSaveHistoryEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SAVE_HISTORY_ENABLED] = enabled }
    }

    suspend fun setRedactSensitiveExports(enabled: Boolean) {
        dataStore.edit { it[Keys.REDACT_SENSITIVE_EXPORTS] = enabled }
    }

    suspend fun setHardwareTuningProfile(profile: HardwareTuningProfile) {
        dataStore.edit {
            it[Keys.HARDWARE_TUNING_PROFILE] = profile.name
            it[Keys.PARALLEL_STREAMS] = profile.recommendedStreams.coerceIn(4, 8)
        }
    }

    suspend fun setHttpProtocolPreference(preference: HttpProtocolPreference) {
        dataStore.edit { it[Keys.HTTP_PROTOCOL_PREFERENCE] = preference.name }
    }

    suspend fun setSingleStreamComparisonEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SINGLE_STREAM_COMPARISON_ENABLED] = enabled }
    }

    suspend fun updateTestProfile(
        region: ServerRegion,
        mode: TestMode,
        dataCapMb: Int? = null,
        saveHistoryEnabled: Boolean? = null,
        httpProtocolPreference: HttpProtocolPreference? = null,
        singleStreamComparisonEnabled: Boolean? = null
    ) {
        dataStore.edit {
            it[Keys.SERVER_REGION] = region.name
            it[Keys.TEST_MODE] = mode.name
            it[Keys.PARALLEL_STREAMS] = mode.parallelStreams
            it[Keys.TEST_DURATION_SECONDS] = mode.durationSeconds
            if (dataCapMb != null) {
                it[Keys.DATA_CAP_MB] = dataCapMb.coerceAtLeast(0)
            }
            if (saveHistoryEnabled != null) {
                it[Keys.SAVE_HISTORY_ENABLED] = saveHistoryEnabled
            }
            if (httpProtocolPreference != null) {
                it[Keys.HTTP_PROTOCOL_PREFERENCE] = httpProtocolPreference.name
            }
            if (singleStreamComparisonEnabled != null) {
                it[Keys.SINGLE_STREAM_COMPARISON_ENABLED] = singleStreamComparisonEnabled
            }
        }
    }

    suspend fun setParallelStreams(streams: Int) {
        dataStore.edit { it[Keys.PARALLEL_STREAMS] = streams.coerceIn(4, 8) }
    }

    suspend fun setTestDurationSeconds(seconds: Int) {
        dataStore.edit { it[Keys.TEST_DURATION_SECONDS] = seconds.coerceIn(10, 15) }
    }

    suspend fun setMonitorIntervalHours(hours: Int) {
        dataStore.edit {
            it[Keys.MONITOR_INTERVAL_HOURS] = hours
            it[Keys.MONITOR_INTERVAL_MINUTES] = (hours * 60).coerceAtLeast(0)
        }
    }

    suspend fun setMonitorIntervalMinutes(minutes: Int) {
        val safeMinutes = minutes.coerceAtLeast(0)
        dataStore.edit {
            it[Keys.MONITOR_INTERVAL_MINUTES] = safeMinutes
            it[Keys.MONITOR_INTERVAL_HOURS] = if (safeMinutes >= 60) safeMinutes / 60 else 0
        }
    }

    suspend fun setWifiOnlyBackground(wifiOnly: Boolean) {
        dataStore.edit { it[Keys.WIFI_ONLY_BACKGROUND] = wifiOnly }
    }

    suspend fun setRequireBatteryNotLow(required: Boolean) {
        dataStore.edit { it[Keys.REQUIRE_BATTERY_NOT_LOW] = required }
    }

    suspend fun setRequireChargingForBackground(required: Boolean) {
        dataStore.edit { it[Keys.REQUIRE_CHARGING_BG] = required }
    }

    suspend fun setMonthlyBackgroundDataCapMb(capMb: Int) {
        dataStore.edit { it[Keys.MONTHLY_BG_DATA_CAP_MB] = capMb.coerceAtLeast(0) }
    }

    suspend fun recordBackgroundDataUsage(bytesTransferred: Long, currentMonthKey: String) {
        val addedMb = (bytesTransferred.coerceAtLeast(0L) / 1_000_000.0)
        dataStore.edit { prefs ->
            val existingMonth = prefs[Keys.MONTHLY_USAGE_MONTH_KEY] ?: ""
            val currentUsed = if (existingMonth == currentMonthKey) {
                prefs[Keys.MONTHLY_BG_USED_MB] ?: 0.0
            } else {
                0.0
            }
            prefs[Keys.MONTHLY_USAGE_MONTH_KEY] = currentMonthKey
            prefs[Keys.MONTHLY_BG_USED_MB] = currentUsed + addedMb
        }
    }

    suspend fun setIspPromisedDownloadMbps(mbps: Double) {
        dataStore.edit { it[Keys.ISP_PROMISED_DOWNLOAD_MBPS] = mbps.coerceIn(5.0, 10_000.0) }
    }

    suspend fun setSlaAlertThresholdPercent(percent: Int) {
        dataStore.edit { it[Keys.SLA_ALERT_THRESHOLD_PERCENT] = percent.coerceIn(10, 100) }
    }

    suspend fun setNotifyOnSlowSpeed(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFY_ON_SLOW_SPEED] = enabled }
    }

    suspend fun recordBackgroundRunStatus(timestampMillis: Long, status: String) {
        dataStore.edit {
            it[Keys.LAST_BG_RUN_MILLIS] = timestampMillis
            it[Keys.LAST_BG_STATUS] = status
        }
    }
}
