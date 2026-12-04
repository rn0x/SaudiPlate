package com.saudiplate.sdk

/**
 * One validated (or rejected) Saudi plate reading.
 *
 * The fields mirror the Python reader's `PlateReading` contract. A result is
 * returned even when [valid] is `false`, so callers can display partial OCR
 * output and the rejection [reason].
 *
 * @property latin canonical Latin text, digits followed by letters.
 * @property digits the digit part only, in the order detected.
 * @property letters the letter part only, in the order detected.
 * @property arabic Arabic display form, letters first and digits second.
 * @property valid `true` only for the Saudi 1-4 digits + 1-3 letters format.
 * @property confidence mean character-detection confidence in `0..1`.
 * @property reason `"ok"`, `"ok (non-standard format)"`, or a rejection reason.
 */
data class PlateResult(
    val latin: String,
    val digits: String,
    val letters: String,
    val arabic: String,
    val valid: Boolean,
    val confidence: Float,
    val reason: String,
)
