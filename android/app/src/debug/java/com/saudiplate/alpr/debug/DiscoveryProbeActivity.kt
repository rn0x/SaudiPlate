package com.saudiplate.alpr.debug

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import com.saudiplate.alpr.camera.CameraDiscovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Debug-only discovery probe used from adb:
 *
 *   adb shell am start -n com.saudiplate.alpr.debug/com.saudiplate.alpr.debug.DiscoveryProbeActivity
 *
 * It logs every discovered camera and the elapsed time under the
 * `DiscoveryProbe` tag. Not included in release builds.
 */
class DiscoveryProbeActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val start = SystemClock.elapsedRealtime()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val discovery = CameraDiscovery(applicationContext)
        scope.launch {
            val found = discovery.discover(
                onProgress = { message ->
                    Log.i(TAG, "+${elapsed()}ms progress=$message")
                },
                onFound = { camera ->
                    Log.i(TAG, "+${elapsed()}ms FOUND kind=${camera.kind} url=${camera.url} name=${camera.name}")
                },
            )
            Log.i(TAG, "+${elapsed()}ms DONE count=${found.size}")
            withContext(Dispatchers.Main) { finish() }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun elapsed(): Long = SystemClock.elapsedRealtime() - start

    private companion object {
        const val TAG = "DiscoveryProbe"
    }
}
