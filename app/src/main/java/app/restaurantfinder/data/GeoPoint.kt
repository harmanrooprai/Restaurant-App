package app.restaurantfinder.data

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

/**
 * What the map should draw right now: the nearest [MapMarkers.limit] venues to the centre
 * of the view, plus the true total so the UI can say how many are hidden.
 */
data class MapMarkers(
    val visible: List<Restaurant>,
    val total: Int
) {
    val isCapped: Boolean get() = total > visible.size

    companion object {
        /**
         * osmdroid draws one overlay object per marker, and a 2 km search already returns
         * ~1,770 venues, so everything is drawn only when there is little enough to stay
         * responsive. Sorting by distance means the cap keeps what is under the user's
         * view rather than an arbitrary slice.
         */
        const val LIMIT = 300

        fun nearestTo(
            centre: GeoPoint?,
            venues: List<Restaurant>,
            limit: Int = LIMIT
        ): MapMarkers {
            // Dropped before anything is counted, so `total` means "venues this map
            // could show" and isCapped doesn't claim a venue is hidden when it simply
            // has nowhere to be drawn. A venue imported from a shared link that no
            // lookup could place used to be stored at 0,0 and drawn as a pin in the
            // Gulf of Guinea, because everything is drawn when there are fewer than
            // LIMIT of them.
            val locatable = venues.filter { it.hasLocation }
            if (locatable.size <= limit) return MapMarkers(locatable, locatable.size)

            // With nowhere to measure from, any subset is as good as another.
            val ordered = if (centre == null) {
                locatable
            } else {
                locatable.sortedBy {
                    GeoUtils.distanceMeters(centre, it.latitude, it.longitude)
                }
            }
            return MapMarkers(ordered.take(limit), locatable.size)
        }
    }
}

/**
 * Where the map is looking.
 *
 * Held outside the map composable because navigating to a restaurant disposes it, and
 * anything remembered there dies with it - which is why the map used to snap back to its
 * default view every time you opened a place and came back.
 */
data class MapCamera(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double
) {
    val centre: GeoPoint get() = GeoPoint(latitude, longitude)

    /** Re-aims at a venue without disturbing how far in the user had zoomed. */
    fun centredOn(latitude: Double, longitude: Double): MapCamera =
        copy(latitude = latitude, longitude = longitude)

    companion object {
        const val DEFAULT_ZOOM = 16.5
    }
}
