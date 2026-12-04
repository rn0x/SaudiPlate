package com.saudiplate.sdk

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer

/**
 * Minimal YOLOv8 ONNX detector, ported from `src/saudi_plate/detector.py`.
 *
 * The detector performs letterboxing, RGB/NCHW preprocessing, YOLO output
 * decoding, and class-aware NMS. It deliberately has no Ultralytics, Python, or
 * OpenCV dependency.
 */
internal class YoloDetector(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    val classNames: List<String>,
    var imgsz: Int = Letterbox.DEFAULT_SIZE,
    var conf: Float = 0.25f,
    var iou: Float = 0.5f,
    val maxDet: Int = 100,
    val agnosticNms: Boolean = false,
) {
    private val inputName: String = session.inputNames.first()
    private val outputName: String = session.outputNames.first()

    /** Run detection and return boxes in source-image coordinates. */
    fun detect(image: RgbImage): List<Box> {
        if (image.width <= 0 || image.height <= 0) return emptyList()
        val size = imgsz.coerceAtLeast(32)
        val letterbox = Letterbox.apply(image, size)
        val tensorData = FloatArray(3 * size * size)
        val plane = size * size
        val padded = letterbox.image.pixels
        for (i in 0 until plane) {
            val pixel = padded[i]
            tensorData[i] = ((pixel shr 16) and 255) / 255.0f
            tensorData[plane + i] = ((pixel shr 8) and 255) / 255.0f
            tensorData[2 * plane + i] = (pixel and 255) / 255.0f
        }

        val input = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(tensorData),
            longArrayOf(1, 3, size.toLong(), size.toLong()),
        )
        try {
            val result = session.run(mapOf(inputName to input))
            try {
                val value = result.get(0) as OnnxTensor
                val shape = value.info.shape
                val flat = FloatArray(shape.fold(1L) { product, dim -> product * dim }.toInt())
                val buffer = value.floatBuffer
                buffer.rewind()
                buffer.get(flat)
                return decode(flat, shape, image, letterbox)
            } finally {
                result.close()
            }
        } finally {
            input.close()
        }
    }

    private fun decode(
        flat: FloatArray,
        shape: LongArray,
        source: RgbImage,
        letterbox: LetterboxResult,
    ): List<Box> {
        if (shape.size != 3 || shape[0] != 1L) return emptyList()
        val d1 = shape[1].toInt()
        val d2 = shape[2].toInt()
        if (d1 <= 0 || d2 <= 0 || d1.toLong() * d2 != flat.size.toLong()) return emptyList()

        // The exported models are [1, 4+nc, anchors]. Also accept the
        // transposed [1, anchors, 4+nc] form.
        val channelsFirst = d2 > d1
        val channels = if (channelsFirst) d1 else d2
        val anchors = if (channelsFirst) d2 else d1
        if (channels < 5 || anchors <= 0) return emptyList()

        val classCount = classNames.size
        var scoreChannels = channels - 4
        val hasObjectness = scoreChannels == classCount + 1
        if (!hasObjectness && scoreChannels > classCount) scoreChannels = classCount
        if (scoreChannels <= 0 || (!hasObjectness && scoreChannels < classCount)) {
            return emptyList()
        }

        val candidates = ArrayList<Box>()
        for (a in 0 until anchors) {
            val boxOffset = if (channelsFirst) a else a * channels
            val stride = if (channelsFirst) anchors else 1
            val cx = flat[boxOffset]
            val cy = flat[boxOffset + stride]
            val w = flat[boxOffset + 2 * stride]
            val h = flat[boxOffset + 3 * stride]

            var bestClass = 0
            var bestScore = -Float.MAX_VALUE
            for (c in 0 until classCount) {
                val scoreIndex = if (channelsFirst) {
                    (4 + c) * anchors + a
                } else {
                    a * channels + 4 + c
                }
                if (scoreIndex >= flat.size) break
                val raw = flat[scoreIndex]
                if (raw > bestScore) {
                    bestScore = raw
                    bestClass = c
                }
            }
            if (hasObjectness) {
                val objectnessIndex = if (channelsFirst) {
                    4 * anchors + a
                } else {
                    a * channels + 4 + classCount
                }
                if (objectnessIndex < flat.size) bestScore *= flat[objectnessIndex]
            }
            if (bestScore < conf) continue

            var x1 = cx - w / 2f
            var y1 = cy - h / 2f
            var x2 = cx + w / 2f
            var y2 = cy + h / 2f
            x1 = (x1 - letterbox.padX) / letterbox.ratio
            y1 = (y1 - letterbox.padY) / letterbox.ratio
            x2 = (x2 - letterbox.padX) / letterbox.ratio
            y2 = (y2 - letterbox.padY) / letterbox.ratio
            x1 = x1.coerceIn(0f, source.width - 1f)
            x2 = x2.coerceIn(0f, source.width - 1f)
            y1 = y1.coerceIn(0f, source.height - 1f)
            y2 = y2.coerceIn(0f, source.height - 1f)
            if (x2 <= x1 || y2 <= y1) continue
            candidates.add(
                Box(
                    x1 = x1,
                    y1 = y1,
                    x2 = x2,
                    y2 = y2,
                    score = bestScore,
                    classId = bestClass,
                    className = classNames.getOrElse(bestClass) { bestClass.toString() },
                ),
            )
        }

        if (candidates.isEmpty()) return emptyList()
        val nmsInput = if (agnosticNms) {
            candidates.map { it.copy(classId = 0) }
        } else {
            candidates
        }
        // Match Python: use a generous pre-NMS candidate cap (the desktop
        // nms() default is 300), then apply the model's max_det after NMS.
        // Capping to maxDet *before* NMS can let duplicate anchors for one
        // confident character crowd out other real characters.
        val kept = Nms.nms(nmsInput, iou, 300).take(maxDet)
        // For agnostic mode the class name was deliberately zeroed for NMS;
        // restore the source class for plate detection (one class in practice).
        if (agnosticNms) {
            return kept.map { box ->
                val original = candidates.firstOrNull {
                    it.x1 == box.x1 && it.y1 == box.y1 && it.x2 == box.x2 && it.y2 == box.y2
                }
                original ?: box
            }
        }
        return kept
    }
}
