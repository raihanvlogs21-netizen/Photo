package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [RaceCaptureEntity::class, AthleteMarkerEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SplitLineDatabase : RoomDatabase() {
    abstract fun raceCaptureDao(): RaceCaptureDao

    companion object {
        @Volatile
        private var INSTANCE: SplitLineDatabase? = null

        fun getInstance(context: Context): SplitLineDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SplitLineDatabase::class.java,
                    "splitline_timing.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
