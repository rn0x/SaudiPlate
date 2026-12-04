package com.saudiplate.alpr.ui.camera

import android.content.Context

/**
 * Remembers the last camera layout chosen by the user (landscape or portrait)
 * so the stream opens the same way next time.
 */
object CameraPrefs {
    private const val FILE = "camera_orientation"
    // v2 resets old installs to landscape; the dash cam is a wide stream.
    private const val KEY_EXTERNAL = "external_landscape_v2"
    private const val KEY_PHONE = "phone_landscape"
    private const val KEY_PHONE_ORIENTATION = "phone_orientation"
    // v3: 0 = native stream size, 1 = fill screen (crop), 2 = fit screen.
    // Native is the default because the user wants to see the RTSP stream at
    // the dash cam's own resolution instead of an upscaled, blurry picture.
    private const val KEY_EXTERNAL_PREVIEW = "external_preview_mode_v3"
    private const val KEY_EXTERNAL_ROTATE = "external_rotate_180"

    const val PREVIEW_NATIVE = 0
    const val PREVIEW_FILL = 1
    const val PREVIEW_FIT = 2

    fun externalLandscape(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXTERNAL, true)

    fun setExternalLandscape(context: Context, landscape: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXTERNAL, landscape).apply()
    }

    fun phoneLandscape(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PHONE, false)

    fun setPhoneLandscape(context: Context, landscape: Boolean) {
        prefs(context).edit().putBoolean(KEY_PHONE, landscape).apply()
    }

    /** 0 = auto/sensor, 1 = landscape, 2 = portrait. */
    fun phoneOrientation(context: Context): Int =
        prefs(context).getInt(KEY_PHONE_ORIENTATION, 0)

    fun setPhoneOrientation(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_PHONE_ORIENTATION, mode).apply()
    }

    fun externalPreviewMode(context: Context): Int =
        prefs(context).getInt(KEY_EXTERNAL_PREVIEW, PREVIEW_NATIVE)

    fun setExternalPreviewMode(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_EXTERNAL_PREVIEW, mode).apply()
    }

    fun externalRotate180(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXTERNAL_ROTATE, false)

    fun setExternalRotate180(context: Context, rotate: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXTERNAL_ROTATE, rotate).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
