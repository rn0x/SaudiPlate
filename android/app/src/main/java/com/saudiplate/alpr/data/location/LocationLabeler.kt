package com.saudiplate.alpr.data.location

import android.content.Context
import android.location.Geocoder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves coordinates to a city/country label and caches the result locally.
 *
 * The bundled [LocalGeoDatabase] is used first, so labels work with no network
 * at all. The platform geocoder is only a fallback for the rare place the
 * offline extract cannot name. The label is persisted on each sighting by
 * [com.saudiplate.alpr.data.repo.SightingRepository], so records and the share
 * card never need a lookup later.
 */
@Singleton
class LocationLabeler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val localGeo: LocalGeoDatabase,
) {
    data class Label(val city: String?, val country: String?)

    private val cache = object : LinkedHashMap<String, Label>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Label>?): Boolean =
            size > 256
    }

    suspend fun label(latitude: Double, longitude: Double): Label = withContext(Dispatchers.IO) {
        // ~11 m precision is enough for a city label and avoids repeated
        // lookups for every frame of the same vehicle.
        val key = String.format(Locale.US, "%.4f,%.4f", latitude, longitude)
        synchronized(cache) { cache[key] }?.let { return@withContext it }

        val offline = try {
            localGeo.label(latitude, longitude)
        } catch (_: Throwable) {
            LocalGeoDatabase.Label(null, null)
        }

        val result = if (!offline.city.isNullOrBlank() && !offline.country.isNullOrBlank()) {
            Label(offline.city, offline.country)
        } else {
            val geocoded = platformLabel(latitude, longitude)
            Label(
                city = offline.city?.takeIf { it.isNotBlank() }
                    ?: geocoded.city,
                country = offline.country?.takeIf { it.isNotBlank() }
                    ?: geocoded.country,
            )
        }
        synchronized(cache) { cache[key] = result }
        result
    }

    private fun platformLabel(latitude: Double, longitude: Double): Label {
        return try {
            if (!Geocoder.isPresent()) {
                Label(null, null)
            } else {
                val geocoder = Geocoder(context, Locale("ar", "SA"))
                @Suppress("DEPRECATION")
                val address = geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
                val city = address?.locality
                    ?: address?.subAdminArea
                    ?: address?.adminArea
                val country = address?.countryName
                Label(city?.takeIf { it.isNotBlank() }, country?.takeIf { it.isNotBlank() })
            }
        } catch (_: Throwable) {
            Label(null, null)
        }
    }
}
