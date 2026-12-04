package com.saudiplate.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterboxTest {
    private fun solid(width: Int, height: Int, rgb: Int): RgbImage =
        RgbImage(width, height, IntArray(width * height) { rgb })

    @Test
    fun wideImageGetsSymmetricTopAndBottomPadding() {
        val source = solid(1280, 720, 0x336699)
        val result = Letterbox.apply(source, 640)
        assertEquals(640, result.image.width)
        assertEquals(640, result.image.height)
        assertEquals(0.5f, result.ratio, 0.0001f)
        assertEquals(0, result.padX)
        assertEquals(140, result.padY)
        assertEquals(0x727272, result.image.pixels[0])
        assertEquals(0x727272, result.image.pixels[639])
        assertEquals(0x336699, result.image.pixels[140 * 640 + 10])
        assertEquals(0x336699, result.image.pixels[499 * 640 + 10])
        assertEquals(0x727272, result.image.pixels[500 * 640 + 10])
    }

    @Test
    fun tallImageGetsSymmetricLeftAndRightPadding() {
        val source = solid(360, 720, 0x112233)
        val result = Letterbox.apply(source, 640)
        assertEquals(640, result.image.width)
        assertEquals(640, result.image.height)
        assertEquals(0.8888889f, result.ratio, 0.001f)
        assertEquals(160, result.padX)
        assertEquals(0, result.padY)
        assertEquals(0x727272, result.image.pixels[10])
        assertEquals(0x112233, result.image.pixels[10 * 640 + 160])
    }

    @Test
    fun tenByFiftyImageIsUpscaledWithoutStretching() {
        val source = solid(100, 50, 0xABCDEF)
        val result = Letterbox.apply(source, 640)
        assertEquals(640, result.image.width)
        assertEquals(640, result.image.height)
        assertEquals(6.4f, result.ratio, 0.0001f)
        assertEquals(0, result.padX)
        assertEquals(160, result.padY)
        assertEquals(0x727272, result.image.pixels[159 * 640 + 1])
        assertEquals(0xABCDEF, result.image.pixels[160 * 640 + 1])
    }

    @Test
    fun pythonRoundingIsHalfEven() {
        assertEquals(0, Letterbox.pyRound(0.5))
        assertEquals(2, Letterbox.pyRound(1.5))
        assertEquals(2, Letterbox.pyRound(2.5))
        assertEquals(140, Letterbox.pyRound(139.9))
        assertEquals(160, Letterbox.pyRound(160.1))
    }

    @Test
    fun cropClampsAndPreservesPixels() {
        val source = RgbImage(
            3,
            2,
            intArrayOf(
                0x010000, 0x020000, 0x030000,
                0x040000, 0x050000, 0x060000,
            ),
        )
        val crop = Letterbox.crop(source, -5, -5, 2, 2)
        assertEquals(2, crop.width)
        assertEquals(2, crop.height)
        assertEquals(0x010000, crop.pixels[0])
        assertEquals(0x050000, crop.pixels[3])
    }

    @Test
    fun quarterRotationsPreservePixelCount() {
        val source = RgbImage(
            2,
            1,
            intArrayOf(0x010000, 0x020000),
        )
        val clockwise = Letterbox.rotate90(source)
        assertEquals(1, clockwise.width)
        assertEquals(2, clockwise.height)
        assertEquals(0x010000, clockwise.pixels[0])
        assertEquals(0x020000, clockwise.pixels[1])
        val back = Letterbox.rotate270(clockwise)
        assertTrue(back.width == 2 && back.height == 1)
        assertEquals(0x010000, back.pixels[0])
        assertEquals(0x020000, back.pixels[1])
    }

    @Test
    fun platformCropUpscalesNarrowCropTo320() {
        val source = solid(200, 40, 0x445566)
        val scaled = Letterbox.scalePlateCrop(source)
        assertEquals(320, scaled.width)
        assertEquals(64, scaled.height)
    }
}
