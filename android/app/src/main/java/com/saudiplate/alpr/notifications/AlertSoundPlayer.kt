package com.saudiplate.alpr.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plays the system alarm sound at full alarm-stream volume when a watchlist
 * plate is detected. This is intentionally separate from the notification
 * sound so the alert is loud even when the app is in the foreground.
 */
@Singleton
class AlertSoundPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ringtone: Ringtone? = null
    private var stopJob: Job? = null

    @Synchronized
    fun play(durationMs: Long = 5_000) {
        stop()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return
        val tone = try {
            RingtoneManager.getRingtone(context, uri)
        } catch (_: Throwable) {
            null
        } ?: return
        try {
            tone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            tone.play()
            ringtone = tone
            stopJob = scope.launch {
                delay(durationMs)
                stop()
            }
        } catch (_: Throwable) {
            stop()
        }
    }

    @Synchronized
    fun stop() {
        stopJob?.cancel()
        stopJob = null
        try {
            ringtone?.stop()
        } catch (_: Throwable) {
        }
        ringtone = null
    }
}
