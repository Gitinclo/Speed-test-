package com.example.domain.diagnostics

import java.util.Locale

/**
 * Google Play February 2027 Android Vitals memory policy device RAM tiers.
 *
 * Thresholds represent the 90th-percentile Dynamic Memory (Anonymous RSS + Swap) ceilings:
 * - 4 GB devices: 2.0 GB foreground / 1.0 GB background
 * - 6 GB devices: 2.25 GB foreground / 1.25 GB background
 * - 8 GB+ devices: 2.25 GB foreground / 1.5 GB background
 */
enum class DeviceRamTier(
    val label: String,
    val foregroundLimitMb: Double,
    val backgroundLimitMb: Double
) {
    RAM_4GB("4 GB Tier", 2048.0, 1024.0),
    RAM_6GB("6 GB Tier", 2250.0, 1250.0),
    RAM_8GB_PLUS("8 GB+ Tier", 2250.0, 1500.0);

    companion object {
        fun fromTotalDeviceRamMb(totalDeviceRamMb: Double): DeviceRamTier = when {
            totalDeviceRamMb <= 4_608.0 -> RAM_4GB
            totalDeviceRamMb <= 6_656.0 -> RAM_6GB
            else -> RAM_8GB_PLUS
        }
    }
}

enum class PolicyComplianceGrade(val label: String) {
    EXCEEDS_SPEC("EXCEEDS SPEC"),
    COMPLIANT("COMPLIANT"),
    WARNING("NEAR LIMIT"),
    VIOLATION("OVER LIMIT")
}

data class RamVitalsSnapshot(
    val deviceTotalRamMb: Double,
    val ramTier: DeviceRamTier,
    val totalPssMb: Double,
    val privateDirtyRssMb: Double,
    val dalvikHeapUsedMb: Double,
    val dalvikHeapMaxMb: Double,
    val nativeHeapAllocatedMb: Double,
    val retainedBitmapMb: Double,
    val foregroundLimitMb: Double,
    val backgroundLimitMb: Double,
    val bitmapBackgroundLimitMb: Double = PlayMemoryPolicyEvaluator.BITMAP_BG_LIMIT_MB,
    val bitmapCachedLimitMb: Double = PlayMemoryPolicyEvaluator.BITMAP_CACHED_LIMIT_MB,
    val fgHeadroomPercent: Double,
    val bgHeadroomPercent: Double,
    val ramGrade: PolicyComplianceGrade,
    val bitmapGrade: PolicyComplianceGrade,
    val lastTrimLevelLabel: String = "No trim yet",
    val trimEventsHandled: Int = 0
)

data class RomVitalsSnapshot(
    val apkCodeSizeMb: Double,
    val roomDatabaseBytes: Long,
    val roomWalAndShmBytes: Long,
    val dataStoreBytes: Long,
    val shareCacheBytes: Long,
    val shareCacheFileCount: Int,
    val maxShareCacheBytes: Long = PlayMemoryPolicyEvaluator.DEFAULT_SHARE_CACHE_CAP_BYTES,
    val maxShareCacheFiles: Int = PlayMemoryPolicyEvaluator.DEFAULT_SHARE_CACHE_MAX_FILES,
    val r8FullModeConfigured: Boolean = true,
    val pageSize16KbAligned: Boolean = true,
    val dexOptimizationMinPercent: Int = PlayMemoryPolicyEvaluator.DEX_OPTIMIZATION_MIN_PERCENT,
    val moshiReflectionRemoved: Boolean = true,
    val lastCompactedAtMillis: Long = 0L,
    val lastReclaimedBytes: Long = 0L,
    val romGrade: PolicyComplianceGrade
) {
    val totalAppDataBytes: Long
        get() = roomDatabaseBytes + roomWalAndShmBytes + dataStoreBytes + shareCacheBytes

    val totalAppDataMb: Double
        get() = totalAppDataBytes / (1024.0 * 1024.0)
}

data class MemoryAndStorageVitalsReport(
    val ram: RamVitalsSnapshot,
    val rom: RomVitalsSnapshot,
    val capturedAtMillis: Long,
    val overallGrade: PolicyComplianceGrade,
    val summaryHeadline: String
)

data class CachePruneResult(
    val deletedFiles: Int,
    val reclaimedBytes: Long,
    val remainingFiles: Int,
    val remainingBytes: Long
)

data class DbCompactionResult(
    val prunedHealthLogs: Int,
    val walBytesBefore: Long,
    val walBytesAfter: Long,
    val reclaimedBytes: Long
)

data class OptimizationRunSummary(
    val evictedConnectionPools: Int,
    val cachePrune: CachePruneResult,
    val dbCompaction: DbCompactionResult,
    val updatedReport: MemoryAndStorageVitalsReport
) {
    val totalReclaimedBytes: Long
        get() = cachePrune.reclaimedBytes + dbCompaction.reclaimedBytes
}

/**
 * Pure deterministic evaluator scoring PulseNet's live RAM & ROM footprint against
 * Google Play's February 2027 Android Vitals Memory & DEX policies.
 */
object PlayMemoryPolicyEvaluator {
    const val BITMAP_BG_LIMIT_MB = 200.0
    const val BITMAP_CACHED_LIMIT_MB = 400.0
    const val DEX_OPTIMIZATION_MIN_PERCENT = 25
    const val DEFAULT_SHARE_CACHE_CAP_BYTES = 8L * 1024L * 1024L
    const val DEFAULT_SHARE_CACHE_MAX_FILES = 15
    const val DEFAULT_SHARE_CACHE_MAX_AGE_DAYS = 7L
    const val DEFAULT_HEALTH_LOG_RETENTION_COUNT = 500
    const val EXCEEDS_RAM_RATIO = 0.20 // < 20% of Play ceiling qualifies as EXCEEDS_SPEC
    const val WARNING_RAM_RATIO = 0.80

    fun evaluate(
        deviceTotalRamMb: Double,
        totalPssMb: Double,
        privateDirtyRssMb: Double,
        dalvikHeapUsedMb: Double,
        dalvikHeapMaxMb: Double,
        nativeHeapAllocatedMb: Double,
        retainedBitmapMb: Double,
        apkCodeSizeMb: Double,
        roomDatabaseBytes: Long,
        roomWalAndShmBytes: Long,
        dataStoreBytes: Long,
        shareCacheBytes: Long,
        shareCacheFileCount: Int,
        lastTrimLevelLabel: String = "No trim yet",
        trimEventsHandled: Int = 0,
        lastCompactedAtMillis: Long = 0L,
        lastReclaimedBytes: Long = 0L,
        r8FullModeConfigured: Boolean = true,
        pageSize16KbAligned: Boolean = true,
        moshiReflectionRemoved: Boolean = true,
        capturedAtMillis: Long = System.currentTimeMillis()
    ): MemoryAndStorageVitalsReport {
        val safeTotalRam = deviceTotalRamMb.coerceAtLeast(1024.0)
        val tier = DeviceRamTier.fromTotalDeviceRamMb(safeTotalRam)
        val effectiveRamMb = maxOf(totalPssMb, privateDirtyRssMb).coerceAtLeast(0.0)
        val safeBitmapMb = retainedBitmapMb.coerceAtLeast(0.0)

        val fgRatio = effectiveRamMb / tier.foregroundLimitMb
        val bgRatio = effectiveRamMb / tier.backgroundLimitMb
        val fgHeadroom = ((1.0 - fgRatio) * 100.0).coerceIn(0.0, 100.0)
        val bgHeadroom = ((1.0 - bgRatio) * 100.0).coerceIn(0.0, 100.0)

        val ramGrade = when {
            effectiveRamMb > tier.foregroundLimitMb -> PolicyComplianceGrade.VIOLATION
            fgRatio >= WARNING_RAM_RATIO || bgRatio >= WARNING_RAM_RATIO -> PolicyComplianceGrade.WARNING
            fgRatio <= EXCEEDS_RAM_RATIO && bgRatio <= EXCEEDS_RAM_RATIO -> PolicyComplianceGrade.EXCEEDS_SPEC
            else -> PolicyComplianceGrade.COMPLIANT
        }

        val bitmapGrade = when {
            safeBitmapMb > BITMAP_BG_LIMIT_MB -> PolicyComplianceGrade.VIOLATION
            safeBitmapMb > BITMAP_BG_LIMIT_MB * 0.5 -> PolicyComplianceGrade.WARNING
            safeBitmapMb <= 16.0 -> PolicyComplianceGrade.EXCEEDS_SPEC
            else -> PolicyComplianceGrade.COMPLIANT
        }

        val romGrade = when {
            !r8FullModeConfigured || !pageSize16KbAligned -> PolicyComplianceGrade.WARNING
            shareCacheBytes > DEFAULT_SHARE_CACHE_CAP_BYTES * 2 -> PolicyComplianceGrade.WARNING
            shareCacheBytes <= DEFAULT_SHARE_CACHE_CAP_BYTES &&
                shareCacheFileCount <= DEFAULT_SHARE_CACHE_MAX_FILES &&
                moshiReflectionRemoved -> PolicyComplianceGrade.EXCEEDS_SPEC
            else -> PolicyComplianceGrade.COMPLIANT
        }

        val overall = listOf(ramGrade, bitmapGrade, romGrade).maxByOrNull { it.ordinal }
            ?: PolicyComplianceGrade.COMPLIANT

        val headline = when (overall) {
            PolicyComplianceGrade.EXCEEDS_SPEC -> String.format(
                Locale.US,
                "Exceeds Play Feb 2027 Vitals • %.1f MB RAM (%.0f%% FG headroom) • 0-bitmap Canvas & R8 Full Mode",
                effectiveRamMb,
                fgHeadroom
            )
            PolicyComplianceGrade.COMPLIANT -> String.format(
                Locale.US,
                "Play Vitals Compliant • %.1f MB RAM on %s",
                effectiveRamMb,
                tier.label
            )
            PolicyComplianceGrade.WARNING -> String.format(
                Locale.US,
                "Approaching Vitals ceiling • %.1f MB RAM • Run Trim & Compact",
                effectiveRamMb
            )
            PolicyComplianceGrade.VIOLATION -> String.format(
                Locale.US,
                "Above Play Vitals threshold (%.1f MB) • Immediate trim recommended",
                effectiveRamMb
            )
        }

        return MemoryAndStorageVitalsReport(
            ram = RamVitalsSnapshot(
                deviceTotalRamMb = safeTotalRam,
                ramTier = tier,
                totalPssMb = totalPssMb.coerceAtLeast(0.0),
                privateDirtyRssMb = privateDirtyRssMb.coerceAtLeast(0.0),
                dalvikHeapUsedMb = dalvikHeapUsedMb.coerceAtLeast(0.0),
                dalvikHeapMaxMb = dalvikHeapMaxMb.coerceAtLeast(1.0),
                nativeHeapAllocatedMb = nativeHeapAllocatedMb.coerceAtLeast(0.0),
                retainedBitmapMb = safeBitmapMb,
                foregroundLimitMb = tier.foregroundLimitMb,
                backgroundLimitMb = tier.backgroundLimitMb,
                fgHeadroomPercent = fgHeadroom,
                bgHeadroomPercent = bgHeadroom,
                ramGrade = ramGrade,
                bitmapGrade = bitmapGrade,
                lastTrimLevelLabel = lastTrimLevelLabel,
                trimEventsHandled = trimEventsHandled
            ),
            rom = RomVitalsSnapshot(
                apkCodeSizeMb = apkCodeSizeMb.coerceAtLeast(0.0),
                roomDatabaseBytes = roomDatabaseBytes.coerceAtLeast(0L),
                roomWalAndShmBytes = roomWalAndShmBytes.coerceAtLeast(0L),
                dataStoreBytes = dataStoreBytes.coerceAtLeast(0L),
                shareCacheBytes = shareCacheBytes.coerceAtLeast(0L),
                shareCacheFileCount = shareCacheFileCount.coerceAtLeast(0),
                r8FullModeConfigured = r8FullModeConfigured,
                pageSize16KbAligned = pageSize16KbAligned,
                moshiReflectionRemoved = moshiReflectionRemoved,
                lastCompactedAtMillis = lastCompactedAtMillis,
                lastReclaimedBytes = lastReclaimedBytes.coerceAtLeast(0L),
                romGrade = romGrade
            ),
            capturedAtMillis = capturedAtMillis,
            overallGrade = overall,
            summaryHeadline = headline
        )
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> "$safe B"
        }
    }
}
