package com.saudiplate.alpr.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchDao {
    @Query("SELECT * FROM watchlist ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<WatchEntity>>

    @Query("SELECT * FROM watchlist WHERE plateKey = :key LIMIT 1")
    suspend fun findByKey(key: String): WatchEntity?

    @Query("SELECT * FROM watchlist WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): WatchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(watch: WatchEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(watch: WatchEntity)

    @Delete
    suspend fun delete(watch: WatchEntity)

    @Query("DELETE FROM watchlist WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE watchlist SET notifyEnabled = :enabled WHERE id = :id")
    suspend fun setNotifyEnabled(id: Long, enabled: Boolean)

    @Query(
        """
        UPDATE watchlist SET
            matchCount = matchCount + 1,
            lastMatchedAt = :time,
            lastNotifiedAt = CASE WHEN :notified THEN :time ELSE lastNotifiedAt END
        WHERE id = :id
        """,
    )
    suspend fun recordMatch(id: Long, time: Long, notified: Boolean)

    @Query("SELECT COUNT(*) FROM watchlist")
    fun observeCount(): Flow<Int>
}
