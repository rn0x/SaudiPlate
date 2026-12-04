package com.saudiplate.alpr.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SightingDao {
    @Insert
    suspend fun insert(sighting: SightingEntity): Long

    @Query("SELECT * FROM sightings WHERE plateId = :plateId ORDER BY seenAt DESC")
    fun observeForPlate(plateId: Long): Flow<List<SightingEntity>>

    @Query("SELECT * FROM sightings WHERE plateId = :plateId ORDER BY seenAt DESC LIMIT 1")
    suspend fun latestForPlate(plateId: Long): SightingEntity?

    @Query("SELECT * FROM sightings WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<SightingEntity?>

    @Query("SELECT * FROM sightings ORDER BY seenAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<SightingEntity>>

    @Query(
        """
        SELECT * FROM sightings
        WHERE plateKey = :plateKey
          AND ((:cameraId IS NULL AND cameraSourceId IS NULL) OR cameraSourceId = :cameraId)
          AND seenAt >= :since
          AND isDuplicate = 0
        ORDER BY seenAt DESC
        LIMIT 1
        """,
    )
    suspend fun recentSighting(plateKey: String, cameraId: Long?, since: Long): SightingEntity?

    @Query("SELECT COUNT(*) FROM sightings WHERE seenAt >= :startOfDay")
    fun observeCountSince(startOfDay: Long): Flow<Int>

    @Query("SELECT * FROM sightings WHERE seenAt < :cutoff")
    suspend fun olderThan(cutoff: Long): List<SightingEntity>

    @Query("DELETE FROM sightings WHERE seenAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query("SELECT * FROM sightings WHERE plateId = :plateId")
    suspend fun allForPlate(plateId: Long): List<SightingEntity>

    @Query("SELECT * FROM sightings")
    suspend fun allSightings(): List<SightingEntity>

    @Query(
        "SELECT * FROM sightings WHERE city IS NULL AND latitude IS NOT NULL LIMIT :limit",
    )
    suspend fun missingLabels(limit: Int): List<SightingEntity>

    @Query("UPDATE sightings SET city = :city, country = :country WHERE id = :id")
    suspend fun updateLabel(id: Long, city: String?, country: String?)
}
