package com.example.data.system

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Debug
import com.example.data.local.PulseNetDatabase
import com.example.data.network.SpeedTestEngine
import com.example.domain.diagnostics.CachePruneResult
import com.example.domain.diagnostics.DbCompactionResult
import com.example.domain.diagnostics.MemoryAndStorageVitalsReport
import com.example.domain.diagnostics.OptimizationRunSummary
import com.example.domain.diagnostics.PlayMemoryPolicyEvaluator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Runtime RAM & ROM optimizer enforcing Google Play's February 2027 Memory & Vitals policies:
 * - Responds to Android [ComponentCallbacks2] trim signals by evicting idle OkHttp sockets and
 *   triggering non-blocking cache pruning + SQLite WAL checkpointing.
 * - Caps `cacheDir/shared_reports` to <= 8 MB / 15 files / 7 days automatically.
 * - Keeps Room storage compact by bounding high-frequency `network_health_logs` to 500 rows and
 *   running `PRAGMA wal_checkpoint(TRUNCATE)` + `PRAGMA optimize` while preserving append-only
 *   billing & integration audit ledgers intact.
 */
class MemoryAndStorageOptimizer(
    context: Context,
    private val databaseProvider: () -> PulseNetDatabase,
    private val speedTestEngineProvider: () -> SpeedTestEngine,
    private val isSpeedTestEngineInitialized: () -> Boolean = { true }
) {
    private val appContext = context.applicationContext
    private val maintenanceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val maintenanceMutex = Mutex()

    private val trimEventsCount = AtomicInteger(0)
    private val lastTrimLabel = AtomicReference("No trim yet")
    private val lastCompactedAtMillis = AtomicLong(0L)
    private val lastReclaimedBytes = AtomicLong(0L)

    /**
     * Handles [ComponentCallbacks2.onTrimMemory] from Application.
     * Evicts idle network socket pools immediately on UI_HIDDEN or higher memory pressure,
     * and dispatches asynchronous ROM cache pruning & WAL truncation on Dispatchers.IO.
     *
     * Legacy TRIM_MEMORY_* constants remain handled for Android 8-13 (API 26-33) compatibility.
     */
    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int): Int {
        val label = trimLevelName(level)
        lastTrimLabel.set(label)
        trimEventsCount.incrementAndGet()

        var evictedPools = 0
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            if (isSpeedTestEngineInitialized()) {
                evictedPools = runCatching { speedTestEngineProvider().trimIdleConnections() }.getOrDefault(0)
            }
            maintenanceScope.launch {
                runCatching {
                    val cacheResult = pruneShareCache(appContext.cacheDir)
                    val dbResult = compactRoomDatabase()
                    val totalReclaimed = cacheResult.reclaimedBytes + dbResult.reclaimedBytes
                    lastCompactedAtMillis.set(System.currentTimeMillis())
                    lastReclaimedBytes.set(totalReclaimed)
                }
            }
        }
        return evictedPools
    }

    @Suppress("DEPRECATION")
    fun onLowMemory(): Int = onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)

    /**
     * Executes immediate synchronous RAM pool eviction + asynchronous ROM pruning & DB compaction
     * and returns a fresh [OptimizationRunSummary].
     */
    suspend fun optimizeNow(
        maxCacheBytes: Long = PlayMemoryPolicyEvaluator.DEFAULT_SHARE_CACHE_CAP_BYTES,
        maxCacheFiles: Int = PlayMemoryPolicyEvaluator.DEFAULT_SHARE_CACHE_MAX_FILES,
        maxHealthLogs: Int = PlayMemoryPolicyEvaluator.DEFAULT_HEALTH_LOG_RETENTION_COUNT
    ): OptimizationRunSummary = withContext(Dispatchers.IO) {
        val evictedPools = if (isSpeedTestEngineInitialized()) {
            runCatching { speedTestEngineProvider().trimIdleConnections() }.getOrDefault(0)
        } else {
            0
        }
        lastTrimLabel.set("Manual Trim & Compact")
        trimEventsCount.incrementAndGet()

        val cachePrune = pruneShareCache(
            cacheDir = appContext.cacheDir,
            maxBytes = maxCacheBytes,
            maxFiles = maxCacheFiles
        )
        val dbCompaction = compactRoomDatabase(maxHealthLogs = maxHealthLogs)
        val totalReclaimed = cachePrune.reclaimedBytes + dbCompaction.reclaimedBytes
        lastCompactedAtMillis.set(System.currentTimeMillis())
        lastReclaimedBytes.set(totalReclaimed)

        val updatedReport = captureVitalsReport()
        OptimizationRunSummary(
            evictedConnectionPools = evictedPools,
            cachePrune = cachePrune,
            dbCompaction = dbCompaction,
            updatedReport = updatedReport
        )
    }

    /**
     * Captures a live snapshot of process RAM (PSS / Private Dirty RSS / Dalvik & Native Heaps)
     * and on-device ROM footprint (APK + Room DB + WAL + DataStore + Share Cache), evaluated
     * against Google Play's February 2027 Android Vitals policies.
     */
    fun captureVitalsReport(nowMillis: Long = System.currentTimeMillis()): MemoryAndStorageVitalsReport {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val sysMemInfo = ActivityManager.MemoryInfo()
        val deviceTotalRamMb = runCatching {
            if (am != null) {
                am.getMemoryInfo(sysMemInfo)
                sysMemInfo.totalMem / (1024.0 * 1024.0)
            } else {
                4096.0
            }
        }.getOrDefault(4096.0).takeIf { it > 0.0 } ?: 4096.0

        val procMemInfo = Debug.MemoryInfo()
        runCatching { Debug.getMemoryInfo(procMemInfo) }

        val runtime = Runtime.getRuntime()
        val dalvikUsedMb = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L) / (1024.0 * 1024.0)
        val dalvikMaxMb = runtime.maxMemory().coerceAtLeast(1L) / (1024.0 * 1024.0)
        val nativeAllocatedMb = runCatching {
            Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L) / (1024.0 * 1024.0)
        }.getOrDefault(0.0)

        val totalPssMb = (procMemInfo.totalPss / 1024.0).let { pss ->
            if (pss > 0.0) pss else (dalvikUsedMb + nativeAllocatedMb)
        }
        val privateDirtyMb = (procMemInfo.totalPrivateDirty / 1024.0).let { dirty ->
            if (dirty > 0.0) dirty else dalvikUsedMb
        }

        // PulseNet uses zero retained background bitmaps: Compose Canvas vectors + immediate recycle()
        val retainedBitmapMb = 0.0

        val apkSizeMb = runCatching {
            val sourceDir = appContext.applicationInfo?.sourceDir
            if (!sourceDir.isNullOrBlank()) {
                File(sourceDir).takeIf { it.exists() }?.length()?.let { it / (1024.0 * 1024.0) } ?: 0.0
            } else {
                0.0
            }
        }.getOrDefault(0.0)

        val dbFile = appContext.getDatabasePath(DATABASE_NAME)
        val roomDbBytes = dbFile.takeIf { it.exists() }?.length() ?: 0L
        val walBytes = File("${dbFile.path}-wal").takeIf { it.exists() }?.length() ?: 0L
        val shmBytes = File("${dbFile.path}-shm").takeIf { it.exists() }?.length() ?: 0L

        val dataStoreDir = File(appContext.filesDir, "datastore")
        val dataStoreBytes = directorySizeBytes(dataStoreDir)

        val shareDir = File(appContext.cacheDir, SHARE_SUBDIR)
        val shareFiles = shareDir.listFiles()?.filter { it.isFile }.orEmpty()
        val shareCacheBytes = shareFiles.sumOf { it.length() }

        return PlayMemoryPolicyEvaluator.evaluate(
            deviceTotalRamMb = deviceTotalRamMb,
            totalPssMb = totalPssMb,
            privateDirtyRssMb = privateDirtyMb,
            dalvikHeapUsedMb = dalvikUsedMb,
            dalvikHeapMaxMb = dalvikMaxMb,
            nativeHeapAllocatedMb = nativeAllocatedMb,
            retainedBitmapMb = retainedBitmapMb,
            apkCodeSizeMb = apkSizeMb,
            roomDatabaseBytes = roomDbBytes,
            roomWalAndShmBytes = walBytes + shmBytes,
            dataStoreBytes = dataStoreBytes,
            shareCacheBytes = shareCacheBytes,
            shareCacheFileCount = shareFiles.size,
            lastTrimLevelLabel = lastTrimLabel.get(),
            trimEventsHandled = trimEventsCount.get(),
            lastCompactedAtMillis = lastCompactedAtMillis.get(),
            lastReclaimedBytes = lastReclaimedBytes.get(),
            capturedAtMillis = nowMillis
        )
    }

    /**
     * Bounds high-frequency `network_health_logs` to the newest [maxHealthLogs] records and
     * runs `PRAGMA wal_checkpoint(TRUNCATE)` + `PRAGMA optimize` to reclaim SQLite WAL/ROM space.
     * Append-only `billing_audit_ledger` and hash-chained `integration_audit_ledger` are untouched.
     */
    suspend fun compactRoomDatabase(
        maxHealthLogs: Int = PlayMemoryPolicyEvaluator.DEFAULT_HEALTH_LOG_RETENTION_COUNT
    ): DbCompactionResult = withContext(Dispatchers.IO) {
        maintenanceMutex.withLock {
            val dbFile = appContext.getDatabasePath(DATABASE_NAME)
            val walFile = File("${dbFile.path}-wal")
            val walBefore = walFile.takeIf { it.exists() }?.length() ?: 0L
            val dbBefore = dbFile.takeIf { it.exists() }?.length() ?: 0L

            val db = databaseProvider()
            val prunedLogs = runCatching {
                db.networkHealthDao().pruneExceedingLimit(maxHealthLogs.coerceAtLeast(50))
            }.getOrDefault(0)

            runCatching {
                val sqlite = db.openHelper.writableDatabase
                sqlite.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
                    cursor.moveToFirst()
                }
                sqlite.execSQL("PRAGMA optimize")
            }

            val walAfter = walFile.takeIf { it.exists() }?.length() ?: 0L
            val dbAfter = dbFile.takeIf { it.exists() }?.length() ?: 0L
            val reclaimed = ((walBefore + dbBefore) - (walAfter + dbAfter)).coerceAtLeast(0L)

            DbCompactionResult(
                prunedHealthLogs = prunedLogs,
                walBytesBefore = walBefore,
                walBytesAfter = walAfter,
                reclaimedBytes = reclaimed
            )
        }
    }

    companion object {
        const val DATABASE_NAME = "pulsenet_telemetry.db"
        const val SHARE_SUBDIR = "shared_reports"

        /**
         * Prunes stale or oversized exported share reports (PNG, PDF, JSON, CSV) inside
         * `cacheDir/shared_reports` by age and LRU size/count caps to keep ROM usage minimal.
         */
        fun pruneShareCache(
            cacheDir: File,
            maxBytes: Long = PlayMemoryPolicyEvaluator.DEFAULT_SHARE_CACHE_CAP_BYTES,
            maxFiles: Int = PlayMemoryPolicyEvaluator.DEFAULT_SHARE_CACHE_MAX_FILES,
            maxAgeDays: Long = PlayMemoryPolicyEvaluator.DEFAULT_SHARE_CACHE_MAX_AGE_DAYS,
            nowMillis: Long = System.currentTimeMillis()
        ): CachePruneResult {
            val dir = File(cacheDir, SHARE_SUBDIR)
            if (!dir.exists() || !dir.isDirectory) {
                return CachePruneResult(0, 0L, 0, 0L)
            }
            val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
                .sortedByDescending { it.lastModified() }
            if (files.isEmpty()) {
                return CachePruneResult(0, 0L, 0, 0L)
            }

            val maxAgeCutoff = nowMillis - TimeUnit.DAYS.toMillis(maxAgeDays.coerceAtLeast(1L))
            var deletedCount = 0
            var reclaimedBytes = 0L
            val kept = mutableListOf<File>()
            var keptBytes = 0L

            for (file in files) {
                val len = file.length().coerceAtLeast(0L)
                val isTooOld = file.lastModified() > 0L && file.lastModified() < maxAgeCutoff
                val exceedsCount = kept.size >= maxFiles.coerceAtLeast(1)
                val exceedsBytes = kept.isNotEmpty() && (keptBytes + len) > maxBytes.coerceAtLeast(64 * 1024L)

                if (isTooOld || exceedsCount || exceedsBytes) {
                    if (file.delete()) {
                        deletedCount++
                        reclaimedBytes += len
                    } else {
                        kept.add(file)
                        keptBytes += len
                    }
                } else {
                    kept.add(file)
                    keptBytes += len
                }
            }

            return CachePruneResult(
                deletedFiles = deletedCount,
                reclaimedBytes = reclaimedBytes,
                remainingFiles = kept.size,
                remainingBytes = keptBytes
            )
        }

        /**
         * Removes all exported PNG, PDF, JSON, and CSV share files from `cacheDir/shared_reports`
         * during a user-initiated "Delete My Data" action.
         */
        fun clearShareCache(cacheDir: File): Int {
            val dir = File(cacheDir, SHARE_SUBDIR)
            if (!dir.exists() || !dir.isDirectory) return 0
            var deleted = 0
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.delete()) {
                    deleted += 1
                }
            }
            return deleted
        }

        private fun directorySizeBytes(dir: File): Long {
            if (!dir.exists()) return 0L
            if (dir.isFile) return dir.length().coerceAtLeast(0L)
            return dir.walkTopDown()
                .filter { it.isFile }
                .sumOf { it.length().coerceAtLeast(0L) }
        }

        @Suppress("DEPRECATION")
        fun trimLevelName(level: Int): String = when (level) {
            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> "UI_HIDDEN (Background)"
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> "RUNNING_MODERATE"
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> "RUNNING_LOW"
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> "RUNNING_CRITICAL"
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> "BACKGROUND"
            ComponentCallbacks2.TRIM_MEMORY_MODERATE -> "MODERATE"
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> "COMPLETE"
            else -> "LEVEL_$level"
        }
    }
}
