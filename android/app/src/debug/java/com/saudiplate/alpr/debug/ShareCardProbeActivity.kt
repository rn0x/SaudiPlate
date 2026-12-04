package com.saudiplate.alpr.debug

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.saudiplate.alpr.BuildConfig
import com.saudiplate.alpr.data.repo.PlateRepository
import com.saudiplate.alpr.report.ShareCardGenerator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Debug-only probe that renders the share card for a plate, verifies the
 * FileProvider URI used by the real detail screen, and optionally opens the
 * system share sheet.
 *
 *   adb shell am start -n com.saudiplate.alpr.debug/com.saudiplate.alpr.debug.ShareCardProbeActivity \
 *       --el plate_id 18 [--ez share true]
 */
@AndroidEntryPoint
class ShareCardProbeActivity : ComponentActivity() {
    @Inject lateinit var plateRepository: PlateRepository
    @Inject lateinit var shareCardGenerator: ShareCardGenerator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val plateId = intent.getLongExtra("plate_id", 18L)
        val share = intent.getBooleanExtra("share", false)
        lifecycleScope.launch {
            try {
                val plate = plateRepository.observePlate(plateId).first()
                if (plate == null) {
                    Log.e(TAG, "plate $plateId not found")
                    finish()
                    return@launch
                }
                val sightings = plateRepository.observeSightings(plateId).first()
                Log.i(TAG, "plate=${plate.plateKey} sightings=${sightings.size}")
                val file = shareCardGenerator.generate(plate, sightings)
                val out = File(getExternalFilesDir(null), "share_card_probe.png")
                file.copyTo(out, overwrite = true)

                // Exactly the same authority/path used by DetailScreen.shareFile.
                val uri = FileProvider.getUriForFile(
                    this@ShareCardProbeActivity,
                    "${BuildConfig.APPLICATION_ID}.fileprovider",
                    file,
                )
                val resolvedBytes = contentResolver.openInputStream(uri)?.use { input ->
                    input.readBytes().size
                } ?: -1
                Log.i(
                    TAG,
                    "shareCard=${out.absolutePath} size=${out.length()} " +
                        "uri=$uri resolvedBytes=$resolvedBytes",
                )

                if (share) {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(send, "مشاركة بطاقة اللوحة"))
                } else {
                    finish()
                }
            } catch (error: Throwable) {
                Log.e(TAG, "share card failed", error)
                finish()
            }
        }
    }

    private companion object {
        const val TAG = "ShareCardProbe"
    }
}
