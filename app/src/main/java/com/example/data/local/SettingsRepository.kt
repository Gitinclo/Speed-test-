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
        val HTTP_PROTOCOL_PREFERENCE = stringPreferencesKey("http_protocol_preference")
        val SINGLE_STREAM_COMPARISON_ENABLED = booleanPreferencesKey("single_stream_comparison_enabled")
        val MONITOR_INTERVAL_HOURS = intPreferencesKey("monitor_interval_hours")
        val WIFI_ONLY_BACKGROUND = booleanPreferencesKey("wifi_only_background")
        val NOTIFY_ON_SLOW_SPEED = booleanPreferencesKey("notify_on_slow_speed")
        val SLOW_SPEED_THRESHOLD_MBPS = doublePreferencesKey("slow_speed_threshold_mbps")
        val LAST_BG_RUN_MILLIS = longPreferencesKey("last_bg_run_millis")
        val LAST_BG_STATUS = stringPreferencesKey("last_bg_status")
    }

    val settingsFlow: Flow<UserSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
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
                httpProtocolPreference = prefs[Keys.HTTP_PROTOCOL_PREFERENCE]?.let {
                    runCatching { HttpProtocolPreference.valueOf(it) }.getOrNull()
                } ?: HttpProtocolPreference.AUTO_HTTP2,
                singleStreamComparisonEnabled = prefs[Keys.SINGLE_STREAM_COMPARISON_ENABLED] ?: false,
                monitorIntervalHours = prefs[Keys.MONITOR_INTERVAL_HOURS] ?: 0,
                wifiOnlyBackground = prefs[Keys.WIFI_ONLY_BACKGROUND] ?: true,
                notifyOnSlowSpeed = prefs[Keys.NOTIFY_ON_SLOW_SPEED] ?: false,
                slowSpeedThresholdMbps = prefs[Keys.SLOW_SPEED_THRESHOLD_MBPS] ?: 25.0,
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
        dataStore.edit { it[Keys.MONITOR_INTERVAL_HOURS] = hours }
    }

    suspend fun setWifiOnlyBackground(wifiOnly: Boolean) {
        dataStore.edit { it[Keys.WIFI_ONLY_BACKGROUND] = wifiOnly }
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
