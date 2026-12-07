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
        NetworkHealthLogEntity::class,
        BillingAuditLedgerEntity::class,
        IntegrationAuditLedgerEntity::class,
        TestDecisionEvaluationEntity::class
    ],
    version = 8,
    exportSchema = true
)
abstract class PulseNetDatabase : RoomDatabase() {
    abstract fun speedTestDao(): SpeedTestDao
    abstract fun networkHealthDao(): NetworkHealthDao
    abstract fun billingAuditLedgerDao(): BillingAuditLedgerDao
    abstract fun integrationAuditLedgerDao(): IntegrationAuditLedgerDao
    abstract fun testDecisionDao(): TestDecisionEvaluationDao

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

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `billing_audit_ledger` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `idempotencyKey` TEXT NOT NULL,
                        `correlationId` TEXT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `verdict` TEXT NOT NULL,
                        `fromStatus` TEXT NOT NULL,
                        `toStatus` TEXT NOT NULL,
                        `tier` TEXT NOT NULL,
                        `planVersion` TEXT NOT NULL,
                        `amountMinor` INTEGER NOT NULL,
                        `taxMinor` INTEGER NOT NULL,
                        `currencyCode` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `redactedTokenHash` TEXT NOT NULL,
                        `redactedNote` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_billing_audit_ledger_timestampMillis` ON `billing_audit_ledger` (`timestampMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_billing_audit_ledger_idempotencyKey` ON `billing_audit_ledger` (`idempotencyKey`)")
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_speed_test_records_timestampMillis` ON `speed_test_records` (`timestampMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_speed_test_records_networkType_timestampMillis` ON `speed_test_records` (`networkType`, `timestampMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_health_logs_timestampMillis` ON `network_health_logs` (`timestampMillis`)")
            }
        }

        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `integration_audit_ledger` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `tenantId` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `actor` TEXT NOT NULL,
                        `resourceId` TEXT NOT NULL,
                        `verdict` TEXT NOT NULL,
                        `redactedDetail` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `prevEntryHash` TEXT NOT NULL,
                        `entryHash` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_integration_audit_ledger_timestampMillis` ON `integration_audit_ledger` (`timestampMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_integration_audit_ledger_tenantId` ON `integration_audit_ledger` (`tenantId`)")
            }
        }

        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `test_decision_evaluations` (
                        `recordId` INTEGER NOT NULL,
                        `overallScore` INTEGER NOT NULL,
                        `tierGrade` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `gamingReady` INTEGER NOT NULL,
                        `videoCallReady` INTEGER NOT NULL,
                        `streaming4kReady` INTEGER NOT NULL,
                        `slaDisputeRecommended` INTEGER NOT NULL,
                        `confidencePercent` INTEGER NOT NULL,
                        `summaryReason` TEXT NOT NULL,
                        `recommendedAction` TEXT NOT NULL,
                        `evaluationSource` TEXT NOT NULL,
                        `modelUsed` TEXT NOT NULL,
                        `evaluatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`recordId`),
                        FOREIGN KEY(`recordId`) REFERENCES `speed_test_records`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_test_decision_evaluations_overallScore` ON `test_decision_evaluations` (`overallScore`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_test_decision_evaluations_tierGrade` ON `test_decision_evaluations` (`tierGrade`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_test_decision_evaluations_slaDisputeRecommended` ON `test_decision_evaluations` (`slaDisputeRecommended`)")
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
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8
                    )
                    .build()
                    .also { instance = it }
            }
        }
    }
}
