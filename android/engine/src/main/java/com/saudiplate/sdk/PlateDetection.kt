package com.saudiplate.sdk

import android.graphics.Bitmap
import android.graphics.RectF

/**
 * Detailed result for one plate, including the geometry needed to draw an
 * overlay and to persist a plate crop.
 *
 * [crop] is owned by the caller and must be recycled when no longer needed.
 */
data class PlateDetection(
    val result: PlateResult,
    val box: RectF,
    val crop: Bitmap?,
    val charBoxes: List<CharBox>,
    val timings: Timings,
)

/** One character box, in plate-crop pixel coordinates. */
data class CharBox(
    val className: String,
    val confidence: Float,
    val box: RectF,
)

/** Per-stage timings in milliseconds. */
data class Timings(
    val plateDetectMs: Long = 0L,
    val charDetectMs: Long = 0L,
    val totalMs: Long = 0L,
)
