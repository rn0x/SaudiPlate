package com.saudiplate.alpr.domain

import android.graphics.RectF
import com.saudiplate.sdk.PlateDetection
import com.saudiplate.sdk.PlateResult
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Associates successive frame detections into short-lived tracks, smooths box
 * motion, and votes across readings so an unstable OCR flicker is not saved.
 *
 * The tracker never owns or recycles the detection crop. Every detection passed
 * to [update] is represented in the returned list so the caller can recycle all
 * crops exactly once.
 */
class PlateTracker(
    private val maxReadings: Int = 6,
    private val trackTimeoutMs: Long = 1500L,
) {
    data class TrackedPlate(
        val trackId: Long,
        val box: RectF,
        val result: PlateResult,
        val stable: Boolean,
        val detection: PlateDetection,
        val framesSeen: Int,
        val currentMatchesStable: Boolean,
    )

    private data class Reading(val time: Long, val result: PlateResult)

    private data class Track(
        val id: Long,
        var box: RectF,
        var lastSeen: Long,
        var framesSeen: Int = 0,
        val readings: MutableList<Reading> = mutableListOf(),
    )

    private var nextId = 1L
    private val tracks = LinkedHashMap<Long, Track>()

    fun update(
        detections: List<PlateDetection>,
        frameWidth: Int,
        frameHeight: Int,
        now: Long = System.currentTimeMillis(),
    ): List<TrackedPlate> {
        val remaining = detections.toMutableList()
        val pairs = mutableListOf<Pair<Track, PlateDetection>>()

        for (track in tracks.values) {
            if (remaining.isEmpty()) break
            var best: PlateDetection? = null
            var bestScore = 0f
            for (detection in remaining) {
                val score = matchScore(track.box, detection.box, frameWidth, frameHeight)
                if (score > bestScore) {
                    bestScore = score
                    best = detection
                }
            }
            if (best != null && bestScore >= 0.30f) {
                pairs.add(track to best)
                remaining.remove(best)
            }
        }

        for (detection in remaining) {
            val track = Track(
                id = nextId++,
                box = RectF(detection.box),
                lastSeen = now,
            )
            tracks[track.id] = track
            pairs.add(track to detection)
        }

        val output = ArrayList<TrackedPlate>(pairs.size)
        for ((track, detection) in pairs) {
            track.framesSeen++
            track.lastSeen = now
            track.box = smooth(track.box, detection.box, 0.38f)
            track.readings.add(Reading(now, detection.result))
            while (track.readings.size > maxReadings) track.readings.removeAt(0)

            val stableReading = bestReading(track.readings)
            val matchingCount = track.readings.count { it.result.latin == stableReading.latin }
            // A single very confident read is enough for a fast-moving car;
            // lower-confidence reads still need two matching frames.
            val stable = matchingCount >= 2 || stableReading.confidence >= 0.82f
            output.add(
                TrackedPlate(
                    trackId = track.id,
                    box = RectF(track.box),
                    result = stableReading,
                    stable = stable,
                    detection = detection,
                    framesSeen = track.framesSeen,
                    currentMatchesStable = detection.result.latin == stableReading.latin,
                ),
            )
        }

        val iterator = tracks.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value.lastSeen > trackTimeoutMs) iterator.remove()
        }
        return output
    }

    fun reset() {
        tracks.clear()
    }

    private fun bestReading(readings: List<Reading>): PlateResult {
        if (readings.isEmpty()) {
            return PlateResult("", "", "", "", false, 0f, "empty")
        }
        data class Score(val result: PlateResult, var score: Double = 0.0, var count: Int = 0)

        val scores = LinkedHashMap<String, Score>()
        readings.asReversed().forEachIndexed { index, reading ->
            val weight = 1.0 / (1.0 + index * 0.35)
            val key = reading.result.latin
            val entry = scores.getOrPut(key) { Score(reading.result) }
            entry.count++
            entry.score += reading.result.confidence * weight
            if (reading.result.valid) entry.score += 0.55 * weight
            if (reading.result.reason == "ok") entry.score += 0.15 * weight
        }
        return scores.values.maxByOrNull { it.score }?.result ?: readings.last().result
    }

    private fun matchScore(a: RectF, b: RectF, frameWidth: Int, frameHeight: Int): Float {
        val iou = iou(a, b)
        val distance = hypot((a.centerX() - b.centerX()).toDouble(), (a.centerY() - b.centerY()).toDouble())
            .toFloat()
        val diagonal = hypot(frameWidth.toDouble(), frameHeight.toDouble()).toFloat().coerceAtLeast(1f)
        val proximity = (1f - distance / (diagonal * 0.18f)).coerceIn(0f, 1f)
        return max(iou, proximity * 0.9f)
    }

    private fun iou(a: RectF, b: RectF): Float {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.right, b.right)
        val bottom = min(a.bottom, b.bottom)
        val intersection = max(0f, right - left) * max(0f, bottom - top)
        val union = a.width() * a.height() + b.width() * b.height() - intersection
        return if (union <= 0f) 0f else intersection / union
    }

    private fun smooth(old: RectF, new: RectF, alpha: Float): RectF = RectF(
        old.left + (new.left - old.left) * alpha,
        old.top + (new.top - old.top) * alpha,
        old.right + (new.right - old.right) * alpha,
        old.bottom + (new.bottom - old.bottom) * alpha,
    )
}
