package com.saudiplate.alpr.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CameraDao {
    @Query("SELECT * FROM camera_sources ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<CameraSourceEntity>>

    @Query("SELECT * FROM camera_sources WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CameraSourceEntity?

    @Query("SELECT * FROM camera_sources WHERE url = :url LIMIT 1")
    suspend fun findByUrl(url: String): CameraSourceEntity?

    @Insert
    suspend fun insert(source: CameraSourceEntity): Long

    @Update
    suspend fun update(source: CameraSourceEntity)

    @Delete
    suspend fun delete(source: CameraSourceEntity)

    @Query(
        "UPDATE camera_sources SET lastConnectedAt = :time, lastError = :error WHERE id = :id",
    )
    suspend fun updateConnection(id: Long, time: Long, error: String?)
}
