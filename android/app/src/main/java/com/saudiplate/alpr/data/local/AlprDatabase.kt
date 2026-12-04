package com.saudiplate.alpr.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        PlateEntity::class,
        SightingEntity::class,
        CameraSourceEntity::class,
        WatchEntity::class,
        AlertEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AlprDatabase : RoomDatabase() {
    abstract fun plateDao(): PlateDao
    abstract fun sightingDao(): SightingDao
    abstract fun cameraDao(): CameraDao
    abstract fun watchDao(): WatchDao
    abstract fun alertDao(): AlertDao

    companion object {
        const val NAME = "saudiplate.db"
        const val VERSION = 2
    }
}
