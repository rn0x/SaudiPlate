package com.saudiplate.alpr.debug

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import com.saudiplate.alpr.data.local.AlprDatabase
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Debug-only helper that removes test camera rows left behind during
 * development. Not included in release builds.
 *
 *   adb shell am start -n com.saudiplate.alpr.debug/com.saudiplate.alpr.debug.CameraCleanupProbeActivity
 */
@AndroidEntryPoint
class CameraCleanupProbeActivity : ComponentActivity() {
    @Inject
    lateinit var db: AlprDatabase

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val urls = intent.getStringArrayExtra("urls") ?: arrayOf(
            "rtsp://192.168.1.254/",
            "rtsp://192.168.1.254/xxx.mov",
        )
        scope.launch {
            val dao = db.cameraDao()
            for (url in urls) {
                val row = dao.findByUrl(url)
                if (row != null) {
                    dao.delete(row)
                    Log.i(TAG, "deleted id=${row.id} url=$url")
                } else {
                    Log.i(TAG, "not found url=$url")
                }
            }
            Log.i(TAG, "cleanup done")
            withContext(Dispatchers.Main) { finish() }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "CameraCleanup"
    }
}
