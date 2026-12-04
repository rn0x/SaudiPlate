package com.saudiplate.alpr.debug

import android.app.Activity
import android.os.Bundle
import android.os.PowerManager

/**
 * Debug-only helper that turns the display on so automated screenshots can be
 * captured while the phone is dozing. Not included in release builds.
 *
 *   adb shell am start -n com.saudiplate.alpr.debug/com.saudiplate.alpr.debug.ScreenWakeProbeActivity
 */
class ScreenWakeProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val power = getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            val lock = power.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "SaudiPlate:wake",
            )
            lock.acquire(15_000L)
        } catch (_: Throwable) {
        }
        finish()
    }
}
