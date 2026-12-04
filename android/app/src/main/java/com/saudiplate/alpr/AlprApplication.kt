package com.saudiplate.alpr

import android.app.Application
import android.os.StrictMode
import com.saudiplate.alpr.data.repo.SightingRepository
import com.saudiplate.alpr.notifications.NotificationHelper
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltAndroidApp
class AlprApplication : Application() {

    @Inject
    lateinit var notificationHelper: NotificationHelper

    @Inject
    lateinit var sightingRepository: SightingRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectLeakedSqlLiteObjects()
                    .penaltyLog()
                    .build(),
            )
        }
        notificationHelper.createChannels()
        Timber.i("SaudiPlate started")
        appScope.launch {
            try {
                val filled = sightingRepository.backfillLabels()
                if (filled > 0) Timber.i("Backfilled %d sighting labels", filled)
            } catch (error: Throwable) {
                Timber.e(error, "Label backfill failed")
            }
        }
    }
}
