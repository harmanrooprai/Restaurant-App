package com.harman.restaurantfinderplus.data

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A plain latitude/longitude pair, free of any Android framework types. */
data class GeoPoint(
    val latitude: Double,
    val longitude: Double
)

/** A geocoded location - somewhere you can search that isn't where you're standing. */
data class Place(
    val name: String,
    val displayName: String,
    val latitude: Double,
    val longitude: Double
)

object GeoUtils {

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /**
     * Great-circle distance via the haversine formula.
     *
     * Deliberately pure Kotlin rather than android.location.Location.distanceBetween, so
     * the sorting logic that depends on it stays unit-testable off-device. The two differ
     * by well under a percent at city scale, which cannot reorder a list meaningfully.
     */
    fun distanceMeters(from: GeoPoint, toLatitude: Double, toLongitude: Double): Double {
        val latDelta = Math.toRadians(toLatitude - from.latitude)
        val lonDelta = Math.toRadians(toLongitude - from.longitude)

        val a = sin(latDelta / 2).pow(2) +
            cos(Math.toRadians(from.latitude)) *
            cos(Math.toRadians(toLatitude)) *
            sin(lonDelta / 2).pow(2)

        return EARTH_RADIUS_METERS * 2 * atan2(sqrt(a), sqrt(1 - a))
    }
}
