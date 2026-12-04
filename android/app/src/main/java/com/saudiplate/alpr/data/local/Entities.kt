package com.saudiplate.alpr.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Locale

@Entity(
    tableName = "plates",
    indices = [
        Index(value = ["lastSeen"]),
        Index(value = ["sightingCount"]),
        Index(value = ["digits", "letters"]),
    ],
)
data class PlateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plateKey: String,
    val latin: String,
    val digits: String,
    val letters: String,
    val arabic: String,
    val firstSeen: Long,
    val lastSeen: Long,
    val sightingCount: Int = 0,
    val repeatCount: Int = 0,
    val bestConfidence: Float = 0f,
    val bestSightingId: Long? = null,
    val isWatchlisted: Boolean = false,
) {
    val displayArabic: String
        get() = arabic.ifBlank { latin }

    val shortTime: String
        get() = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(lastSeen)
}

@Entity(
    tableName = "sightings",
    foreignKeys = [
        ForeignKey(
            entity = PlateEntity::class,
            parentColumns = ["id"],
            childColumns = ["plateId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["plateId", "seenAt"]),
        Index(value = ["seenAt"]),
        Index(value = ["plateKey", "cameraSourceId", "seenAt"]),
        Index(value = ["cameraSourceId", "seenAt"]),
    ],
)
data class SightingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plateId: Long,
    val plateKey: String,
    val seenAt: Long,
    val cameraSourceId: Long?,
    val cameraName: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationAccuracy: Float? = null,
    val speed: Float? = null,
    val heading: Float? = null,
    val city: String? = null,
    val country: String? = null,
    val confidence: Float,
    val valid: Boolean,
    val reason: String,
    val fullImagePath: String? = null,
    val plateImagePath: String? = null,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val plateX1: Float? = null,
    val plateY1: Float? = null,
    val plateX2: Float? = null,
    val plateY2: Float? = null,
    val isDuplicate: Boolean = false,
    val duplicateOfId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val hasLocation: Boolean get() = latitude != null && longitude != null
}

@Entity(
    tableName = "camera_sources",
    indices = [Index(value = ["kind"])],
)
data class CameraSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: String,
    val url: String? = null,
    val username: String? = null,
    val enabled: Boolean = true,
    val lastConnectedAt: Long? = null,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "watchlist",
    indices = [Index(value = ["plateKey"], unique = true)],
)
data class WatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plateKey: String,
    val latin: String,
    val arabic: String,
    val label: String? = null,
    val notes: String? = null,
    val notifyEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val matchCount: Int = 0,
    val lastMatchedAt: Long? = null,
    val lastNotifiedAt: Long? = null,
)

@Entity(
    tableName = "alerts",
    foreignKeys = [
        ForeignKey(
            entity = WatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["watchlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SightingEntity::class,
            parentColumns = ["id"],
            childColumns = ["sightingId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["isRead", "createdAt"]),
        Index(value = ["watchlistId"]),
        Index(value = ["sightingId"]),
    ],
)
data class AlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val watchlistId: Long,
    val sightingId: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val notified: Boolean = false,
)

enum class SourceKind {
    PHONE,
    RTSP,
    MJPEG,
    SNAPSHOT,
    AUTO,
}
