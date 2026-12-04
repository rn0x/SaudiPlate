package com.saudiplate.alpr.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.saudiplate.alpr.notifications.NotificationHelper
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Foreground anchor for long-running monitoring sessions. The actual camera /
 * network pipeline remains owned by the screen view model; this service keeps
 * the process alive and gives Android a visible, user-dismissable anchor while
 * a session runs.
 */
@AndroidEntryPoint
class MonitoringService : Service() {

    @Inject
    lateinit var notificationHelper: NotificationHelper

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            9001,
            notificationHelper.monitoringNotificationObject(
                "SaudiPlate",
                "المراقبة مستمرة. اضغط للعودة للتطبيق.",
            ),
        )
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
