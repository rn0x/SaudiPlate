package com.saudiplate.sdk

/**
 * Class-aware non-maximum suppression.
 *
 * The plate detector has one class, while the character detector has 27. A
 * class-aware pass is required because two different characters can overlap
 * geometrically and must both survive. The implementation is pure Kotlin so it
 * is deterministic and unit-testable without Android or OpenCV.
 */
object Nms {
    /**
     * Suppress overlapping boxes and return the kept boxes sorted by score.
     *
     * @param boxes candidate boxes in any order.
     * @param iouThreshold intersection-over-union threshold in `0..1`.
     * @param maxBoxes maximum number of candidates considered, highest scores first.
     */
    @JvmStatic
    @JvmOverloads
    fun nms(
        boxes: List<Box>,
        iouThreshold: Float = 0.5f,
        maxBoxes: Int = 300,
    ): List<Box> {
        if (boxes.isEmpty()) return emptyList()
        val limit = maxBoxes.coerceAtLeast(1)
        val candidates = if (boxes.size <= limit) {
            boxes
        } else {
            boxes.sortedByDescending { it.score }.take(limit)
        }
        val order = candidates.indices.sortedByDescending { candidates[it].score }
        val kept = ArrayList<Int>(order.size)
        for (index in order) {
            val candidate = candidates[index]
            var duplicate = false
            for (otherIndex in kept) {
                val other = candidates[otherIndex]
                if (other.classId != candidate.classId) continue
                if (iou(candidate, other) > iouThreshold) {
                    duplicate = true
                    break
                }
            }
            if (!duplicate) kept.add(index)
        }
        return kept.map { candidates[it] }.sortedByDescending { it.score }
    }

    /**
     * Suppress overlapping boxes using parallel coordinate/score arrays.
     *
     * This overload is convenient for test code and for callers that already
     * hold detector output in arrays.
     */
    @JvmStatic
    @JvmOverloads
    fun nmsIndices(
        boxes: Array<FloatArray>,
        scores: FloatArray,
        classIds: IntArray,
        iouThreshold: Float = 0.5f,
        maxBoxes: Int = 300,
    ): IntArray {
        require(boxes.size == scores.size && scores.size == classIds.size)
        if (boxes.isEmpty()) return IntArray(0)
        val limit = maxBoxes.coerceAtLeast(1)
        val order = scores.indices.sortedByDescending { scores[it] }.take(limit)
        val kept = ArrayList<Int>(order.size)
        for (index in order) {
            var duplicate = false
            for (otherIndex in kept) {
                if (classIds[otherIndex] != classIds[index]) continue
                if (arrayIou(boxes[index], boxes[otherIndex]) > iouThreshold) {
                    duplicate = true
                    break
                }
            }
            if (!duplicate) kept.add(index)
        }
        return kept.toIntArray()
    }

    /** Intersection-over-union of two boxes, in `0..1`. */
    @JvmStatic
    fun iou(a: Box, b: Box): Float {
        val ix = (minOf(a.x2, b.x2) - maxOf(a.x1, b.x1)).coerceAtLeast(0f)
        val iy = (minOf(a.y2, b.y2) - maxOf(a.y1, b.y1)).coerceAtLeast(0f)
        val intersection = ix * iy
        val union = a.width * a.height + b.width * b.height - intersection
        return if (union <= 0f) 0f else intersection / union
    }

    private fun arrayIou(a: FloatArray, b: FloatArray): Float {
        val ix = (minOf(a[2], b[2]) - maxOf(a[0], b[0])).coerceAtLeast(0f)
        val iy = (minOf(a[3], b[3]) - maxOf(a[1], b[1])).coerceAtLeast(0f)
        val intersection = ix * iy
        val areaA = (a[2] - a[0]).coerceAtLeast(0f) * (a[3] - a[1]).coerceAtLeast(0f)
        val areaB = (b[2] - b[0]).coerceAtLeast(0f) * (b[3] - b[1]).coerceAtLeast(0f)
        val union = areaA + areaB - intersection
        return if (union <= 0f) 0f else intersection / union
    }
}
