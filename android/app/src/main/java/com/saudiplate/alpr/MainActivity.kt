package com.saudiplate.alpr

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.saudiplate.alpr.data.settings.AppSettings
import com.saudiplate.alpr.data.settings.SettingsRepository
import com.saudiplate.alpr.data.settings.ThemeMode
import com.saudiplate.alpr.ui.AlprApp
import com.saudiplate.alpr.ui.theme.SaudiPlateTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_PLATE_ID = "plate_id"
        const val EXTRA_CAMERA_ID = "camera_id"
        const val EXTRA_OPEN_CAMERAS = "open_cameras"
    }

    @Inject
    lateinit var settingsRepository: SettingsRepository

    private var pendingPlateId by mutableStateOf<Long?>(null)
    private var pendingCameraId by mutableStateOf<Long?>(null)
    private var pendingOpenCameras by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingPlateId = intent.extractPlateId()
        pendingCameraId = intent.extractCameraId()
        pendingOpenCameras = intent.getBooleanExtra(EXTRA_OPEN_CAMERAS, false)
        setContent {
            val settings by settingsRepository.settings.collectAsState(initial = AppSettings())
            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            SaudiPlateTheme(darkTheme = darkTheme) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AlprApp(
                        pendingPlateId = pendingPlateId,
                        pendingCameraId = pendingCameraId,
                        pendingOpenCameras = pendingOpenCameras,
                        onPendingConsumed = { pendingPlateId = null },
                        onPendingCameraConsumed = { pendingCameraId = null },
                        onPendingOpenCamerasConsumed = { pendingOpenCameras = false },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The external-camera screen hides the system bars for its immersive
        // preview. If the user comes back through another path, make sure the
        // normal bars and their insets are restored so content is not drawn
        // underneath the clock/network icons or the back/home gesture bar.
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        controller.show(WindowInsetsCompat.Type.systemBars())
        window.decorView.requestApplyInsets()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingPlateId = intent.extractPlateId()
        pendingCameraId = intent.extractCameraId()
        pendingOpenCameras = intent.getBooleanExtra(EXTRA_OPEN_CAMERAS, false)
    }

    private fun Intent.extractPlateId(): Long? {
        val value = getLongExtra(EXTRA_PLATE_ID, -1L)
        return value.takeIf { it > 0L }
    }

    private fun Intent.extractCameraId(): Long? {
        val value = getLongExtra(EXTRA_CAMERA_ID, -1L)
        return value.takeIf { it > 0L }
    }
}
