package com.example.data.subscription

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.subscription.GuardrailHealthSnapshot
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

val Context.pulseNetGuardrailQuotaDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pulsenet_guardrail_quotas"
)

/**
 * Persists and enforces on-device resource guardrails:
 * - Daily UTC background speed test cap (default: 96 runs/day)
 * - Rolling 60-minute heavy report export rate limit (default: 10 PDF/CSV exports/hour)
 * - Expiration Sweeper last-run telemetry
 */
class GuardrailQuotaRepository(
    private val dataStore: DataStore<Preferences>,
    private val dailyBackgroundRunCap: Int = GuardrailHealthSnapshot.DEFAULT_DAILY_BACKGROUND_RUN_CAP,
    private val hourlyExportLimit: Int = GuardrailHealthSnapshot.DEFAULT_HOURLY_EXPORT_LIMIT
) {

    private object Keys {
        val DAILY_RUN_DATE_KEY = stringPreferencesKey("guard_daily_run_utc_date")
        val DAILY_RUN_COUNT = intPreferencesKey("guard_daily_run_count")
        val EXPORT_TIMESTAMPS_CSV = stringPreferencesKey("guard_export_timestamps_csv")
        val LAST_SWEEPER_MILLIS = longPreferencesKey("guard_last_sweeper_millis")
        val LAST_SWEEPER_RESULT = stringPreferencesKey("guard_last_sweeper_result")
    }

    fun observeSnapshot(
        nowMillisProvider: () -> Long = { System.currentTimeMillis() },
        signingKeyFingerprint: String = ""
    ): Flow<GuardrailHealthSnapshot> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> prefs.toSnapshot(nowMillisProvider(), signingKeyFingerprint) }

    suspend fun getSnapshot(
        nowMillis: Long = System.currentTimeMillis(),
        signingKeyFingerprint: String = ""
    ): GuardrailHealthSnapshot =
        dataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .first()
            .toSnapshot(nowMillis, signingKeyFingerprint)

    /**
     * Atomically checks and consumes one slot from the daily UTC background test quota.
     */
    suspend fun tryConsumeDailyBackgroundRun(nowMillis: Long = System.currentTimeMillis()): QuotaDecision {
        val todayKey = utcDateKey(nowMillis)
        var decision: QuotaDecision = QuotaDecision.Allowed(0, dailyBackgroundRunCap)
        dataStore.edit { prefs ->
            val storedDay = prefs[Keys.DAILY_RUN_DATE_KEY]
            val currentCount = if (storedDay == todayKey) (prefs[Keys.DAILY_RUN_COUNT] ?: 0) else 0
            if (currentCount >= dailyBackgroundRunCap) {
                decision = QuotaDecision.Blocked(
                    reason = "Daily background test cap reached ($currentCount/$dailyBackgroundRunCap UTC runs).",
                    usedCount = currentCount,
                    limit = dailyBackgroundRunCap
                )
            } else {
                val updated = currentCount + 1
                prefs[Keys.DAILY_RUN_DATE_KEY] = todayKey
                prefs[Keys.DAILY_RUN_COUNT] = updated
                decision = QuotaDecision.Allowed(usedCount = updated, limit = dailyBackgroundRunCap)
            }
        }
        return decision
    }

    /**
     * Atomically checks and consumes one slot from the rolling 60-minute export rate limiter
     * protecting CPU and cache storage from runaway PDF/CSV exports.
     */
    suspend fun tryConsumeExportQuota(nowMillis: Long = System.currentTimeMillis()): QuotaDecision {
        var decision: QuotaDecision = QuotaDecision.Allowed(0, hourlyExportLimit)
        dataStore.edit { prefs ->
            val cutoff = nowMillis - GuardrailHealthSnapshot.EXPORT_WINDOW_MILLIS
            val activeTimestamps = parseTimestamps(prefs[Keys.EXPORT_TIMESTAMPS_CSV])
                .filter { it in (cutoff + 1)..nowMillis }
                .sorted()

            if (activeTimestamps.size >= hourlyExportLimit) {
                val oldest = activeTimestamps.first()
                val retrySec = (((oldest + GuardrailHealthSnapshot.EXPORT_WINDOW_MILLIS) - nowMillis) / 1000L)
                    .coerceAtLeast(1L)
                    .toInt()
                decision = QuotaDecision.Blocked(
                    reason = "Export rate limit reached (${activeTimestamps.size}/$hourlyExportLimit per hour). Retry in ${retrySec}s.",
                    usedCount = activeTimestamps.size,
                    limit = hourlyExportLimit,
                    retryAfterSeconds = retrySec
                )
                prefs[Keys.EXPORT_TIMESTAMPS_CSV] = activeTimestamps.joinToString(",")
            } else {
                val updated = activeTimestamps + nowMillis
                prefs[Keys.EXPORT_TIMESTAMPS_CSV] = updated.joinToString(",")
                decision = QuotaDecision.Allowed(usedCount = updated.size, limit = hourlyExportLimit)
            }
        }
        return decision
    }

    suspend fun recordSweeperRun(timestampMillis: Long, resultSummary: String) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_SWEEPER_MILLIS] = timestampMillis
            prefs[Keys.LAST_SWEEPER_RESULT] = resultSummary
        }
    }

    private fun Preferences.toSnapshot(nowMillis: Long, keyFingerprint: String): GuardrailHealthSnapshot {
        val todayKey = utcDateKey(nowMillis)
        val dailyUsed = if (this[Keys.DAILY_RUN_DATE_KEY] == todayKey) {
            this[Keys.DAILY_RUN_COUNT] ?: 0
        } else {
            0
        }
        val cutoff = nowMillis - GuardrailHealthSnapshot.EXPORT_WINDOW_MILLIS
        val activeExports = parseTimestamps(this[Keys.EXPORT_TIMESTAMPS_CSV])
            .filter { it in (cutoff + 1)..nowMillis }
            .sorted()
        val cooldownSec = if (activeExports.size >= hourlyExportLimit) {
            val oldest = activeExports.first()
            (((oldest + GuardrailHealthSnapshot.EXPORT_WINDOW_MILLIS) - nowMillis) / 1000L)
                .coerceAtLeast(1L)
                .toInt()
        } else {
            0
        }
        return GuardrailHealthSnapshot(
            dailyBackgroundRunsUsed = dailyUsed,
            dailyBackgroundRunsLimit = dailyBackgroundRunCap,
            exportsUsedLastHour = activeExports.size,
            exportsLimitPerHour = hourlyExportLimit,
            exportCooldownSeconds = cooldownSec,
            lastSweeperRunMillis = this[Keys.LAST_SWEEPER_MILLIS] ?: 0L,
            lastSweeperResult = this[Keys.LAST_SWEEPER_RESULT] ?: "Ready",
            signingKeyFingerprint = keyFingerprint,
            piiRedactionActive = true
        )
    }

    private fun parseTimestamps(csv: String?): List<Long> =
        csv.orEmpty()
            .split(",")
            .mapNotNull { it.trim().toLongOrNull() }

    private fun utcDateKey(nowMillis: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(nowMillis))
    }
}
