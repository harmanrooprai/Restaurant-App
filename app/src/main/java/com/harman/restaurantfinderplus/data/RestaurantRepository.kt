package com.harman.restaurantfinderplus.data

import android.location.Location
import androidx.room.withTransaction
import com.harman.restaurantfinderplus.data.remote.OsmMapper
import com.harman.restaurantfinderplus.data.remote.OverpassApi
import com.harman.restaurantfinderplus.data.remote.OverpassClient
import com.harman.restaurantfinderplus.data.remote.OverpassQueries
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Outcome of a live OSM refresh, so the UI can say something specific. */
sealed interface RefreshResult {
    data class Success(val added: Int, val updated: Int) : RefreshResult
    data object UsedCache : RefreshResult
    data object NoLocation : RefreshResult
    data class Failure(val message: String) : RefreshResult
}

/**
 * Sits between the ViewModel and the data sources. The ViewModel never learns whether a
 * restaurant came from the seeded sample set or from a live Overpass call - it just
 * observes Room, which is also what makes fetched results searchable offline.
 */
class RestaurantRepository(
    private val database: RestaurantDatabase,
    private val locationProvider: DeviceLocationProvider,
    private val api: OverpassApi = OverpassClient.api
) {
    private val dao: RestaurantDao = database.restaurantDao()

    private var lastRefresh: RefreshMarker? = null

    private val lastKnownLocationState = MutableStateFlow<GeoPoint?>(null)

    /**
     * The most recent device position, or null if it has never been resolved. Exposed as a
     * flow so distance sorting re-runs on its own once a fix arrives, rather than the UI
     * having to poll or re-request.
     */
    val lastKnownLocation: StateFlow<GeoPoint?> = lastKnownLocationState.asStateFlow()

    /** Resolves the device position and caches it. Returns null if unavailable. */
    suspend fun refreshLocation(): GeoPoint? {
        val location = locationProvider.currentLocation() ?: return null
        return GeoPoint(location.latitude, location.longitude)
            .also { lastKnownLocationState.value = it }
    }

    fun search(
        query: String = "",
        favoritesOnly: Boolean = false,
        visitedOnly: Boolean = false,
        cuisine: String = ""
    ): Flow<List<Restaurant>> = dao.search(query, favoritesOnly, visitedOnly, cuisine)

    fun getById(id: Long): Flow<Restaurant?> = dao.getById(id)

    fun getAllCuisines(): Flow<List<String>> = dao.getAllCuisines()

    suspend fun setFavorite(restaurant: Restaurant, isFavorite: Boolean) {
        dao.update(restaurant.copy(isFavorite = isFavorite))
    }

    suspend fun setVisited(restaurant: Restaurant, isVisited: Boolean) {
        dao.update(restaurant.copy(isVisited = isVisited))
    }

    suspend fun updateNote(restaurant: Restaurant, note: String) {
        dao.update(restaurant.copy(personalNote = note))
    }

    fun hasLocationPermission(): Boolean = locationProvider.hasPermission()

    /**
     * Fetches restaurants near the device and merges them into Room.
     *
     * Results are only ever added to the local database, never used to replace it, so
     * previously fetched places stay searchable when offline.
     */
    suspend fun refreshNearby(radiusMeters: Int = DEFAULT_RADIUS_METERS): RefreshResult {
        val origin = refreshLocation() ?: return RefreshResult.NoLocation
        return refreshAround(origin.latitude, origin.longitude, radiusMeters)
    }

    suspend fun refreshAround(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int = DEFAULT_RADIUS_METERS
    ): RefreshResult {
        if (isRedundant(latitude, longitude, radiusMeters)) return RefreshResult.UsedCache

        val response = try {
            api.query(
                OverpassClient.queryBody(
                    OverpassQueries.nearbyRestaurants(latitude, longitude, radiusMeters)
                )
            )
        } catch (e: Exception) {
            // Overpass returns HTML error pages and 429/504s under load, which surface as
            // parse or IO failures rather than anything structured worth branching on.
            return RefreshResult.Failure(e.message ?: "Could not reach OpenStreetMap")
        }

        val fetched = OsmMapper.toRestaurants(response)
        if (fetched.isEmpty()) {
            markRefreshed(latitude, longitude, radiusMeters)
            return RefreshResult.Success(added = 0, updated = 0)
        }

        val counts = upsert(fetched)
        markRefreshed(latitude, longitude, radiusMeters)
        return counts
    }

    /**
     * Splits the fetched batch into rows that already exist locally and genuinely new
     * ones, in a single transaction so a mid-way failure can't leave a partial import.
     */
    private suspend fun upsert(fetched: List<Restaurant>): RefreshResult.Success =
        database.withTransaction {
            val fetchedIds = fetched.mapNotNull { it.osmId }
            val existing = fetchedIds.chunked(SQLITE_VARIABLE_LIMIT)
                .flatMap { dao.existingOsmIds(it) }
                .toSet()

            val (toUpdate, toInsert) = fetched.partition { it.osmId in existing }

            toUpdate.forEach { restaurant ->
                dao.updateOsmFields(
                    osmId = restaurant.osmId ?: return@forEach,
                    name = restaurant.name,
                    cuisine = restaurant.cuisine,
                    address = restaurant.address,
                    latitude = restaurant.latitude,
                    longitude = restaurant.longitude
                )
            }
            dao.insertAll(toInsert)

            RefreshResult.Success(added = toInsert.size, updated = toUpdate.size)
        }

    /**
     * OSM asks clients not to hammer their servers. Re-querying the same neighbourhood
     * seconds later would return near-identical data, so serve the cached rows instead.
     *
     * Asking for a wider radius is never redundant - it covers ground the previous query
     * didn't reach. Narrowing is, because those rows are already in the database.
     */
    private fun isRedundant(latitude: Double, longitude: Double, radiusMeters: Int): Boolean {
        val previous = lastRefresh ?: return false
        if (System.currentTimeMillis() - previous.timestamp > MIN_REFRESH_INTERVAL_MS) return false
        if (radiusMeters > previous.radiusMeters) return false

        val distance = FloatArray(1)
        Location.distanceBetween(
            previous.latitude, previous.longitude, latitude, longitude, distance
        )
        return distance[0] < MIN_MOVE_METERS
    }

    private fun markRefreshed(latitude: Double, longitude: Double, radiusMeters: Int) {
        lastRefresh = RefreshMarker(latitude, longitude, radiusMeters, System.currentTimeMillis())
    }

    private data class RefreshMarker(
        val latitude: Double,
        val longitude: Double,
        val radiusMeters: Int,
        val timestamp: Long
    )

    companion object {
        const val DEFAULT_RADIUS_METERS = 2_000

        private const val MIN_REFRESH_INTERVAL_MS = 60_000L
        private const val MIN_MOVE_METERS = 250f

        // SQLite caps host parameters per statement, so IN clauses are chunked.
        private const val SQLITE_VARIABLE_LIMIT = 900
    }
}
