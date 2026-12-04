package com.saudiplate.alpr.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Environment
import com.saudiplate.alpr.data.local.AlprDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Full local backup/restore. A backup is a ZIP containing the Room database,
 * every saved JPEG, the DataStore settings and the camera rotation/fill prefs.
 * Everything stays on the device; the user chooses the destination/source with
 * the system file picker.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AlprDatabase,
) {
    data class ImportResult(
        val success: Boolean,
        val message: String? = null,
        val needsRestart: Boolean = false,
    )

    suspend fun export(): File = withContext(Dispatchers.IO) {
        // Flush the WAL into the main database before copying it.
        runCatching {
            db.openHelper.writableDatabase
                .query("PRAGMA wal_checkpoint(TRUNCATE)")
                .use { it.moveToFirst() }
        }

        val dir = File(context.cacheDir, "backup").apply { mkdirs() }
        val file = File(dir, "SaudiPlate-backup-${System.currentTimeMillis()}.zip")
        val picturesRoot = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: context.filesDir
        ZipOutputStream(BufferedOutputStream(FileOutputStream(file))).use { zip ->
            addFile(zip, context.getDatabasePath(AlprDatabase.NAME), "database/${AlprDatabase.NAME}")
            addTree(
                zip,
                File(picturesRoot, "sightings"),
                "images/sightings",
            )
            addFile(
                zip,
                File(context.filesDir, "datastore/saudiplate_settings.preferences_pb"),
                "files/datastore/saudiplate_settings.preferences_pb",
            )
            addFile(
                zip,
                File(context.applicationInfo.dataDir, "shared_prefs/camera_orientation.xml"),
                "shared_prefs/camera_orientation.xml",
            )
            zip.putNextEntry(ZipEntry("backup-info.txt"))
            zip.write(
                "SaudiPlate backup\nversion=1\ncreated=${System.currentTimeMillis()}\n"
                    .toByteArray(Charsets.UTF_8),
            )
            zip.closeEntry()
        }
        file
    }

    suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val temp = File(context.cacheDir, "restore").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext ImportResult(false, "تعذر فتح ملف النسخة الاحتياطية")
            input.use { stream ->
                ZipInputStream(BufferedInputStream(stream)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val target = File(temp, entry.name)
                        val root = temp.canonicalPath + File.separator
                        if (!target.canonicalPath.startsWith(root)) {
                            zip.closeEntry()
                            continue
                        }
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            target.outputStream().use { out -> zip.copyTo(out) }
                        }
                        zip.closeEntry()
                    }
                }
            }

            val importedDb = File(temp, "database/${AlprDatabase.NAME}")
            if (!importedDb.exists()) {
                return@withContext ImportResult(false, "الملف لا يحتوي على قاعدة بيانات صالحة")
            }
            val importedVersion = databaseVersion(importedDb)
            if (importedVersion > AlprDatabase.VERSION) {
                return@withContext ImportResult(
                    false,
                    "النسخة الاحتياطية أحدث من التطبيق الحالي. حدّث التطبيق أولًا.",
                )
            }

            val dbFile = context.getDatabasePath(AlprDatabase.NAME)
            dbFile.parentFile?.mkdirs()
            val safety = File(dbFile.parentFile, "${AlprDatabase.NAME}.pre_restore")
            if (dbFile.exists()) {
                dbFile.copyTo(safety, overwrite = true)
            }

            // Room must be closed before the database file is replaced.
            db.close()
            try {
                deleteSidecars(dbFile)
                importedDb.copyTo(dbFile, overwrite = true)
                deleteSidecars(dbFile)

                val picturesRoot = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                    ?: context.filesDir
                val currentImages = File(picturesRoot, "sightings")
                val importedImages = File(temp, "images/sightings")
                currentImages.deleteRecursively()
                currentImages.mkdirs()
                if (importedImages.exists()) {
                    importedImages.copyRecursively(currentImages, overwrite = true)
                }
                repairImagePaths(dbFile, currentImages)

                File(temp, "files/datastore/saudiplate_settings.preferences_pb").takeIf { it.exists() }
                    ?.copyTo(
                        File(context.filesDir, "datastore/saudiplate_settings.preferences_pb"),
                        overwrite = true,
                    )
                File(temp, "shared_prefs/camera_orientation.xml").takeIf { it.exists() }
                    ?.copyTo(
                        File(context.applicationInfo.dataDir, "shared_prefs/camera_orientation.xml"),
                        overwrite = true,
                    )
                safety.delete()
            } catch (error: Throwable) {
                // Put the old database back so a failed restore does not brick
                // the app; the caller restarts the process afterwards.
                runCatching {
                    if (safety.exists()) safety.copyTo(dbFile, overwrite = true)
                }
                return@withContext ImportResult(
                    false,
                    "فشل الاستيراد: ${error.message ?: "خطأ غير معروف"}",
                    needsRestart = true,
                )
            }
            ImportResult(true, needsRestart = true)
        } catch (error: Throwable) {
            ImportResult(false, error.message ?: "تعذر استيراد النسخة الاحتياطية")
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun databaseVersion(file: File): Int = runCatching {
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            .use { database ->
                database.rawQuery("PRAGMA user_version", null).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else 0
                }
            }
    }.getOrDefault(0)

    /**
     * The database stores absolute JPEG paths. A restore from another device or
     * another build flavour has a different external-files root, so rewrite the
     * paths to the current images folder using the file name.
     */
    private fun repairImagePaths(dbFile: File, imagesDir: File) {
        if (!imagesDir.exists()) return
        runCatching {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
                .use { database ->
                    val rows = mutableListOf<Triple<Long, String?, String?>>()
                    database.rawQuery(
                        "SELECT id, fullImagePath, plateImagePath FROM sightings",
                        null,
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            rows.add(
                                Triple(
                                    cursor.getLong(0),
                                    cursor.getString(1),
                                    cursor.getString(2),
                                ),
                            )
                        }
                    }
                    val update = database.compileStatement(
                        "UPDATE sightings SET fullImagePath = ?, plateImagePath = ? WHERE id = ?",
                    )
                    for ((id, full, plate) in rows) {
                        update.bindString(1, resolvePath(full, imagesDir))
                        update.bindString(2, resolvePath(plate, imagesDir))
                        update.bindLong(3, id)
                        update.executeUpdateDelete()
                    }
                    update.close()
                }
        }
    }

    private fun resolvePath(path: String?, imagesDir: File): String? {
        if (path.isNullOrBlank()) return null
        val name = File(path).name
        val candidate = File(imagesDir, name)
        return if (candidate.exists()) candidate.absolutePath else path
    }

    private fun deleteSidecars(dbFile: File) {
        File(dbFile.path + "-wal").delete()
        File(dbFile.path + "-shm").delete()
        File(dbFile.path + "-journal").delete()
    }

    private fun addFile(zip: ZipOutputStream, file: File, entryName: String) {
        if (!file.exists() || !file.isFile) return
        zip.putNextEntry(ZipEntry(entryName))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun addTree(zip: ZipOutputStream, root: File, baseEntry: String) {
        if (!root.exists()) return
        root.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.relativeTo(root).invariantSeparatorsPath
            addFile(zip, file, "$baseEntry/$relative")
        }
    }
}
