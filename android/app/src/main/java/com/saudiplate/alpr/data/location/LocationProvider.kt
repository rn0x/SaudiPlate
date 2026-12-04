package com.saudiplate.alpr.data.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

data class LocationInfo(
    val latitude: Double,
    val longitude: Double,
    val accuracy: Float?,
    val speed: Float?,
    val heading: Float?,
    val time: Long,
)

@Singleton
class LocationProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val manager: LocationManager?
        get() = context.getSystemService(LocationManager::class.java)

    @Volatile
    private var cached: LocationInfo? = null

    fun hasPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    /** Fast, non-blocking cached location. */
    fun lastKnown(): LocationInfo? {
        if (!hasPermission()) return null
        val lm = manager ?: return cached
        val now = System.currentTimeMillis()
        val candidates = buildList {
            for (provider in listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER,
            )) {
                try {
                    lm.getLastKnownLocation(provider)?.let { add(it) }
                } catch (_: SecurityException) {
                } catch (_: Throwable) {
                }
            }
        }
        val best = candidates.minByOrNull { score(it, now) }
        if (best != null) {
            cached = best.toInfo()
            return cached
        }
        // A fresh fix obtained through current() is better than nothing when
        // the platform has already discarded its last-known locations.
        return cached
    }

    /**
     * Prefer a recent and accurate fix instead of simply the newest row.
     * A 20 m GPS fix a few seconds old is much better than a 1 km network fix
     * reported one second ago.
     */
    private fun score(location: Location, now: Long): Float {
        val accuracy = if (location.hasAccuracy()) location.accuracy else 5000f
        val ageSeconds = ((now - location.time).coerceAtLeast(0L) / 1000f)
        val providerBonus = if (location.provider == LocationManager.GPS_PROVIDER) -25f else 0f
        return accuracy + ageSeconds * 4f + providerBonus
    }

    /**
     * Return a usable location. A recent accurate cached fix is reused;
     * otherwise one short high-accuracy request is made. Never throws and
     * returns null when permission is missing or the provider is disabled.
     *
     * @param forceFresh request a new fix even when the cached one is recent.
     */
    suspend fun current(timeoutMs: Long = 2500, forceFresh: Boolean = false): LocationInfo? {
        if (!hasPermission()) return null
        val cachedInfo = cached ?: lastKnown()
        val age = cachedInfo?.let { System.currentTimeMillis() - it.time } ?: Long.MAX_VALUE
        val accurateEnough = cachedInfo?.accuracy == null || cachedInfo.accuracy <= 50f
        if (!forceFresh && cachedInfo != null && age in 0L..15_000L && accurateEnough) {
            return cachedInfo
        }
        val fresh = withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) {
                if (!hasPermission()) return@withContext null
                val lm = manager ?: return@withContext null
                val provider = when {
                    isEnabled(lm, LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                    isEnabled(lm, LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                    else -> return@withContext null
                }
                suspendCancellableCoroutine<LocationInfo?> { cont ->
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            try {
                                lm.removeUpdates(this)
                            } catch (_: Throwable) {
                            }
                            if (cont.isActive) cont.resume(location.toInfo())
                        }

                        override fun onProviderDisabled(provider: String) {
                            try {
                                lm.removeUpdates(this)
                            } catch (_: Throwable) {
                            }
                            if (cont.isActive) cont.resume(null)
                        }

                        override fun onProviderEnabled(provider: String) = Unit
                        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                    }
                    try {
                        lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                    } catch (_: SecurityException) {
                        if (cont.isActive) cont.resume(null)
                        return@suspendCancellableCoroutine
                    } catch (_: Throwable) {
                        if (cont.isActive) cont.resume(null)
                        return@suspendCancellableCoroutine
                    }
                    cont.invokeOnCancellation {
                        try {
                            lm.removeUpdates(listener)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
        if (fresh != null) {
            cached = fresh
            return fresh
        }
        return cachedInfo ?: lastKnown()
    }

    private fun isEnabled(lm: LocationManager, provider: String): Boolean =
        try {
            lm.isProviderEnabled(provider)
        } catch (_: Throwable) {
            false
        }

    private fun Location.toInfo() = LocationInfo(
        latitude = latitude,
        longitude = longitude,
        accuracy = if (hasAccuracy()) accuracy else null,
        speed = if (hasSpeed()) speed else null,
        heading = if (hasBearing()) bearing else null,
        time = time,
    )
}
