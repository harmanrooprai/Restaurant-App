package com.harman.restaurantfinderplus.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Wraps the platform LocationManager instead of Play Services' FusedLocationProvider.
 * Play Services would be more accurate, but it drags in a Google dependency and doesn't
 * exist on de-Googled devices - and for "restaurants within a few km" a coarse fix is
 * plenty.
 */
class DeviceLocationProvider(private val context: Context) {

    private val locationManager: LocationManager? =
        ContextCompat.getSystemService(context, LocationManager::class.java)

    fun hasPermission(): Boolean =
        PERMISSIONS.any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    /**
     * Returns the device's location, or null if it can't be determined. Prefers a recent
     * cached fix so the common case costs nothing, and only powers up a provider when
     * the cache is stale or empty.
     */
    suspend fun currentLocation(): Location? {
        if (!hasPermission()) return null
        val manager = locationManager ?: return null

        val cached = lastKnownLocation(manager)
        if (cached != null && System.currentTimeMillis() - cached.time < FRESH_FIX_WINDOW_MS) {
            return cached
        }

        return requestSingleFix(manager) ?: cached
    }

    private fun lastKnownLocation(manager: LocationManager): Location? =
        PROVIDERS.mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }.maxByOrNull { it.time }

    private suspend fun requestSingleFix(manager: LocationManager): Location? {
        val provider = PROVIDERS.firstOrNull { candidate ->
            runCatching { manager.isProviderEnabled(candidate) }.getOrDefault(false)
        } ?: return null

        return withTimeoutOrNull(FIX_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                // LocationListener's callbacks other than onLocationChanged only became
                // default methods in API 30. On API 26-29 the interface still declares
                // them abstract, so leaving them out would throw AbstractMethodError.
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { manager.removeUpdates(this) }
                        if (continuation.isActive) continuation.resume(location)
                    }

                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }

                val started = runCatching {
                    manager.requestLocationUpdates(
                        provider,
                        0L,
                        0f,
                        listener,
                        // Explicit Looper: without it this throws when called from a
                        // background dispatcher that has no prepared Looper.
                        Looper.getMainLooper()
                    )
                }.isSuccess

                if (!started) {
                    if (continuation.isActive) continuation.resume(null)
                    return@suspendCancellableCoroutine
                }

                continuation.invokeOnCancellation {
                    runCatching { manager.removeUpdates(listener) }
                }
            }
        }
    }

    companion object {
        val PERMISSIONS = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )

        private val PROVIDERS = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )

        private const val FRESH_FIX_WINDOW_MS = 5 * 60 * 1000L
        private const val FIX_TIMEOUT_MS = 20_000L
    }
}
