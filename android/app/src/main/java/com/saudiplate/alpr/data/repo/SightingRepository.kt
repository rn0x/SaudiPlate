package com.saudiplate.alpr.data.repo

import android.graphics.Bitmap
import androidx.room.withTransaction
import com.saudiplate.alpr.data.image.ImageStore
import com.saudiplate.alpr.data.local.AlertEntity
import com.saudiplate.alpr.data.local.AlprDatabase
import com.saudiplate.alpr.data.local.PlateEntity
import com.saudiplate.alpr.data.local.SightingEntity
import com.saudiplate.alpr.data.local.WatchEntity
import com.saudiplate.alpr.data.location.LocationInfo
import com.saudiplate.alpr.data.location.LocationLabeler
import com.saudiplate.alpr.data.settings.AppSettings
import com.saudiplate.alpr.notifications.AlertSoundPlayer
import com.saudiplate.alpr.notifications.NotificationHelper
import com.saudiplate.sdk.PlateResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SightingRepository @Inject constructor(
    private val db: AlprDatabase,
    private val imageStore: ImageStore,
    private val notificationHelper: NotificationHelper,
    private val locationLabeler: LocationLabeler,
    private val alertSoundPlayer: AlertSoundPlayer,
) {
    data class Outcome(
        val plate: PlateEntity,
        val sightingId: Long?,
        val duplicate: Boolean,
        val watchMatch: WatchEntity? = null,
        val notified: Boolean = false,
    )

    suspend fun record(
        result: PlateResult,
        fullFrame: Bitmap?,
        crop: Bitmap?,
        cameraId: Long?,
        cameraName: String,
        location: LocationInfo?,
        settings: AppSettings,
    ): Outcome? = withContext(Dispatchers.IO) {
        val key = result.latin
        if (key.isBlank()) return@withContext null
        val now = System.currentTimeMillis()
        val plateDao = db.plateDao()
        val sightingDao = db.sightingDao()

        val watch = db.watchDao().findByKey(key)
        var plate = plateDao.findByKey(key)
        if (plate == null) {
            plateDao.insert(
                PlateEntity(
                    plateKey = key,
                    latin = key,
                    digits = result.digits,
                    letters = result.letters,
                    arabic = result.arabic,
                    firstSeen = now,
                    lastSeen = now,
                    bestConfidence = result.confidence,
                    isWatchlisted = watch != null,
                ),
            )
        } else if (plate.isWatchlisted != (watch != null)) {
            // Keep the denormalized flag in sync when a plate is added to the
            // watchlist before its first sighting, or removed between visits.
            plateDao.setWatchlisted(key, watch != null)
        }
        plate = plateDao.findByKey(key)
        val plateEntity = plate ?: return@withContext null

        val since = now - settings.cooldownSeconds.coerceAtLeast(0) * 1000L
        val recent = sightingDao.recentSighting(key, cameraId, since)
        if (recent != null) {
            db.withTransaction {
                plateDao.recordRepeat(plateEntity.id, now)
            }
            val refreshed = plateDao.findByKey(key) ?: plateEntity
            return@withContext Outcome(
                plate = refreshed,
                sightingId = recent.id,
                duplicate = true,
            )
        }

        // Resolve and persist a city/country label once per new sighting. This
        // keeps records and PDF reports fast and fully local afterwards.
        val label = if (location != null) {
            try {
                locationLabeler.label(location.latitude, location.longitude)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }

        val saved = try {
            imageStore.save(
                full = fullFrame,
                plate = crop,
                saveFull = settings.saveFullImage,
                savePlate = settings.savePlateImage,
            )
        } catch (_: Throwable) {
            ImageStore.SavedImages(null, null)
        }

        val sighting = SightingEntity(
            plateId = plateEntity.id,
            plateKey = key,
            seenAt = now,
            cameraSourceId = cameraId,
            cameraName = cameraName,
            latitude = location?.latitude,
            longitude = location?.longitude,
            locationAccuracy = location?.accuracy,
            speed = location?.speed,
            heading = location?.heading,
            city = label?.city,
            country = label?.country,
            confidence = result.confidence,
            valid = result.valid,
            reason = result.reason,
            fullImagePath = saved.fullPath,
            plateImagePath = saved.platePath,
            imageWidth = fullFrame?.width,
            imageHeight = fullFrame?.height,
            createdAt = now,
        )

        val sightingId = try {
            db.withTransaction {
                val id = sightingDao.insert(sighting)
                plateDao.recordSighting(plateEntity.id, now, result.confidence, id)
                id
            }
        } catch (error: Throwable) {
            imageStore.deleteSightingFiles(saved.fullPath, saved.platePath)
            throw error
        }

        val refreshed = plateDao.findByKey(key) ?: plateEntity
        var notified = false
        if (watch != null) {
            val canNotify = watch.notifyEnabled && settings.watchlistNotifications &&
                (watch.lastNotifiedAt == null ||
                    now - watch.lastNotifiedAt >= settings.notificationCooldownSeconds * 1000L)
            if (canNotify) {
                try {
                    val storedSighting = sighting.copy(id = sightingId)
                    db.withTransaction {
                        db.alertDao().insert(
                            AlertEntity(
                                watchlistId = watch.id,
                                sightingId = sightingId,
                                createdAt = now,
                                notified = true,
                            ),
                        )
                        db.watchDao().recordMatch(watch.id, now, true)
                    }
                    val posted = notificationHelper.watchlistNotification(
                        watch = watch.copy(lastMatchedAt = now, lastNotifiedAt = now),
                        plate = refreshed,
                        sighting = storedSighting,
                        image = crop,
                        settings = settings,
                    )
                    // The notification channel already uses the alarm sound.
                    // Only play the in-app fallback when no notification could
                    // be posted (for example POST_NOTIFICATIONS was denied).
                    if (!posted && settings.notifySound) alertSoundPlayer.play()
                    notified = true
                } catch (_: Throwable) {
                    // A failed notification must not lose the sighting.
                }
            } else {
                try {
                    db.watchDao().recordMatch(watch.id, now, false)
                } catch (_: Throwable) {
                }
            }
        }

        Outcome(
            plate = refreshed,
            sightingId = sightingId,
            duplicate = false,
            watchMatch = watch,
            notified = notified,
        )
    }

    suspend fun deletePlate(plateId: Long) = withContext(Dispatchers.IO) {
        val sightings = db.sightingDao().allForPlate(plateId)
        for (sighting in sightings) {
            imageStore.deleteSightingFiles(sighting.fullImagePath, sighting.plateImagePath)
        }
        db.plateDao().delete(plateId)
    }

    suspend fun clearAllRecords() = withContext(Dispatchers.IO) {
        db.sightingDao().allSightings().forEach { sighting ->
            imageStore.deleteSightingFiles(sighting.fullImagePath, sighting.plateImagePath)
        }
        db.withTransaction { db.plateDao().deleteAll() }
        imageStore.deleteEverything()
    }

    suspend fun applyRetention(days: Int): Int = withContext(Dispatchers.IO) {
        if (days <= 0) return@withContext 0
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        val old = db.sightingDao().olderThan(cutoff)
        for (sighting in old) {
            imageStore.deleteSightingFiles(sighting.fullImagePath, sighting.plateImagePath)
        }
        val deleted = db.sightingDao().deleteOlderThan(cutoff)
        // Also remove files that are no longer referenced.
        imageStore.deleteOlderThan(cutoff)
        deleted
    }

    /**
     * Fills city/country on sightings created before the offline geo database
     * existed (or while it was unavailable). Safe to call on every launch: the
     * query only returns rows that have never been attempted.
     */
    suspend fun backfillLabels(batchSize: Int = 100): Int = withContext(Dispatchers.IO) {
        var updated = 0
        while (true) {
            val rows = db.sightingDao().missingLabels(batchSize)
            if (rows.isEmpty()) break
            var resolvedAny = false
            for (row in rows) {
                val latitude = row.latitude ?: continue
                val longitude = row.longitude ?: continue
                val label = try {
                    locationLabeler.label(latitude, longitude)
                } catch (_: Throwable) {
                    null
                }
                if (label != null && (!label.city.isNullOrBlank() || !label.country.isNullOrBlank())) {
                    db.sightingDao().updateLabel(row.id, label.city, label.country)
                    resolvedAny = true
                    updated++
                } else {
                    // Mark the row as attempted so it is not retried forever.
                    db.sightingDao().updateLabel(row.id, "", "")
                }
            }
            if (!resolvedAny) break
        }
        updated
    }
}
