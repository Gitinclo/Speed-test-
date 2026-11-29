package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SpeedTestRecordEntity::class],
    version = 1,
    exportSchema = false
)
abstract class PulseNetDatabase : RoomDatabase() {
    abstract fun speedTestDao(): SpeedTestDao

    companion object {
        @Volatile
        private var instance: PulseNetDatabase? = null

        fun getInstance(context: Context): PulseNetDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseNetDatabase::class.java,
                    "pulsenet_telemetry.db"
                ).build().also { instance = it }
            }
        }
    }
}
