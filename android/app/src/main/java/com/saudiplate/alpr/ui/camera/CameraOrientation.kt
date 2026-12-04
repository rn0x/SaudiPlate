package com.saudiplate.alpr.ui.camera

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/** Finds the Activity hosting a Compose screen. */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Lets the user pick a portrait or landscape camera layout. The requested
 * orientation is restored when the screen leaves composition so the rest of
 * the app keeps its normal rotation behaviour.
 */
@Composable
fun CameraOrientationEffect(mode: Int) {
    val context = LocalContext.current
    DisposableEffect(mode) {
        val activity = context.findActivity()
        val previous = activity?.requestedOrientation
        activity?.requestedOrientation = when (mode) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
        }
        onDispose {
            activity?.requestedOrientation = previous?.takeIf {
                it != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}
