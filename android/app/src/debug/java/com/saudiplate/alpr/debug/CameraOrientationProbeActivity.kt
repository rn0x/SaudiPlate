package com.saudiplate.alpr.debug

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.saudiplate.alpr.MainActivity
import com.saudiplate.alpr.data.local.SourceKind
import com.saudiplate.alpr.data.repo.CameraRepository
import com.saudiplate.alpr.ui.camera.CameraPrefs
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Debug-only helper for testing the external camera layout without tapping the
 * rotation button:
 *
 *   adb shell am start -n com.rn0x.alpr.debug/com.saudiplate.alpr.debug.CameraOrientationProbeActivity \
 *       --ez landscape true
 */
@AndroidEntryPoint
class CameraOrientationProbeActivity : ComponentActivity() {
    @Inject
    lateinit var repository: CameraRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val landscape = intent.getBooleanExtra("landscape", true)
        val url = intent.getStringExtra("url") ?: "rtsp://192.168.1.254/"
        val name = intent.getStringExtra("name") ?: "AZDOME M660"
        lifecycleScope.launch {
            var source = repository.observeAll().first().firstOrNull { it.url == url }
            if (source == null) {
                repository.addDiscovered(name, SourceKind.RTSP, url)
                source = repository.observeAll().first().firstOrNull { it.url == url }
            }
            if (source == null) {
                finish()
                return@launch
            }
            CameraPrefs.setExternalLandscape(this@CameraOrientationProbeActivity, landscape)
            startActivity(
                Intent(this@CameraOrientationProbeActivity, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_CAMERA_ID, source.id),
            )
            finish()
        }
    }
}
