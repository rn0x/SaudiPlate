package com.saudiplate.sdk

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.InputStream

/** Internal Android Bitmap/EXIF adapters. */
internal object ImageUtils {
    /**
     * Convert a Bitmap to the SDK's packed-RGB representation.
     *
     * The caller's Bitmap is never recycled. Hardware bitmaps are copied to an
     * ARGB_8888 bitmap first because `getPixels` is not supported for them.
     */
    fun fromBitmap(bitmap: Bitmap): RgbImage? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        var source = bitmap
        var copy: Bitmap? = null
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            try {
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            } catch (_: Throwable) {
                copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
                source = copy
                source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
            }
            // Convert in place. The previous implementation allocated a second
            // full-frame IntArray for every analyzed frame.
            for (i in pixels.indices) {
                val p = pixels[i]
                pixels[i] = (((p shr 16) and 0xFF) shl 16) or
                    (((p shr 8) and 0xFF) shl 8) or
                    (p and 0xFF)
            }
            return RgbImage(source.width, source.height, pixels)
        } catch (_: Throwable) {
            return null
        } finally {
            copy?.recycle()
        }
    }

    /** Convert the SDK's packed-RGB image to an ARGB bitmap owned by the caller. */
    fun toBitmap(image: RgbImage): Bitmap {
        val argb = IntArray(image.pixels.size) { i ->
            val rgb = image.pixels[i]
            (0xFF shl 24) or (rgb and 0xFFFFFF)
        }
        val bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(argb, 0, image.width, 0, 0, image.width, image.height)
        return bitmap
    }

    /** Decode a content/file URI, applying its EXIF orientation. */
    fun decodeOrientedBitmap(context: Context, uri: Uri): Bitmap? {
        val orientation = readOrientation(context, uri)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = try {
            openStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (_: Throwable) {
            null
        } ?: return null
        return applyOrientation(decoded, orientation)
    }

    private fun readOrientation(context: Context, uri: Uri): Int {
        return try {
            openStream(context, uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun openStream(context: Context, uri: Uri): InputStream? {
        return try {
            context.contentResolver.openInputStream(uri)
        } catch (_: Throwable) {
            null
        } ?: try {
            if (uri.scheme == "file" && uri.path != null) File(uri.path!!).inputStream() else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return try {
            val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (transformed !== bitmap) bitmap.recycle()
            transformed
        } catch (_: Throwable) {
            bitmap
        }
    }
}
