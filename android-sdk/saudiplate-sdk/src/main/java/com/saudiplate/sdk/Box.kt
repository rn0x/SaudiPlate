package com.saudiplate.sdk

/**
 * Axis-aligned detection box in source-image coordinates.
 *
 * Coordinates are pixels measured from the top-left corner. The SDK uses this
 * internally for detection and character grouping; [PlateResult] intentionally
 * exposes only the reading fields.
 */
data class Box(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val score: Float,
    val classId: Int,
    val className: String,
) {
    val width: Float get() = (x2 - x1).coerceAtLeast(0f)
    val height: Float get() = (y2 - y1).coerceAtLeast(0f)
    val centerX: Float get() = (x1 + x2) / 2f
    val centerY: Float get() = (y1 + y2) / 2f
}
