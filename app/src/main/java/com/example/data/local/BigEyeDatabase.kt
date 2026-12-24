package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrafficFlowEntity::class,
        AppMonitorStatsEntity::class,
        AppDomainStatsEntity::class,
        TrafficBucketEntity::class,
        DomainRuleEntity::class,
        ConnectionEventEntity::class,
        RewriteRuleEntity::class,
        AppInspectionPolicyEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class BigEyeDatabase : RoomDatabase() {
    abstract fun bigEyeDao(): BigEyeDao

    companion object {
        @Volatile
        private var instance: BigEyeDatabase? = null

        fun getInstance(context: Context): BigEyeDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BigEyeDatabase::class.java,
                    "bigeye_telemetry.db",
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
