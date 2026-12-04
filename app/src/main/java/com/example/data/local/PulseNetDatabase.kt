package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SpeedTestRecordEntity::class,
        NetworkHealthLogEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class PulseNetDatabase : RoomDatabase() {
    abstract fun speedTestDao(): SpeedTestDao
    abstract fun networkHealthDao(): NetworkHealthDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `network_health_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `isWifiConnected` INTEGER NOT NULL,
                        `transportType` TEXT NOT NULL,
                        `wifiSsid` TEXT,
                        `rssiDbm` INTEGER,
                        `linkSpeedMbps` INTEGER,
                        `frequencyMhz` INTEGER,
                        `downstreamBandwidthKbps` INTEGER NOT NULL,
                        `upstreamBandwidthKbps` INTEGER NOT NULL,
                        `isMetered` INTEGER NOT NULL,
                        `isValidated` INTEGER NOT NULL,
                        `pingMs` REAL,
                        `healthStatus` TEXT NOT NULL,
                        `notes` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `loadedDownloadPingMs` REAL")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `loadedUploadPingMs` REAL")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `bufferbloatGrade` TEXT")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `cappedByDataLimit` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `singleStreamDownloadMbps` REAL")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `p50DownloadMbps` REAL")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `p95DownloadMbps` REAL")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `p99DownloadMbps` REAL")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `peakDownloadMbps` REAL")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `rfc3550JitterMs` REAL")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `packetLossPercent` REAL")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `httpProtocol` TEXT")
                db.execSQL("ALTER TABLE `speed_test_records` ADD COLUMN `mosScore` REAL")
            }
        }

        @Volatile
        private var instance: PulseNetDatabase? = null

        fun getInstance(context: Context): PulseNetDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseNetDatabase::class.java,
                    "pulsenet_telemetry.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
