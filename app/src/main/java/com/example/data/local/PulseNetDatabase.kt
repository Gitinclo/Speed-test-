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
    version = 2,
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

        @Volatile
        private var instance: PulseNetDatabase? = null

        fun getInstance(context: Context): PulseNetDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseNetDatabase::class.java,
                    "pulsenet_telemetry.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
