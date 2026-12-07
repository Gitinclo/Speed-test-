package com.example.data.cloud

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.cloud.CloudSyncPreferences
import com.example.domain.cloud.IndiaTaxProfile
import com.example.domain.subscription.QuotaDecision
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

val Context.pulseNetCloudSyncDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pulsenet_cloud_sync"
)

/**
 * Persists PulseNet cloud control-plane configuration, monotonic sync watermarks,
 * cumulative control-plane egress counters, daily client-side sync rate limits, and
 * selected Indian cloud billing tax profile.
 */
class CloudSyncPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    private val dailySyncCallLimit: Int = CloudSyncPreferences.DEFAULT_DAILY_SYNC_LIMIT
) {

    private object Keys {
        val CLOUD_SYNC_ENABLED = booleanPreferencesKey("cloud_sync_enabled")
        val CONTROL_PLANE_URL = stringPreferencesKey("cloud_control_plane_url")
        val INDIA_TAX_PROFILE = stringPreferencesKey("cloud_india_tax_profile")
        val INTRA_STATE_GST = booleanPreferencesKey("cloud_intra_state_gst")
        val EST_MONTHLY_GB = intPreferencesKey("cloud_est_monthly_speedtest_gb")
        val LAST_SYNC_MILLIS = longPreferencesKey("cloud_last_sync_millis")
        val WATERMARK_MILLIS = longPreferencesKey("cloud_watermark_millis")
        val TOTAL_RECORDS_SYNCED = intPreferencesKey("cloud_total_records_synced")
        val BYTES_SENT = longPreferencesKey("cloud_bytes_sent")
        val BYTES_RECEIVED = longPreferencesKey("cloud_bytes_received")
        val DAILY_UTC_DATE = stringPreferencesKey("cloud_daily_utc_date")
        val DAILY_CALLS_USED = intPreferencesKey("cloud_daily_calls_used")
        val LAST_VERIFICATION_SUMMARY = stringPreferencesKey("cloud_last_verify_summary")
        val LAST_SERVER_REGION = stringPreferencesKey("cloud_last_server_region")
        val PAYLOAD_ENCRYPTION_ENABLED = booleanPreferencesKey("cloud_payload_encryption_enabled")
    }

    fun observePreferences(
        nowMillisProvider: () -> Long = { System.currentTimeMillis() }
    ): Flow<CloudSyncPreferences> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> prefs.toModel(nowMillisProvider()) }

    suspend fun getPreferences(nowMillis: Long = System.currentTimeMillis()): CloudSyncPreferences =
        dataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .first()
            .toModel(nowMillis)

    suspend fun setCloudSyncEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.CLOUD_SYNC_ENABLED] = enabled }
    }

    suspend fun setControlPlaneBaseUrl(normalizedUrl: String) {
        dataStore.edit { prefs -> prefs[Keys.CONTROL_PLANE_URL] = normalizedUrl.trim() }
    }

    suspend fun setPayloadEncryptionEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.PAYLOAD_ENCRYPTION_ENABLED] = enabled }
    }

    suspend fun setIndiaTaxProfile(profile: IndiaTaxProfile) {
        dataStore.edit { prefs -> prefs[Keys.INDIA_TAX_PROFILE] = profile.name }
    }

    suspend fun setIntraStateGst(intraState: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.INTRA_STATE_GST] = intraState }
    }

    suspend fun setEstimatedMonthlySpeedTestGb(gb: Int) {
        dataStore.edit { prefs -> prefs[Keys.EST_MONTHLY_GB] = gb.coerceIn(10, 10_000) }
    }

    suspend fun tryConsumeDailySyncCall(nowMillis: Long = System.currentTimeMillis()): QuotaDecision {
        val today = utcDateKey(nowMillis)
        var decision: QuotaDecision = QuotaDecision.Allowed(0, dailySyncCallLimit)
        dataStore.edit { prefs ->
            val current = if (prefs[Keys.DAILY_UTC_DATE] == today) {
                prefs[Keys.DAILY_CALLS_USED] ?: 0
            } else {
                0
            }
            if (current >= dailySyncCallLimit) {
                decision = QuotaDecision.Blocked(
                    reason = "Daily cloud control-plane quota reached ($current/$dailySyncCallLimit UTC calls).",
                    usedCount = current,
                    limit = dailySyncCallLimit
                )
            } else {
                val next = current + 1
                prefs[Keys.DAILY_UTC_DATE] = today
                prefs[Keys.DAILY_CALLS_USED] = next
                decision = QuotaDecision.Allowed(usedCount = next, limit = dailySyncCallLimit)
            }
        }
        return decision
    }

    suspend fun recordSyncSuccess(
        acceptedCount: Int,
        newWatermarkMillis: Long,
        bytesSent: Long,
        bytesReceived: Long,
        serverRegion: String,
        syncedAtMillis: Long = System.currentTimeMillis()
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_SYNC_MILLIS] = syncedAtMillis
            val prevWatermark = prefs[Keys.WATERMARK_MILLIS] ?: 0L
            prefs[Keys.WATERMARK_MILLIS] = maxOf(prevWatermark, newWatermarkMillis)
            prefs[Keys.TOTAL_RECORDS_SYNCED] = (prefs[Keys.TOTAL_RECORDS_SYNCED] ?: 0) + acceptedCount.coerceAtLeast(0)
            prefs[Keys.BYTES_SENT] = (prefs[Keys.BYTES_SENT] ?: 0L) + bytesSent.coerceAtLeast(0L)
            prefs[Keys.BYTES_RECEIVED] = (prefs[Keys.BYTES_RECEIVED] ?: 0L) + bytesReceived.coerceAtLeast(0L)
            if (serverRegion.isNotBlank()) {
                prefs[Keys.LAST_SERVER_REGION] = serverRegion
            }
        }
    }

    suspend fun recordVerificationOutcome(
        summary: String,
        bytesSent: Long,
        bytesReceived: Long,
        serverRegion: String
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_VERIFICATION_SUMMARY] = summary
            prefs[Keys.BYTES_SENT] = (prefs[Keys.BYTES_SENT] ?: 0L) + bytesSent.coerceAtLeast(0L)
            prefs[Keys.BYTES_RECEIVED] = (prefs[Keys.BYTES_RECEIVED] ?: 0L) + bytesReceived.coerceAtLeast(0L)
            if (serverRegion.isNotBlank()) {
                prefs[Keys.LAST_SERVER_REGION] = serverRegion
            }
        }
    }

    suspend fun resetSyncStateAfterDeletion() {
        dataStore.edit { prefs ->
            prefs[Keys.CLOUD_SYNC_ENABLED] = false
            prefs[Keys.LAST_SYNC_MILLIS] = 0L
            prefs[Keys.WATERMARK_MILLIS] = 0L
            prefs[Keys.TOTAL_RECORDS_SYNCED] = 0
            prefs[Keys.LAST_VERIFICATION_SUMMARY] = "Cloud data deleted"
        }
    }

    private fun Preferences.toModel(nowMillis: Long): CloudSyncPreferences {
        val today = utcDateKey(nowMillis)
        val dailyUsed = if (this[Keys.DAILY_UTC_DATE] == today) {
            this[Keys.DAILY_CALLS_USED] ?: 0
        } else {
            0
        }
        return CloudSyncPreferences(
            cloudSyncEnabled = this[Keys.CLOUD_SYNC_ENABLED] ?: false,
            controlPlaneBaseUrl = this[Keys.CONTROL_PLANE_URL].orEmpty(),
            selectedTaxProfile = IndiaTaxProfile.fromNameOrDefault(this[Keys.INDIA_TAX_PROFILE]),
            intraStateGst = this[Keys.INTRA_STATE_GST] ?: true,
            estimatedMonthlySpeedTestGb = (this[Keys.EST_MONTHLY_GB] ?: 500).coerceIn(10, 10_000),
            lastSyncMillis = this[Keys.LAST_SYNC_MILLIS] ?: 0L,
            lastSyncedRecordWatermarkMillis = this[Keys.WATERMARK_MILLIS] ?: 0L,
            totalRecordsSynced = this[Keys.TOTAL_RECORDS_SYNCED] ?: 0,
            controlPlaneBytesSent = this[Keys.BYTES_SENT] ?: 0L,
            controlPlaneBytesReceived = this[Keys.BYTES_RECEIVED] ?: 0L,
            dailySyncCallsUsed = dailyUsed,
            dailySyncCallsLimit = dailySyncCallLimit,
            lastVerificationSummary = this[Keys.LAST_VERIFICATION_SUMMARY] ?: "Not verified yet",
            lastServerRegion = this[Keys.LAST_SERVER_REGION] ?: CloudSyncPreferences.DEFAULT_GCP_REGION,
            payloadEncryptionEnabled = this[Keys.PAYLOAD_ENCRYPTION_ENABLED] ?: true
        )
    }

    private fun utcDateKey(nowMillis: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(nowMillis))
    }
}
