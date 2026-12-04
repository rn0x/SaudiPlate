package com.saudiplate.alpr.data.repo

import com.saudiplate.alpr.data.local.AlprDatabase
import com.saudiplate.alpr.data.local.PlateEntity
import com.saudiplate.alpr.data.local.PlateSummary
import com.saudiplate.alpr.data.local.SightingEntity
import com.saudiplate.alpr.domain.PlateNormalizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlateRepository @Inject constructor(
    private val db: AlprDatabase,
) {
    fun observePlates(query: String, limit: Int = 300): Flow<List<PlateSummary>> {
        val normalized = PlateNormalizer.searchKey(query)
        return if (normalized.isBlank() && query.isBlank()) {
            db.plateDao().observeRecent(limit)
        } else {
            db.plateDao().search(normalized.ifBlank { query }, limit)
        }
    }

    fun observePlate(id: Long): Flow<PlateEntity?> = db.plateDao().observeById(id)

    fun observeSightings(plateId: Long): Flow<List<SightingEntity>> =
        db.sightingDao().observeForPlate(plateId)

    fun observePlateCount(): Flow<Int> = db.plateDao().observeCount()

    fun observePlateIds(): Flow<List<Long>> = db.plateDao().observeIds()

    fun observeTodayCount(): Flow<Int> {
        val start = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        return db.sightingDao().observeCountSince(start)
    }

    fun isWatchlisted(key: String): Flow<Boolean> =
        db.watchDao().observeAll().map { list -> list.any { it.plateKey == key } }

    fun observeAllSightings(limit: Int = 100): Flow<List<SightingEntity>> =
        db.sightingDao().observeRecent(limit)
}
