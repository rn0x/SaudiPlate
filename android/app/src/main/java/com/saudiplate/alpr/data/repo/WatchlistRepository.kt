package com.saudiplate.alpr.data.repo

import androidx.room.withTransaction
import com.saudiplate.alpr.data.local.AlertEntity
import com.saudiplate.alpr.data.local.AlprDatabase
import com.saudiplate.alpr.data.local.WatchEntity
import com.saudiplate.alpr.domain.PlateNormalizer
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WatchlistRepository @Inject constructor(
    private val db: AlprDatabase,
) {
    data class AddResult(
        val success: Boolean,
        val watch: WatchEntity? = null,
        val error: String? = null,
    )

    fun observeAll(): Flow<List<WatchEntity>> = db.watchDao().observeAll()
    suspend fun watchFor(key: String): WatchEntity? = db.watchDao().findByKey(key)
    fun observeCount(): Flow<Int> = db.watchDao().observeCount()
    fun observeUnreadAlerts(): Flow<Int> = db.alertDao().observeUnreadCount()
    fun observeAlerts(limit: Int = 100): Flow<List<AlertEntity>> =
        db.alertDao().observeRecent(limit)

    suspend fun add(rawPlate: String, label: String?, notes: String?): AddResult {
        val normalized = PlateNormalizer.normalize(rawPlate)
        if (!normalized.valid) {
            return AddResult(false, error = normalized.error ?: "رقم لوحة غير صالح")
        }
        val existing = db.watchDao().findByKey(normalized.key)
        if (existing != null) {
            return AddResult(false, existing, "هذه اللوحة موجودة بالفعل في قائمة المراقبة")
        }
        val watch = WatchEntity(
            plateKey = normalized.key,
            latin = normalized.latin,
            arabic = normalized.arabic,
            label = label?.trim()?.takeIf { it.isNotBlank() },
            notes = notes?.trim()?.takeIf { it.isNotBlank() },
        )
        val id = db.withTransaction {
            val inserted = db.watchDao().insert(watch)
            db.plateDao().setWatchlisted(normalized.key, true)
            inserted
        }
        return AddResult(true, watch.copy(id = id))
    }

    suspend fun addFromDetection(latin: String, arabic: String, label: String? = null): AddResult {
        val normalized = PlateNormalizer.normalize(latin)
        if (!normalized.valid) {
            return AddResult(false, error = normalized.error ?: "رقم لوحة غير صالح")
        }
        val existing = db.watchDao().findByKey(normalized.key)
        if (existing != null) {
            // Never REPLACE an existing row: that would erase its alert and
            // match history. Reuse the watch entry instead.
            db.plateDao().setWatchlisted(normalized.key, true)
            return AddResult(false, existing, "هذه اللوحة موجودة بالفعل في قائمة المراقبة")
        }
        val watch = WatchEntity(
            plateKey = normalized.key,
            latin = normalized.latin,
            arabic = arabic.ifBlank { normalized.arabic },
            label = label?.trim()?.takeIf { it.isNotBlank() },
        )
        val id = db.withTransaction {
            val inserted = db.watchDao().insert(watch)
            db.plateDao().setWatchlisted(normalized.key, true)
            inserted
        }
        return AddResult(true, watch.copy(id = id))
    }

    suspend fun remove(id: Long) {
        db.withTransaction {
            val watch = db.watchDao().getById(id)
            db.watchDao().deleteById(id)
            if (watch != null) db.plateDao().setWatchlisted(watch.plateKey, false)
        }
    }

    suspend fun setNotifyEnabled(id: Long, enabled: Boolean) {
        db.watchDao().setNotifyEnabled(id, enabled)
    }

    suspend fun markAlertsRead() {
        db.alertDao().markAllRead()
    }
}
