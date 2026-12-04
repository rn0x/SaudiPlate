package com.saudiplate.alpr.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PlateDao {
    @Query(
        """
        SELECT p.*,
               s.plateImagePath AS latestPlatePath,
               s.fullImagePath AS latestFullPath,
               s.latitude AS latitude,
               s.longitude AS longitude,
               s.city AS city,
               s.country AS country,
               s.cameraName AS lastCameraName
        FROM plates p
        LEFT JOIN sightings s ON s.id = (
            SELECT id FROM sightings WHERE plateId = p.id ORDER BY seenAt DESC LIMIT 1
        )
        ORDER BY p.lastSeen DESC
        LIMIT :limit
        """,
    )
    fun observeRecent(limit: Int = 300): Flow<List<PlateSummary>>

    @Query(
        """
        SELECT p.*,
               s.plateImagePath AS latestPlatePath,
               s.fullImagePath AS latestFullPath,
               s.latitude AS latitude,
               s.longitude AS longitude,
               s.city AS city,
               s.country AS country,
               s.cameraName AS lastCameraName
        FROM plates p
        LEFT JOIN sightings s ON s.id = (
            SELECT id FROM sightings WHERE plateId = p.id ORDER BY seenAt DESC LIMIT 1
        )
        WHERE p.plateKey LIKE '%' || :query || '%'
           OR p.latin LIKE '%' || :query || '%'
           OR p.digits LIKE :query || '%'
           OR p.letters LIKE :query || '%'
        ORDER BY p.lastSeen DESC
        LIMIT :limit
        """,
    )
    fun search(query: String, limit: Int = 100): Flow<List<PlateSummary>>

    @Query("SELECT * FROM plates WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<PlateEntity?>

    @Query("SELECT * FROM plates WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PlateEntity?

    @Query("SELECT * FROM plates WHERE plateKey = :key LIMIT 1")
    suspend fun findByKey(key: String): PlateEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(plate: PlateEntity): Long

    @Query(
        """
        UPDATE plates SET
            lastSeen = :time,
            sightingCount = sightingCount + 1,
            bestConfidence = CASE WHEN :confidence > bestConfidence THEN :confidence ELSE bestConfidence END,
            bestSightingId = CASE WHEN :confidence >= bestConfidence THEN :sightingId ELSE bestSightingId END
        WHERE id = :id
        """,
    )
    suspend fun recordSighting(id: Long, time: Long, confidence: Float, sightingId: Long)

    @Query("UPDATE plates SET lastSeen = :time, repeatCount = repeatCount + 1 WHERE id = :id")
    suspend fun recordRepeat(id: Long, time: Long)

    @Query("UPDATE plates SET isWatchlisted = :watched WHERE plateKey = :key")
    suspend fun setWatchlisted(key: String, watched: Boolean)

    @Query("DELETE FROM plates WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM plates")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM plates")
    fun observeCount(): Flow<Int>

    @Query("SELECT id FROM plates")
    fun observeIds(): Flow<List<Long>>
}
