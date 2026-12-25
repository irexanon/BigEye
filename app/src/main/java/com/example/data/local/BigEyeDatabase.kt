package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrafficFlowEntity::class,
        AppMonitorStatsEntity::class,
        AppDomainStatsEntity::class,
        TrafficBucketEntity::class,
        HourlyTrafficBucketEntity::class,
        DomainRuleEntity::class,
        ConnectionEventEntity::class,
        RewriteRuleEntity::class,
        AppInspectionPolicyEntity::class,
        SecurityAlertEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class BigEyeDatabase : RoomDatabase() {
    abstract fun bigEyeDao(): BigEyeDao

    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE traffic_flows ADD COLUMN isEncrypted INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE traffic_flows ADD COLUMN networkType TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE traffic_flows ADD COLUMN screenOn INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE traffic_flows ADD COLUMN isForeground INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE traffic_flows ADD COLUMN piiTagsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE traffic_flows ADD COLUMN requestBodyFile TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE traffic_flows ADD COLUMN responseBodyFile TEXT NOT NULL DEFAULT ''")

                db.execSQL("ALTER TABLE app_monitor_stats ADD COLUMN backgroundTxBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_monitor_stats ADD COLUMN backgroundRxBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_monitor_stats ADD COLUMN screenOffTxBytes INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE app_domain_stats ADD COLUMN countryCode TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_domain_stats ADD COLUMN lastProtocol TEXT NOT NULL DEFAULT ''")

                db.execSQL("ALTER TABLE traffic_buckets ADD COLUMN screenOffTxBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE traffic_buckets ADD COLUMN screenOffRxBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE traffic_buckets ADD COLUMN backgroundTxBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE traffic_buckets ADD COLUMN backgroundRxBytes INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE connection_events ADD COLUMN bytesSent INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE connection_events ADD COLUMN bytesReceived INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE connection_events ADD COLUMN networkType TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE connection_events ADD COLUMN isEncrypted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE connection_events ADD COLUMN screenOn INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE connection_events ADD COLUMN blockReason TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE connection_events ADD COLUMN countryCode TEXT NOT NULL DEFAULT ''")

                // Safety reset: previously pinning bypass defaulted to ON; force explicit opt-in
                db.execSQL("UPDATE app_inspection_policies SET bypassPinningHint = 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `security_alerts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `uid` INTEGER NOT NULL,
                        `appName` TEXT NOT NULL,
                        `alertType` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `detail` TEXT NOT NULL,
                        `domain` TEXT NOT NULL,
                        `bytesCount` INTEGER NOT NULL,
                        `dismissed` INTEGER NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_security_alerts_timestamp` ON `security_alerts` (`timestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_security_alerts_dismissed` ON `security_alerts` (`dismissed`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE traffic_flows ADD COLUMN remoteIp TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `hourly_traffic_buckets` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `uid` INTEGER NOT NULL,
                        `hourStartMs` INTEGER NOT NULL,
                        `rxBytes` INTEGER NOT NULL,
                        `txBytes` INTEGER NOT NULL,
                        `blockedCount` INTEGER NOT NULL,
                        `screenOffTxBytes` INTEGER NOT NULL,
                        `screenOffRxBytes` INTEGER NOT NULL,
                        `backgroundTxBytes` INTEGER NOT NULL,
                        `backgroundRxBytes` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_hourly_traffic_buckets_uid_hourStartMs` ON `hourly_traffic_buckets` (`uid`, `hourStartMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_hourly_traffic_buckets_hourStartMs` ON `hourly_traffic_buckets` (`hourStartMs`)")
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `hourly_traffic_buckets` (
                        `uid`, `hourStartMs`, `rxBytes`, `txBytes`, `blockedCount`,
                        `screenOffTxBytes`, `screenOffRxBytes`, `backgroundTxBytes`, `backgroundRxBytes`
                    )
                    SELECT
                        `uid`,
                        (`bucketStartMs` / 3600000) * 3600000 AS h,
                        SUM(`rxBytes`),
                        SUM(`txBytes`),
                        SUM(`blockedCount`),
                        SUM(`screenOffTxBytes`),
                        SUM(`screenOffRxBytes`),
                        SUM(`backgroundTxBytes`),
                        SUM(`backgroundRxBytes`)
                    FROM `traffic_buckets`
                    GROUP BY `uid`, h
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var instance: BigEyeDatabase? = null

        fun getInstance(context: Context): BigEyeDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BigEyeDatabase::class.java,
                    "bigeye_telemetry.db",
                ).addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
