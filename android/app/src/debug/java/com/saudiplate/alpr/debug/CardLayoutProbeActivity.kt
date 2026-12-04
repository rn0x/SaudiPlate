package com.saudiplate.alpr.debug

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.saudiplate.alpr.MainActivity
import com.saudiplate.alpr.data.local.AlprDatabase
import com.saudiplate.alpr.data.local.PlateEntity
import com.saudiplate.alpr.data.local.SightingEntity
import com.saudiplate.alpr.report.ShareCardGenerator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Debug-only probe that renders the share card with in-memory data. Useful on a
 * clean emulator where no real sightings exist yet.
 *
 *   adb shell am start -n com.rn0x.alpr.debug/com.saudiplate.alpr.debug.CardLayoutProbeActivity
 */
@AndroidEntryPoint
class CardLayoutProbeActivity : ComponentActivity() {
    @Inject
    lateinit var shareCardGenerator: ShareCardGenerator

    @Inject
    lateinit var db: AlprDatabase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val now = System.currentTimeMillis()
        lifecycleScope.launch {
            try {
                val plate = PlateEntity(
                    id = 1,
                    plateKey = "1771AVA",
                    latin = "1771AVA",
                    digits = "1771",
                    letters = "AVA",
                    arabic = "أ ف ا ١٧٧١",
                    firstSeen = now - 3 * 86_400_000L,
                    lastSeen = now - 20 * 60_000L,
                    sightingCount = 5,
                    repeatCount = 4,
                    bestConfidence = 0.94f,
                    isWatchlisted = true,
                )
                val sightings = listOf(
                    sighting(plate, now - 20 * 60_000L, 24.47421, 39.79593, "المدينة المنورة"),
                    sighting(plate, now - 3 * 3_600_000L, 24.71355, 46.67530, "الرياض"),
                    sighting(plate, now - 26 * 3_600_000L, 21.48581, 39.19250, "جدة"),
                    sighting(plate, now - 2 * 86_400_000L, 26.42068, 50.08879, "الدمام"),
                    sighting(plate, now - 3 * 86_400_000L, 18.21639, 42.50528, "أبها"),
                )

                if (intent.getBooleanExtra("seed", false)) {
                    db.plateDao().findByKey(plate.plateKey)?.let { db.plateDao().delete(it.id) }
                    val plateId = db.plateDao().insert(plate)
                    for (item in sightings) {
                        db.sightingDao().insert(item.copy(plateId = plateId))
                    }
                    Log.i(TAG, "seeded plateId=$plateId")
                    startActivity(
                        android.content.Intent(this@CardLayoutProbeActivity, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_PLATE_ID, plateId),
                    )
                    finish()
                    return@launch
                }

                val file = shareCardGenerator.generate(plate, sightings)
                val out = File(getExternalFilesDir(null), "card_layout_probe.png")
                file.copyTo(out, overwrite = true)
                Log.i(TAG, "card=${out.absolutePath} size=${out.length()}")
            } catch (error: Throwable) {
                Log.e(TAG, "card render failed", error)
            }
            finish()
        }
    }

    private fun sighting(
        plate: PlateEntity,
        seenAt: Long,
        latitude: Double,
        longitude: Double,
        city: String,
    ) = SightingEntity(
        plateId = plate.id,
        plateKey = plate.plateKey,
        seenAt = seenAt,
        cameraSourceId = 0L,
        cameraName = "كاميرا الهاتف",
        latitude = latitude,
        longitude = longitude,
        locationAccuracy = 12f,
        city = city,
        country = "المملكة العربية السعودية",
        confidence = 0.94f,
        valid = true,
        reason = "",
    )

    private companion object {
        const val TAG = "CardLayoutProbe"
    }
}
