package com.saudiplate.alpr.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.saudiplate.alpr.data.local.AlertDao
import com.saudiplate.alpr.data.local.AlprDatabase
import com.saudiplate.alpr.data.local.CameraDao
import com.saudiplate.alpr.data.local.PlateDao
import com.saudiplate.alpr.data.local.SightingDao
import com.saudiplate.alpr.data.local.WatchDao
import com.saudiplate.sdk.ArabicMapper
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * Adds city/country labels and repairs Arabic display order for rows
     * created before the RTL letter-order fix. Arabic is recomputed from the
     * canonical Latin key, so no OCR data is lost.
     */
    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sightings ADD COLUMN city TEXT")
            db.execSQL("ALTER TABLE sightings ADD COLUMN country TEXT")
            repairArabic(db, "plates")
            repairArabic(db, "watchlist")
        }

        private fun repairArabic(db: SupportSQLiteDatabase, table: String) {
            val rows = mutableListOf<Pair<Long, String>>()
            db.query("SELECT id, latin FROM $table").use { cursor ->
                while (cursor.moveToNext()) {
                    rows.add(cursor.getLong(0) to cursor.getString(1))
                }
            }
            for ((id, latin) in rows) {
                if (latin.isBlank()) continue
                val arabic = ArabicMapper.toArabic(latin)
                if (arabic.isNotBlank()) {
                    db.execSQL(
                        "UPDATE $table SET arabic = ? WHERE id = ?",
                        arrayOf(arabic, id),
                    )
                }
            }
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AlprDatabase =
        Room.databaseBuilder(context, AlprDatabase::class.java, AlprDatabase.NAME)
            .addMigrations(MIGRATION_1_2)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .build()

    @Provides
    fun providePlateDao(db: AlprDatabase): PlateDao = db.plateDao()

    @Provides
    fun provideSightingDao(db: AlprDatabase): SightingDao = db.sightingDao()

    @Provides
    fun provideCameraDao(db: AlprDatabase): CameraDao = db.cameraDao()

    @Provides
    fun provideWatchDao(db: AlprDatabase): WatchDao = db.watchDao()

    @Provides
    fun provideAlertDao(db: AlprDatabase): AlertDao = db.alertDao()

    @Provides
    @Singleton
    fun provideOkHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
}
