package com.saudiplate.alpr.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.saudiplate.alpr.MainActivity
import com.saudiplate.alpr.R
import com.saudiplate.alpr.data.local.PlateEntity
import com.saudiplate.alpr.data.local.SightingEntity
import com.saudiplate.alpr.data.local.WatchEntity
import com.saudiplate.alpr.data.settings.AppSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    companion object {
        const val CHANNEL_WATCHLIST = "watchlist_alerts"
        const val CHANNEL_WATCHLIST_SILENT = "watchlist_alerts_silent"
        const val CHANNEL_MONITORING = "monitoring"
        private val VIBRATION_PATTERN = longArrayOf(0, 900, 250, 900, 250, 1400)
    }

    init {
        createChannels()
    }

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        // Recreate the alert channel so existing installs pick up the loud
        // alarm sound introduced in this version. Vibration is triggered
        // explicitly so the "vibrate" switch remains independent.
        manager.deleteNotificationChannel(CHANNEL_WATCHLIST)
        val watch = NotificationChannel(
            CHANNEL_WATCHLIST,
            "تنبيهات قائمة المراقبة",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "تنبيه قوي عند رؤية لوحة موجودة في قائمة المراقبة"
            if (alarmUri != null) setSound(alarmUri, alarmAttributes)
            enableVibration(false)
            enableLights(true)
            lightColor = android.graphics.Color.RED
            setShowBadge(true)
        }
        val silentWatch = NotificationChannel(
            CHANNEL_WATCHLIST_SILENT,
            "تنبيهات المراقبة الصامتة",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "تنبيهات قائمة المراقبة عند إيقاف صوت التنبيه"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(true)
        }
        val monitoring = NotificationChannel(
            CHANNEL_MONITORING,
            "المراقبة المستمرة",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "إشعار دائم أثناء تشغيل المراقبة في الخلفية"
            setShowBadge(false)
        }
        manager.createNotificationChannel(watch)
        manager.createNotificationChannel(silentWatch)
        manager.createNotificationChannel(monitoring)
    }

    fun watchlistNotification(
        watch: WatchEntity,
        plate: PlateEntity,
        sighting: SightingEntity,
        image: Bitmap?,
        settings: AppSettings,
    ): Boolean {
        if (!canNotify()) return false
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_PLATE_ID, plate.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            plate.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = watch.label?.takeIf { it.isNotBlank() }
            ?: "لوحة في قائمة المراقبة"
        val text = "${plate.displayArabic}  ·  ${plate.latin}"
        val channel = if (settings.notifySound) {
            CHANNEL_WATCHLIST
        } else {
            CHANNEL_WATCHLIST_SILENT
        }
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setWhen(sighting.seenAt)
            .setShowWhen(true)
            .setOnlyAlertOnce(false)
            .setDefaults(0)
            .setVibrate(if (settings.notifyVibrate) VIBRATION_PATTERN else longArrayOf(0L))

        if (image != null) {
            builder.setLargeIcon(image)
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(image)
                    .setBigContentTitle(title)
                    .setSummaryText(text),
            )
        }
        if (!settings.notifyVibrate) {
            builder.setVibrate(longArrayOf(0L))
        } else {
            vibrate()
        }
        return try {
            NotificationManagerCompat.from(context).notify(plate.plateKey.hashCode(), builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun monitoringNotificationObject(title: String, text: String): android.app.Notification {
        val intent = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            context,
            9001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_MONITORING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    fun monitoringNotification(title: String, text: String) {
        val intent = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            context,
            9001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MONITORING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(9001, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun vibrate() {
        try {
            val vibrator = context.getSystemService(Vibrator::class.java) ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(VIBRATION_PATTERN, -1),
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(VIBRATION_PATTERN, -1)
            }
        } catch (_: Throwable) {
        }
    }
}
