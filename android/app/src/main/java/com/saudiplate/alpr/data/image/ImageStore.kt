package com.saudiplate.alpr.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImageStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class SavedImages(
        val fullPath: String?,
        val platePath: String?,
    )

    private val root: File
        get() {
            val base = context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES)
                ?: context.filesDir
            return File(base, "sightings").apply { mkdirs() }
        }

    suspend fun save(
        full: Bitmap?,
        plate: Bitmap?,
        saveFull: Boolean = true,
        savePlate: Boolean = true,
    ): SavedImages = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val dir = File(root, day).apply { mkdirs() }
        val fullFile = if (saveFull && full != null) {
            writeJpeg(full, File(dir, "${id}_full.jpg"), 90, maxDimension = 1920)
        } else {
            null
        }
        val plateFile = if (savePlate && plate != null) {
            writeJpeg(plate, File(dir, "${id}_plate.jpg"), 95, maxDimension = 1280)
        } else {
            null
        }
        SavedImages(fullFile?.absolutePath, plateFile?.absolutePath)
    }

    /** Best-effort encode used by the export/share path too. */
    suspend fun writeJpeg(
        bitmap: Bitmap,
        target: File,
        quality: Int = 92,
        maxDimension: Int = 0,
    ): File? = withContext(Dispatchers.IO) {
        var current = bitmap
        var scaled: Bitmap? = null
        try {
            val largest = maxOf(bitmap.width, bitmap.height)
            if (maxDimension > 0 && largest > maxDimension) {
                val ratio = maxDimension.toFloat() / largest
                scaled = Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * ratio).toInt().coerceAtLeast(1),
                    (bitmap.height * ratio).toInt().coerceAtLeast(1),
                    true,
                )
                current = scaled!!
            }
            target.parentFile?.mkdirs()
            target.outputStream().use { out ->
                current.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
            target
        } catch (_: Throwable) {
            null
        } finally {
            scaled?.recycle()
        }
    }

    suspend fun decode(path: String?, sampleSize: Int = 1): Bitmap? = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext null
        try {
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(path, options)
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun delete(path: String?) = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext
        try {
            File(path).delete()
            val parent = File(path).parentFile
            if (parent != null && parent.isDirectory && parent.list()?.isEmpty() == true) {
                parent.delete()
            }
        } catch (_: Throwable) {
            // Best effort. The retention worker will clean orphans later.
        }
    }

    suspend fun deleteSightingFiles(fullPath: String?, platePath: String?) {
        delete(fullPath)
        delete(platePath)
    }

    suspend fun totalBytes(): Long = withContext(Dispatchers.IO) {
        try {
            root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } catch (_: Throwable) {
            0L
        }
    }

    suspend fun deleteEverything() = withContext(Dispatchers.IO) {
        try {
            root.deleteRecursively()
            root.mkdirs()
        } catch (_: Throwable) {
        }
    }

    /** Deletes files in the sightings folder that are older than [cutoffMs]. */
    suspend fun deleteOlderThan(cutoffMs: Long): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        try {
            root.walkTopDown().filter { it.isFile && it.lastModified() < cutoffMs }.forEach {
                if (it.delete()) deleted++
            }
            root.walkBottomUp().filter { it.isDirectory && it != root && it.list()?.isEmpty() == true }
                .forEach { it.delete() }
        } catch (_: Throwable) {
        }
        deleted
    }

    fun rootPath(): String = root.absolutePath
}
