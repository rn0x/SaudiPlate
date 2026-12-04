package com.saudiplate.alpr.data.location

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.cos

/**
 * Fully offline reverse geocoding backed by a bundled GeoNames extract
 * (~34k cities + Arabic country names). The dataset is loaded once and kept in
 * memory; a lookup is a cheap bounding-box scan, so it is safe to call while a
 * sighting is being saved even when the phone has no internet connection.
 */
@Singleton
class LocalGeoDatabase @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class Label(val city: String?, val country: String?)

    private data class City(
        val latitude: Double,
        val longitude: Double,
        val population: Int,
        val countryCode: String,
        val admin1: String,
        val arabicName: String,
        val englishName: String,
    )

    @Volatile
    private var cities: List<City>? = null

    @Volatile
    private var countries: Map<String, String> = emptyMap()

    private val loadLock = Any()

    fun label(latitude: Double, longitude: Double): Label {
        ensureLoaded()
        val list = cities ?: return Label(null, null)
        if (list.isEmpty()) return Label(null, null)

        val best = nearest(list, latitude, longitude)
            ?: return Label(null, null)
        val cityName = best.arabicName.ifBlank { best.englishName }
        val country = countries[best.countryCode]?.takeIf { it.isNotBlank() }
        return Label(
            city = cityName.ifBlank { null },
            country = country,
        )
    }

    fun countryName(code: String): String? =
        countries[code.uppercase(Locale.US)]?.takeIf { it.isNotBlank() }

    private fun nearest(list: List<City>, latitude: Double, longitude: Double): City? {
        // ~222 km box. Nearly every sighting falls inside it, so the common
        // path only touches a small fraction of the 34k rows.
        val latDelta = 2.0
        val lonDelta = (2.0 / cos(Math.toRadians(latitude)).coerceAtLeast(0.2))
        var best: City? = null
        var bestDistance = Double.MAX_VALUE
        for (city in list) {
            if (abs(city.latitude - latitude) > latDelta) continue
            if (abs(city.longitude - longitude) > lonDelta) continue
            val distance = squaredDistance(city, latitude, longitude)
            if (distance < bestDistance) {
                bestDistance = distance
                best = city
            }
        }
        if (best != null) return best

        // Remote area (desert, sea, border): scan the full dataset. This is
        // rare and still only a few milliseconds.
        for (city in list) {
            val distance = squaredDistance(city, latitude, longitude)
            if (distance < bestDistance) {
                bestDistance = distance
                best = city
            }
        }
        return best
    }

    private fun squaredDistance(city: City, latitude: Double, longitude: Double): Double {
        val dLat = city.latitude - latitude
        val dLon = (city.longitude - longitude) *
            cos(Math.toRadians(latitude)).coerceAtLeast(0.2)
        return dLat * dLat + dLon * dLon
    }

    private fun ensureLoaded() {
        if (cities != null) return
        synchronized(loadLock) {
            if (cities != null) return

            var loadedCountries = emptyMap<String, String>()
            try {
                context.assets.open("geo/countries.tsv").bufferedReader().useLines { lines ->
                    val map = HashMap<String, String>(300)
                    lines.forEach { line ->
                        val parts = line.split('\t')
                        if (parts.size >= 2 && parts[0].isNotBlank()) {
                            map[parts[0]] = parts[1]
                        }
                    }
                    loadedCountries = map
                }
            } catch (_: Throwable) {
            }

            val loaded = ArrayList<City>(35_000)
            try {
                context.assets.open("geo/cities.tsv").bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val parts = line.split('\t')
                        if (parts.size < 7) return@forEach
                        val lat = parts[0].toDoubleOrNull() ?: return@forEach
                        val lon = parts[1].toDoubleOrNull() ?: return@forEach
                        loaded.add(
                            City(
                                latitude = lat,
                                longitude = lon,
                                population = parts[2].toIntOrNull() ?: 0,
                                countryCode = parts[3],
                                admin1 = parts[4],
                                arabicName = parts[5],
                                englishName = parts[6],
                            ),
                        )
                    }
                }
            } catch (_: Throwable) {
            }

            countries = loadedCountries
            cities = loaded
        }
    }
}
