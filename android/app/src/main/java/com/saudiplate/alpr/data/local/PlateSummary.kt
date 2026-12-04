package com.saudiplate.alpr.data.local

import androidx.room.Embedded

data class PlateSummary(
    @Embedded val plate: PlateEntity,
    val latestPlatePath: String? = null,
    val latestFullPath: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val city: String? = null,
    val country: String? = null,
    val lastCameraName: String? = null,
)
