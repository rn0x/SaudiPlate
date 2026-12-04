package com.saudiplate.sdk

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A small, dependency-free RGB image used by the detector pipeline.
 *
 * Pixels are packed as `0xRRGGBB` (alpha is ignored). Working with primitive
 * arrays keeps preprocessing deterministic and lets the letterbox and NMS
 * pieces be unit-tested on a plain JVM.
 */
data class RgbImage(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "image dimensions must be positive" }
        require(pixels.size == width * height) { "pixel count does not match dimensions" }
    }
}

/** Result of resizing and padding an image to a square detector input. */
data class LetterboxResult(
    val image: RgbImage,
    val ratio: Float,
    val padX: Int,
    val padY: Int,
)

/**
 * Letterboxing, cropping, resizing, and rotation helpers.
 *
 * The geometry matches the Python reader's `letterbox()`:
 * `ratio = min(newSize / h, newSize / w)`, pad with RGB 114, and use the same
 * half-even Python rounding for the resized dimensions and paddings.
 */
object Letterbox {
    /** Default YOLO input size. */
    const val DEFAULT_SIZE: Int = 640

    /** OpenCV's default letterbox padding colour, RGB `(114, 114, 114)`. */
    const val PAD_VALUE: Int = 114

    private const val PAD_PIXEL: Int = 0x727272 // (114 << 16) | (114 << 8) | 114

    /**
     * Resize with the same aspect ratio and pad to `newSize x newSize`.
     *
     * @param source source image.
     * @param newSize target square size.
     */
    @JvmStatic
    @JvmOverloads
    fun apply(source: RgbImage, newSize: Int = DEFAULT_SIZE): LetterboxResult {
        require(newSize > 0) { "newSize must be positive" }
        val h = source.height
        val w = source.width
        val ratio = min(newSize.toDouble() / h, newSize.toDouble() / w)
        val newW = pyRound(w * ratio).coerceAtLeast(1)
        val newH = pyRound(h * ratio).coerceAtLeast(1)
        val resized = if (newW != w || newH != h) {
            resizeBilinear(source, newW, newH)
        } else {
            source
        }

        val dw = (newSize - newW) / 2.0
        val dh = (newSize - newH) / 2.0
        var top = pyRound(dh - 0.1)
        var bottom = pyRound(dh + 0.1)
        var left = pyRound(dw - 0.1)
        var right = pyRound(dw + 0.1)

        // OpenCV's roundings normally sum to exactly newSize. Correct the
        // one-pixel edge case rather than producing an invalid ONNX shape.
        while (newW + left + right > newSize && right > 0) right--
        while (newW + left + right < newSize) right++
        while (newH + top + bottom > newSize && bottom > 0) bottom--
        while (newH + top + bottom < newSize) bottom++
        top = top.coerceAtLeast(0)
        left = left.coerceAtLeast(0)

        val output = IntArray(newSize * newSize) { PAD_PIXEL }
        val copyW = min(newW, newSize - left)
        val copyH = min(newH, newSize - top)
        for (y in 0 until copyH) {
            val srcRow = y * resized.width
            val dstRow = (top + y) * newSize + left
            System.arraycopy(resized.pixels, srcRow, output, dstRow, copyW)
        }
        return LetterboxResult(
            image = RgbImage(newSize, newSize, output),
            ratio = ratio.toFloat(),
            padX = left,
            padY = top,
        )
    }

    /** Bilinear resize with clamped edges. */
    @JvmStatic
    fun resizeBilinear(source: RgbImage, dstW: Int, dstH: Int): RgbImage {
        require(dstW > 0 && dstH > 0)
        if (dstW == source.width && dstH == source.height) return source
        val output = IntArray(dstW * dstH)
        val xScale = source.width.toDouble() / dstW
        val yScale = source.height.toDouble() / dstH
        for (y in 0 until dstH) {
            val sy = ((y + 0.5) * yScale - 0.5).coerceIn(0.0, source.height - 1.0)
            val y0 = floor(sy).toInt()
            val y1 = min(y0 + 1, source.height - 1)
            val fy = sy - y0
            for (x in 0 until dstW) {
                val sx = ((x + 0.5) * xScale - 0.5).coerceIn(0.0, source.width - 1.0)
                val x0 = floor(sx).toInt()
                val x1 = min(x0 + 1, source.width - 1)
                val fx = sx - x0
                val p00 = source.pixels[y0 * source.width + x0]
                val p10 = source.pixels[y0 * source.width + x1]
                val p01 = source.pixels[y1 * source.width + x0]
                val p11 = source.pixels[y1 * source.width + x1]
                output[y * dstW + x] = blend(p00, p10, p01, p11, fx, fy)
            }
        }
        return RgbImage(dstW, dstH, output)
    }

    /** Crop with clamped bounds. Coordinates are pixel indices. */
    @JvmStatic
    fun crop(source: RgbImage, left: Int, top: Int, right: Int, bottom: Int): RgbImage {
        val x1 = left.coerceIn(0, source.width - 1)
        val y1 = top.coerceIn(0, source.height - 1)
        val x2 = right.coerceIn(x1 + 1, source.width)
        val y2 = bottom.coerceIn(y1 + 1, source.height)
        val w = x2 - x1
        val h = y2 - y1
        val out = IntArray(w * h)
        for (y in 0 until h) {
            System.arraycopy(source.pixels, (y1 + y) * source.width + x1, out, y * w, w)
        }
        return RgbImage(w, h, out)
    }

    /**
     * Match the plate-crop resize in `reader.py`: upscale narrow crops to 320,
     * downscale very wide crops to 1280, otherwise leave untouched.
     */
    @JvmStatic
    fun scalePlateCrop(source: RgbImage): RgbImage {
        val target = when {
            source.width < 320 -> 320
            source.width > 1280 -> 1280
            else -> return source
        }
        val newH = (source.height.toDouble() * target / source.width).toInt().coerceAtLeast(1)
        // Match OpenCV's INTER_CUBIC for upscaling and INTER_AREA for
        // downscaling in reader.py. This matters for small plate crops where
        // bilinear softening can merge adjacent characters.
        return if (target > source.width) {
            resizeBicubic(source, target, newH)
        } else {
            resizeArea(source, target, newH)
        }
    }

    /** Bicubic interpolation with OpenCV's `a = -0.75` kernel. */
    @JvmStatic
    fun resizeBicubic(source: RgbImage, dstW: Int, dstH: Int): RgbImage {
        require(dstW > 0 && dstH > 0)
        if (dstW == source.width && dstH == source.height) return source
        val output = IntArray(dstW * dstH)
        val xScale = source.width.toDouble() / dstW
        val yScale = source.height.toDouble() / dstH
        val wx = DoubleArray(4)
        val wy = DoubleArray(4)
        for (y in 0 until dstH) {
            val sy = (y + 0.5) * yScale - 0.5
            val yBase = floor(sy).toInt()
            var wySum = 0.0
            for (k in 0 until 4) {
                val weight = cubicWeight(sy - (yBase - 1 + k))
                wy[k] = weight
                wySum += weight
            }
            if (abs(wySum) < 1e-9) wySum = 1.0
            for (x in 0 until dstW) {
                val sx = (x + 0.5) * xScale - 0.5
                val xBase = floor(sx).toInt()
                var wxSum = 0.0
                for (k in 0 until 4) {
                    val weight = cubicWeight(sx - (xBase - 1 + k))
                    wx[k] = weight
                    wxSum += weight
                }
                if (abs(wxSum) < 1e-9) wxSum = 1.0
                var r = 0.0
                var g = 0.0
                var b = 0.0
                for (yy in 0 until 4) {
                    val srcY = (yBase - 1 + yy).coerceIn(0, source.height - 1)
                    val row = srcY * source.width
                    for (xx in 0 until 4) {
                        val srcX = (xBase - 1 + xx).coerceIn(0, source.width - 1)
                        val weight = wx[xx] * wy[yy]
                        val p = source.pixels[row + srcX]
                        r += ((p shr 16) and 255) * weight
                        g += ((p shr 8) and 255) * weight
                        b += (p and 255) * weight
                    }
                }
                output[y * dstW + x] = pack(
                    (r / wxSum / wySum).roundToInt(),
                    (g / wxSum / wySum).roundToInt(),
                    (b / wxSum / wySum).roundToInt(),
                )
            }
        }
        return RgbImage(dstW, dstH, output)
    }

    /** Area-averaging resize, approximating OpenCV's INTER_AREA. */
    @JvmStatic
    fun resizeArea(source: RgbImage, dstW: Int, dstH: Int): RgbImage {
        require(dstW > 0 && dstH > 0)
        if (dstW == source.width && dstH == source.height) return source
        val output = IntArray(dstW * dstH)
        val xScale = source.width.toDouble() / dstW
        val yScale = source.height.toDouble() / dstH
        for (y in 0 until dstH) {
            val sy1 = y * yScale
            val sy2 = (y + 1) * yScale
            val y0 = floor(sy1).toInt().coerceIn(0, source.height - 1)
            val y1 = ceil(sy2).toInt().coerceIn(y0 + 1, source.height)
            for (x in 0 until dstW) {
                val sx1 = x * xScale
                val sx2 = (x + 1) * xScale
                val x0 = floor(sx1).toInt().coerceIn(0, source.width - 1)
                val x1 = ceil(sx2).toInt().coerceIn(x0 + 1, source.width)
                var r = 0.0
                var g = 0.0
                var b = 0.0
                var total = 0.0
                for (yy in y0 until y1) {
                    val yw = (min(yy + 1.0, sy2) - max(yy.toDouble(), sy1)).coerceAtLeast(0.0)
                    for (xx in x0 until x1) {
                        val xw = (min(xx + 1.0, sx2) - max(xx.toDouble(), sx1)).coerceAtLeast(0.0)
                        val weight = xw * yw
                        if (weight == 0.0) continue
                        val p = source.pixels[yy * source.width + xx]
                        r += ((p shr 16) and 255) * weight
                        g += ((p shr 8) and 255) * weight
                        b += (p and 255) * weight
                        total += weight
                    }
                }
                if (total == 0.0) total = 1.0
                output[y * dstW + x] = pack(
                    (r / total).roundToInt(),
                    (g / total).roundToInt(),
                    (b / total).roundToInt(),
                )
            }
        }
        return RgbImage(dstW, dstH, output)
    }

    private fun cubicWeight(value: Double): Double {
        val a = -0.75
        val x = abs(value)
        return when {
            x <= 1.0 -> (a + 2.0) * x * x * x - (a + 3.0) * x * x + 1.0
            x < 2.0 -> a * x * x * x - 5.0 * a * x * x + 8.0 * a * x - 4.0 * a
            else -> 0.0
        }
    }

    private fun pack(r: Int, g: Int, b: Int): Int =
        (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** Rotate by an arbitrary angle with border replication. */
    @JvmStatic
    fun rotate(source: RgbImage, degrees: Double): RgbImage {
        if (degrees == 0.0) return source
        val radians = Math.toRadians(degrees)
        val cosA = cos(radians)
        val sinA = sin(radians)
        val cx = (source.width - 1) / 2.0
        val cy = (source.height - 1) / 2.0
        val output = IntArray(source.width * source.height)
        for (y in 0 until source.height) {
            for (x in 0 until source.width) {
                val dx = x - cx
                val dy = y - cy
                val sx = cx + cosA * dx + sinA * dy
                val sy = cy - sinA * dx + cosA * dy
                output[y * source.width + x] = sampleClamped(source, sx, sy)
            }
        }
        return RgbImage(source.width, source.height, output)
    }

    /** Rotate 90 degrees clockwise. */
    @JvmStatic
    fun rotate90(source: RgbImage): RgbImage {
        val out = IntArray(source.width * source.height)
        val dstW = source.height
        for (y in 0 until source.height) {
            for (x in 0 until source.width) {
                val nx = source.height - 1 - y
                val ny = x
                out[ny * dstW + nx] = source.pixels[y * source.width + x]
            }
        }
        return RgbImage(source.height, source.width, out)
    }

    /** Rotate 90 degrees counter-clockwise. */
    @JvmStatic
    fun rotate270(source: RgbImage): RgbImage {
        val out = IntArray(source.width * source.height)
        val dstW = source.height
        for (y in 0 until source.height) {
            for (x in 0 until source.width) {
                val nx = y
                val ny = source.width - 1 - x
                out[ny * dstW + nx] = source.pixels[y * source.width + x]
            }
        }
        return RgbImage(source.height, source.width, out)
    }

    /** Rotate 180 degrees. */
    @JvmStatic
    fun rotate180(source: RgbImage): RgbImage {
        val out = IntArray(source.width * source.height)
        val last = out.lastIndex
        for (i in source.pixels.indices) out[last - i] = source.pixels[i]
        return RgbImage(source.width, source.height, out)
    }

    private fun sampleClamped(source: RgbImage, sx: Double, sy: Double): Int {
        val cx = sx.coerceIn(0.0, source.width - 1.0)
        val cy = sy.coerceIn(0.0, source.height - 1.0)
        val x0 = floor(cx).toInt()
        val y0 = floor(cy).toInt()
        val x1 = min(x0 + 1, source.width - 1)
        val y1 = min(y0 + 1, source.height - 1)
        val fx = cx - x0
        val fy = cy - y0
        return blend(
            source.pixels[y0 * source.width + x0],
            source.pixels[y0 * source.width + x1],
            source.pixels[y1 * source.width + x0],
            source.pixels[y1 * source.width + x1],
            fx,
            fy,
        )
    }

    private fun blend(p00: Int, p10: Int, p01: Int, p11: Int, fx: Double, fy: Double): Int {
        val r = bilinear((p00 shr 16) and 255, (p10 shr 16) and 255,
            (p01 shr 16) and 255, (p11 shr 16) and 255, fx, fy)
        val g = bilinear((p00 shr 8) and 255, (p10 shr 8) and 255,
            (p01 shr 8) and 255, (p11 shr 8) and 255, fx, fy)
        val b = bilinear(p00 and 255, p10 and 255, p01 and 255, p11 and 255, fx, fy)
        return (r shl 16) or (g shl 8) or b
    }

    private fun bilinear(a: Int, b: Int, c: Int, d: Int, fx: Double, fy: Double): Int {
        val top = a + (b - a) * fx
        val bottom = c + (d - c) * fx
        return (top + (bottom - top) * fy).roundToInt().coerceIn(0, 255)
    }

    /** Python `round()` uses round-half-to-even; this mirrors it. */
    @JvmStatic
    fun pyRound(value: Double): Int = Math.rint(value).toInt()
}
