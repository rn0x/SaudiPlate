package com.saudiplate.sdk

import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Character detector and Saudi sequence reader.
 *
 * This is the Android port of the relevant parts of `reader.py`. It keeps the
 * same filtering, sequence scoring, low-confidence retry, missing-letter
 * recovery, and rotation retry. The optional 512 model, TTA, and confusion
 * classifier from the desktop code are deliberately not required by this AAR.
 */
internal class CharReader(
    private val detector: YoloDetector,
) {
    @Volatile
    var lastPlateDetectMs: Long = 0L
        private set

    @Volatile
    var lastCharDetectMs: Long = 0L
        private set

    internal data class CharRead(
        val text: String,
        val confidence: Float,
        val boxes: List<Box>,
    )

    private data class Candidate(
        val text: String,
        val confidence: Float,
        val boxes: List<Box>,
        val valid: Boolean,
        val standard: Boolean,
    )

    fun readImage(
        image: RgbImage,
        plateDetector: YoloDetector,
        options: ReadOptions,
    ): List<PlateResult> {
        if (image.width <= 0 || image.height <= 0) return emptyList()
        val maxPlates = options.maxPlates.coerceIn(1, 20)
        val plates = plateDetector.detect(image)
        val results = readBoxes(image, plates, maxPlates, options.fastMode)

        val bestPlateScore = plates.maxOfOrNull { it.score } ?: 0f
        if (options.retryRotations && bestPlateScore < 0.5f && results.none { it.valid }) {
            val rotations = listOf(
                Letterbox.rotate90(image),
                Letterbox.rotate270(image),
                Letterbox.rotate180(image),
            )
            for (rotated in rotations) {
                val rotatedPlates = plateDetector.detect(rotated)
                if (rotatedPlates.isEmpty()) continue
                val rotatedResults = readBoxes(rotated, rotatedPlates, maxPlates, options.fastMode)
                results.addAll(rotatedResults)
                if (rotatedResults.any { it.valid }) break
            }
        }

        return results.sortedWith(
            compareByDescending<PlateResult> { it.valid }
                .thenByDescending { it.confidence },
        )
    }

    /**
     * Like [readImage], but returns geometry and a plate crop for each result.
     * Rotation retries are intentionally not performed here: the detailed path
     * is used for live frames where latency matters, and box coordinates must
     * stay in the original frame's coordinate system.
     */
    fun readImageDetailed(
        image: RgbImage,
        plateDetector: YoloDetector,
        options: ReadOptions,
    ): List<PlateDetection> {
        if (image.width <= 0 || image.height <= 0) return emptyList()
        val maxPlates = options.maxPlates.coerceIn(1, 20)
        val start = System.nanoTime()
        val plates = plateDetector.detect(image)
        val plateMs = (System.nanoTime() - start) / 1_000_000L
        val charStart = System.nanoTime()
        val results = readBoxesDetailed(image, plates, maxPlates, plateMs, options)
        val charMs = (System.nanoTime() - charStart) / 1_000_000L
        lastPlateDetectMs = plateMs
        lastCharDetectMs = charMs
        return results
            .map {
                it.copy(
                    timings = Timings(
                        plateDetectMs = plateMs,
                        charDetectMs = charMs,
                        totalMs = plateMs + charMs,
                    ),
                )
            }
            .sortedWith(
                compareByDescending<PlateDetection> { it.result.valid }
                    .thenByDescending { it.result.confidence },
            )
    }

    private fun readBoxesDetailed(
        image: RgbImage,
        plates: List<Box>,
        maxPlates: Int,
        plateMs: Long,
        options: ReadOptions,
    ): MutableList<PlateDetection> {
        val results = ArrayList<PlateDetection>()
        for (plate in plates.take(maxPlates)) {
            val padX = 0.10f * plate.width
            val padY = 0.16f * plate.height
            val x1 = max(0f, plate.x1 - padX).toInt()
            val x2 = min(image.width.toFloat(), plate.x2 + padX).toInt()
            val y1 = max(0f, plate.y1 - padY).toInt()
            val y2 = min(image.height.toFloat(), plate.y2 + padY).toInt()
            if (x2 - x1 < 12 || y2 - y1 < 6) continue

            val rawCrop = Letterbox.crop(image, x1, y1, x2, y2)
            val crop = Letterbox.scalePlateCrop(rawCrop)
            val contentRight = ((plate.x2 - x1) / max(1f, (x2 - x1).toFloat()))
                .coerceIn(0.05f, 0.98f)
            val read = readCrop(crop, contentRight, fastMode = options.fastMode)
            val result = PlateParser.parse(read.text, read.confidence)
            val cropBitmap = try {
                ImageUtils.toBitmap(crop)
            } catch (_: Throwable) {
                null
            }
            val charBoxes = read.boxes.map {
                CharBox(
                    className = it.className,
                    confidence = it.score,
                    box = RectF(it.x1, it.y1, it.x2, it.y2),
                )
            }
            results.add(
                PlateDetection(
                    result = result,
                    box = RectF(plate.x1, plate.y1, plate.x2, plate.y2),
                    crop = cropBitmap,
                    charBoxes = charBoxes,
                    timings = Timings(
                        plateDetectMs = plateMs,
                        charDetectMs = lastCharDetectMs,
                        totalMs = plateMs + lastCharDetectMs,
                    ),
                ),
            )
        }
        return results
    }

    private fun readBoxes(
        image: RgbImage,
        plates: List<Box>,
        maxPlates: Int,
        fastMode: Boolean,
    ): MutableList<PlateResult> {
        val results = ArrayList<PlateResult>()
        for (plate in plates.take(maxPlates)) {
            val padX = 0.10f * plate.width
            val padY = 0.16f * plate.height
            val x1 = max(0f, plate.x1 - padX).toInt()
            val x2 = min(image.width.toFloat(), plate.x2 + padX).toInt()
            val y1 = max(0f, plate.y1 - padY).toInt()
            val y2 = min(image.height.toFloat(), plate.y2 + padY).toInt()
            if (x2 - x1 < 12 || y2 - y1 < 6) continue

            val rawCrop = Letterbox.crop(image, x1, y1, x2, y2)
            val crop = Letterbox.scalePlateCrop(rawCrop)
            val contentRight = ((plate.x2 - x1) / max(1f, (x2 - x1).toFloat()))
                .coerceIn(0.05f, 0.98f)
            val read = readCrop(crop, contentRight, fastMode = fastMode)
            results.add(PlateParser.parse(read.text, read.confidence))
        }
        return results
    }

    private fun readCrop(crop: RgbImage, contentRight: Float, fastMode: Boolean): CharRead {
        var best = charText(crop, relaxed = false)
        // Live frames need one character inference per plate. The recovery
        // passes below can multiply that cost by 3-6x and are the main source
        // of 300-400 ms frame latency on phones.
        if (fastMode) return best
        best = recoverLetterTail(crop, best, contentRight)
        var bestValid = PlateParser.parse(best.text).valid

        // If a character was missed, retry with a lower confidence threshold.
        if (!bestValid ||
            (PlateParser.parse(best.text).reason != "ok" && best.boxes.size < 7)
        ) {
            val oldConf = detector.conf
            try {
                detector.conf = min(oldConf, 0.12f)
                val second = charText(crop, relaxed = false)
                val secondValid = PlateParser.parse(second.text).valid
                if ((secondValid && !bestValid) ||
                    (secondValid == bestValid && second.confidence > best.confidence + 0.03f)
                ) {
                    best = second
                    bestValid = secondValid
                }
            } finally {
                detector.conf = oldConf
            }
        }

        if (PlateParser.parse(best.text).valid) return best

        if (best.boxes.isNotEmpty() || best.text.isNotEmpty()) {
            // Kept for parity with the desktop pipeline: only rotate when the
            // primary and character-crop recovery produced no valid plate.
        }

        // Rotation retry for sideways or slightly rotated plate crops.
        if (bestValid) return best
        var rotatedBest = best
        var rotatedValid = false
        for (angle in doubleArrayOf(-10.0, 10.0, -5.0, 5.0)) {
            val rotated = Letterbox.rotate(crop, angle)
            val candidate = charText(rotated, relaxed = false)
            val valid = PlateParser.parse(candidate.text).valid
            if ((valid && !rotatedValid) ||
                (valid == rotatedValid && candidate.confidence > rotatedBest.confidence + 0.05f)
            ) {
                rotatedBest = candidate
                rotatedValid = valid
            }
        }
        return rotatedBest
    }

    private fun recoverLetterTail(
        crop: RgbImage,
        read: CharRead,
        contentRight: Float,
    ): CharRead {
        val reading = PlateParser.parse(read.text)
        if (!reading.valid || reading.digits.isEmpty() || reading.letters.isEmpty()) return read
        if (reading.letters.length >= 3) return read
        val letterBoxes = read.boxes.filter { it.className in ArabicMapper.LETTERS }
        if (letterBoxes.isEmpty()) return read

        val contentX = (contentRight * crop.width).roundToInt().coerceIn(1, crop.width)
        val lastLetterX2 = letterBoxes.maxOf { it.x2 }
        val widths = read.boxes.filter { it.width > 0f }.map { it.width }.sorted()
        val medianWidth = if (widths.isEmpty()) crop.width * 0.1f else widths[widths.size / 2]
        val rightMargin = contentX - lastLetterX2
        if (rightMargin < max(0.55f * medianWidth, 0.035f * crop.width)) return read

        val firstLetterX1 = letterBoxes.minOf { it.x1 }
        val x1 = max(0f, firstLetterX1 - 0.25f * medianWidth).toInt()
        val x2 = min(crop.width.toFloat(), contentX + 0.04f * crop.width).toInt()
        if (x2 - x1 < max(12, (0.15f * crop.width).toInt())) return read

        val sub = Letterbox.crop(crop, x1, 0, x2, crop.height)
        if (sub.width <= 1) return read
        val second = charText(sub, relaxed = true)
        val letters = second.boxes
            .filter { it.className in ArabicMapper.LETTERS }
            .sortedBy { it.x1 }
            .joinToString("") { it.className }
            .take(3)
        if (letters.length <= reading.letters.length) return read
        if (letters.length != reading.letters.length + 1) return read
        val combined = reading.digits + letters
        if (!PlateParser.parse(combined).valid) return read
        return CharRead(
            text = combined,
            confidence = (read.confidence + second.confidence) / 2f,
            boxes = read.boxes,
        )
    }

    private fun charText(crop: RgbImage, relaxed: Boolean): CharRead {
        val candidates = ArrayList<Candidate>()
        val scale = detector.imgsz
        val raw = charTextAt(crop, scale, relaxed)
        if (raw.boxes.isEmpty()) return raw
        val reading = PlateParser.parse(raw.text)
        val standard = reading.reason == "ok"
        candidates.add(Candidate(raw.text, raw.confidence, raw.boxes, reading.valid, standard))
        if (relaxed) {
            return candidates.maxByOrNull { it.confidence }!!.let {
                CharRead(it.text, it.confidence, it.boxes)
            }
        }

        // The single bundled model is a 640 model. Keep the early-exit rule so
        // the common valid/high-confidence case does not run extra work.
        if (standard && raw.confidence >= 0.85f) return raw

        val standardCandidates = candidates.filter { it.standard }
        val validCandidates = candidates.filter { it.valid }
        val best = (standardCandidates.ifEmpty { validCandidates.ifEmpty { candidates } })
            .maxByOrNull { it.confidence }!!
        return CharRead(best.text, best.confidence, best.boxes)
    }

    private fun charTextAt(crop: RgbImage, scale: Int, relaxed: Boolean): CharRead {
        val old = detector.imgsz
        val boxes = try {
            detector.imgsz = scale
            detector.detect(crop)
        } catch (_: Throwable) {
            emptyList()
        } finally {
            detector.imgsz = old
        }
        if (boxes.isEmpty()) return CharRead("", 0f, emptyList())
        val kept = selectSequence(boxes, crop.width, crop.height, relaxed)
        val text = kept.joinToString("") { it.className }
        val confidence = if (kept.isEmpty()) 0f else kept.sumOf { it.score.toDouble() }.toFloat() / kept.size
        return CharRead(text, confidence, kept)
    }

    private fun selectSequence(
        input: List<Box>,
        width: Int,
        height: Int,
        relaxed: Boolean,
    ): List<Box> {
        var boxes = dedupe(input)
        if (relaxed) {
            val filtered = boxes.filter { box ->
                box.height >= 0.12f * height &&
                    box.width <= 0.55f * width &&
                    box.width / max(1f, box.height) <= 2.2f &&
                    !(box.centerY < 0.18f * height && box.height < 0.28f * height)
            }
            if (filtered.isNotEmpty()) boxes = filtered
            return boxes.sortedBy { it.centerX }.take(12)
        }

        val filtered = boxes.filter { box ->
            box.height >= 0.18f * height &&
                box.width <= 0.45f * width &&
                box.width / max(1f, box.height) <= 1.8f &&
                !(box.centerY < 0.20f * height && box.height < 0.30f * height)
        }
        if (filtered.isNotEmpty()) boxes = filtered
        boxes = boxes.sortedBy { it.centerX }
        if (boxes.size <= 7) return boxes

        var pool = if (boxes.size <= 12) boxes else boxes.sortedByDescending { it.score }.take(12)
        pool = pool.sortedBy { it.centerX }
        var best: List<Box>? = null
        var bestScore = -1.0
        for (size in 7 downTo 2) {
            if (pool.size < size) continue
            for (combo in combinations(pool, size)) {
                val digits = combo.count { it.className.length == 1 && it.className[0].isDigit() }
                val letters = size - digits
                val formatScore = when {
                    digits !in 1..4 || letters !in 1..3 -> 0.0
                    letters == 3 && digits in 3..4 -> 1.0
                    else -> 0.5
                }
                var score = combo.sumOf { it.score.toDouble() }
                score += 2.0 * formatScore
                if (size == 7) score += 0.15
                score += 0.03 * size
                if (score > bestScore) {
                    bestScore = score
                    best = combo
                }
            }
        }
        return best ?: boxes.take(7)
    }

    private fun dedupe(input: List<Box>): List<Box> {
        val boxes = input.sortedByDescending { it.score }
        val kept = ArrayList<Box>()
        for (box in boxes) {
            var duplicate = false
            for (other in kept) {
                val ix = max(0f, min(box.x2, other.x2) - max(box.x1, other.x1))
                val iy = max(0f, min(box.y2, other.y2) - max(box.y1, other.y1))
                val intersection = ix * iy
                val union = box.width * box.height + other.width * other.height - intersection
                val smaller = min(box.width * box.height, other.width * other.height)
                val ixFraction = ix / max(1f, min(box.width, other.width))
                val iyFraction = iy / max(1f, min(box.height, other.height))
                val lowConfOverlap = ixFraction > 0.60f &&
                    iyFraction > 0.50f &&
                    min(box.score, other.score) < 0.55f * max(box.score, other.score)
                if (union > 0f &&
                    (intersection / union > 0.45f ||
                        (smaller > 0f && intersection / smaller > 0.65f) ||
                        lowConfOverlap)
                ) {
                    duplicate = true
                    break
                }
            }
            if (!duplicate) kept.add(box)
        }
        return kept
    }

    private fun combinations(source: List<Box>, size: Int): List<List<Box>> {
        val result = ArrayList<List<Box>>()
        val current = ArrayList<Box>(size)
        fun walk(start: Int) {
            if (current.size == size) {
                result.add(current.toList())
                return
            }
            val remaining = size - current.size
            val last = source.size - remaining
            for (i in start..last) {
                current.add(source[i])
                walk(i + 1)
                current.removeAt(current.lastIndex)
            }
        }
        walk(0)
        return result
    }
}
