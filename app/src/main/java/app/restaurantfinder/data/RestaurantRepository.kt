package app.restaurantfinder.data

import android.location.Location
import androidx.room.withTransaction
import app.restaurantfinder.data.remote.NominatimApi
import app.restaurantfinder.data.remote.NominatimClient
import app.restaurantfinder.data.remote.OsmMapper
import app.restaurantfinder.data.remote.OverpassApi
import app.restaurantfinder.data.remote.OverpassClient
import app.restaurantfinder.data.remote.OverpassQueries
import app.restaurantfinder.data.remote.OverpassResponse
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.math.cos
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

/** Outcome of geocoding free text into places. */
sealed interface PlaceSearchResult {
    data class Success(val places: List<Place>) : PlaceSearchResult
    data class Failure(val message: String) : PlaceSearchResult
}

/**
 * Sits between the ViewModel and the data sources. The ViewModel never learns whether a
 * restaurant came from the seeded sample set or from a live Overpass call - it just
 * observes Room, which is also what makes fetched results searchable offline.
 */
class RestaurantRepository(
    private val database: RestaurantDatabase,
    private val locationProvider: DeviceLocationProvider,
    private val api: OverpassApi = OverpassClient.api,
    private val nominatimApi: NominatimApi = NominatimClient.api
) {
    private val dao: RestaurantDao = database.restaurantDao()

    private var lastRefresh: RefreshMarker? = null

    private var lastPlaceSearchAt = 0L

    private val searchOriginState = MutableStateFlow<GeoPoint?>(null)

    /**
     * The point distances are measured from - your device when searching nearby, or the
     * geocoded centre when searching another area. Measuring from the searched area is
     * what makes distances useful when browsing somewhere you aren't: "800 m from central
     * Brooklyn" is meaningful, "5,600 km away" is not.
     *
     * Exposed as a flow so distance sorting re-runs on its own once an origin exists,
     * rather than the UI having to poll or re-request.
     */
    val searchOrigin: StateFlow<GeoPoint?> = searchOriginState.asStateFlow()

    /** Resolves the device position and adopts it as the search origin. */
    suspend fun refreshLocation(): GeoPoint? {
        val location = locationProvider.currentLocation() ?: return null
        return GeoPoint(location.latitude, location.longitude)
            .also { searchOriginState.value = it }
    }

    /**
     * Geocodes free text into candidate places via Nominatim.
     *
     * Nominatim's usage policy caps clients at one request per second and enforces it, so
     * this paces itself rather than trusting the UI to never fire two searches quickly.
     */
    suspend fun searchPlaces(query: String): PlaceSearchResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return PlaceSearchResult.Success(emptyList())

        throttleNominatim()

        return try {
            val results = nominatimApi.search(query = trimmed, format = "json", limit = 5)
            PlaceSearchResult.Success(NominatimClient.toPlaces(results))
        } catch (e: Exception) {
            PlaceSearchResult.Failure(describeNetworkFailure(e))
        }
    }

    /**
     * Fills in a missing address by reverse geocoding the restaurant's coordinates.
     *
     * Called when a restaurant is opened rather than for every fetched row: Nominatim's
     * policy caps clients at one request per second and forbids bulk geocoding, and a
     * single 2 km search can return ~889 restaurants. One lookup per place actually
     * viewed stays comfortably inside that, and the answer is cached permanently.
     */
    suspend fun resolveAddress(restaurant: Restaurant) {
        if (restaurant.address.isNotBlank() || restaurant.addressLookupFailed) return
        // Nothing to reverse geocode. The old code looked 0,0 up anyway, got no road back
        // from the middle of the Gulf of Guinea, and recorded a permanent dead end.
        if (!restaurant.hasLocation) return

        throttleNominatim()

        val response = try {
            nominatimApi.reverse(
                latitude = restaurant.latitude,
                longitude = restaurant.longitude,
                format = "json",
                zoom = NominatimClient.BUILDING_ZOOM
            )
        } catch (e: Exception) {
            // A dropped connection, a timeout and a rate-limit response are not evidence
            // that this place has no address. Returning without writing leaves the row
            // eligible for another attempt. The old code treated every exception as a
            // definitive "no address exists" and latched the flag for good, so one bad
            // moment on a flaky connection hid a venue's address for the life of the
            // install - and Nominatim's one-request-per-second cap, shared with place
            // search, makes bad moments easy to come by.
            return
        }

        val resolved = NominatimClient.toAddress(response)

        // Only an answer that came back with no road in it is a real dead end, and only
        // that records one - so somewhere with genuinely no addressable feature nearby
        // isn't looked up again on every reopen.
        dao.setAddress(
            id = restaurant.id,
            address = resolved.orEmpty(),
            failed = resolved.isNullOrBlank()
        )
    }

    /**
     * Tries an address lookup again after a previous one recorded a dead end.
     *
     * Clearing the flag and running the lookup have to happen together: [resolveAddress]
     * tests the flag on the object it is handed, so a stale copy would return instantly,
     * and the detail screen triggers its lookup off the restaurant id, so changing the
     * flag alone never re-triggers anything.
     */
    suspend fun retryAddress(restaurant: Restaurant) {
        if (!restaurant.hasLocation) return

        dao.clearAddressLookupFailure(restaurant.id)
        resolveAddress(restaurant.copy(addressLookupFailed = false))
    }

    private suspend fun throttleNominatim() {
        val since = System.currentTimeMillis() - lastPlaceSearchAt
        if (since < NOMINATIM_MIN_INTERVAL_MS) {
            delay(NOMINATIM_MIN_INTERVAL_MS - since)
        }
        lastPlaceSearchAt = System.currentTimeMillis()
    }

    fun search(
        query: String = "",
        favoritesOnly: Boolean = false,
        visitedOnly: Boolean = false,
        cuisine: String = "",
        venueType: String = "",
        collectionId: Long = 0,
        minRating: Int = 0,
        reviewer: String = ""
    ): Flow<List<Restaurant>> =
        dao.search(
            query = query,
            favoritesOnly = favoritesOnly,
            visitedOnly = visitedOnly,
            cuisine = cuisine,
            venueType = venueType,
            collectionId = collectionId,
            minRating = minRating,
            reviewer = reviewer
        )

    fun getById(id: Long): Flow<Restaurant?> = dao.getById(id)

    fun getAllCuisines(): Flow<List<String>> = dao.getAllCuisines()

    fun getAllVenueTypes(): Flow<List<String>> = dao.getAllVenueTypes()

    fun getAllCollections(): Flow<List<Collection>> = dao.getAllCollections()

    fun getCollectionsFor(restaurantId: Long): Flow<List<Collection>> =
        dao.getCollectionsFor(restaurantId)

    /**
     * Creates a collection, or returns the existing one with that name. Names are unique,
     * so typing an existing name adds to it rather than failing or silently duplicating.
     */
    suspend fun createCollection(name: String): Collection? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null

        dao.insertCollection(Collection(name = trimmed))
        return dao.findCollectionByName(trimmed)
    }

    suspend fun setInCollection(restaurantId: Long, collectionId: Long, member: Boolean) {
        if (member) {
            dao.addToCollection(RestaurantCollectionCrossRef(restaurantId, collectionId))
        } else {
            dao.removeFromCollection(restaurantId, collectionId)
        }
    }

    fun getCollectionsWithCounts(): Flow<List<CollectionWithCount>> =
        dao.getCollectionsWithCounts()

    fun getCollection(id: Long): Flow<Collection?> = dao.getCollection(id)

    suspend fun renameCollection(id: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) dao.renameCollection(id, trimmed)
    }

    suspend fun deleteCollection(id: Long) = dao.deleteCollection(id)

    /**
     * Copies a collection and everything in it, under a name that doesn't collide.
     *
     * Membership rows are duplicated rather than shared, so editing the copy leaves the
     * original alone - which is the point of making one.
     */
    suspend fun duplicateCollection(id: Long, sourceName: String): Collection? {
        val copy = createCollection(nextCopyName(sourceName)) ?: return null

        val members = dao.getRestaurantIdsIn(id)
        if (members.isNotEmpty()) {
            dao.addAllToCollection(
                members.map { RestaurantCollectionCrossRef(it, copy.id) }
            )
        }
        return copy
    }

    /**
     * "Date night" -> "Date night (copy)", then "(copy 2)" and so on. Collection names are
     * unique, so duplicating twice would otherwise silently fold into the first copy.
     */
    private suspend fun nextCopyName(sourceName: String): String {
        val first = "$sourceName (copy)"
        if (dao.countCollectionsNamed(first) == 0) return first

        var suffix = 2
        while (dao.countCollectionsNamed("$sourceName (copy $suffix)") > 0) suffix++
        return "$sourceName (copy $suffix)"
    }


    // --- friends' reviews --------------------------------------------------------------

    fun getFriendReviewsFor(restaurantId: Long): Flow<List<FriendReview>> =
        dao.getFriendReviewsFor(restaurantId)

    suspend fun deleteFriendReview(id: Long) = dao.deleteFriendReview(id)

    /** How finding a shared venue turned out, so the dialog can say something true. */
    sealed interface SharedVenueResult {
        /** The venue is in the database and the review is attached to it. */
        data class Saved(val restaurantId: Long, val located: Boolean) : SharedVenueResult

        /** Every lookup failed. [reason] is already phrased for a person to read. */
        data class Failed(val reason: String) : SharedVenueResult
    }

    /**
     * Saves a review that arrived by link, finding the venue first if it isn't known.
     *
     * [allowUnlocated] is what the dialog's "Save it anyway" passes: it keeps the
     * friend's opinion on a sparse row built from the link rather than discarding the
     * review because the network was down. Left false, a total lookup failure reports
     * back instead of quietly storing a placeholder, so the user gets to decide.
     */
    suspend fun saveSharedReview(
        shared: SharedReview,
        allowUnlocated: Boolean = false
    ): SharedVenueResult {
        val resolved = findSharedVenue(shared, allowUnlocated)
        if (resolved is SharedVenueResult.Failed) return resolved

        val saved = resolved as SharedVenueResult.Saved
        dao.upsertFriendReview(
            FriendReview(
                restaurantId = saved.restaurantId,
                reviewerName = shared.sender,
                rating = shared.rating,
                note = shared.note
            )
        )
        return saved
    }

    /**
     * Gets a shared venue into the database, escalating until something works.
     *
     * The venue may be one the recipient has never searched for - a different city, or
     * simply outside whatever radius they last used - so "not in the database" says
     * nothing about whether it exists. Each step costs more than the last, so each only
     * runs if the cheaper ones came up empty:
     *
     *  1. Already stored. Free, and the common case for somewhere you both know.
     *  2. Fetched from OSM by id. One small query, and exact when the link names the
     *     element type.
     *  3. Searched by name within 50 km. Catches a venue whose id has changed since the
     *     sender stored it, which happens when a mapper replaces a node with a building
     *     way.
     *  4. Built from the link alone, if the caller allows it.
     */
    private suspend fun findSharedVenue(
        shared: SharedReview,
        allowUnlocated: Boolean
    ): SharedVenueResult {
        dao.findByOsmId(shared.osmId)?.let {
            return SharedVenueResult.Saved(it.id, it.hasLocation)
        }

        var failureReason: String? = null

        // 2. By id, which is what the link is for.
        try {
            val response = api.query(
                OverpassClient.queryBody(
                    OverpassQueries.venueById(shared.osmId, shared.elementType)
                )
            )
            remarkFailure(response)?.let { failureReason = it.message }
            OsmMapper.toSharedVenue(
                response = response,
                osmId = shared.osmId,
                fallbackName = shared.name,
                fallbackAddress = shared.address,
                fallbackPoint = shared.point
            )?.let { return store(it) }
        } catch (e: Exception) {
            failureReason = describeNetworkFailure(e)
        }

        // 3. By name, in case the element was renumbered. This reuses the ordinary
        // wide-radius name search, so the venue also lands in the user's list the way any
        // searched-for place does.
        val byName = try {
            searchByName(shared.name, exact = true)
        } catch (e: Exception) {
            RefreshResult.Failure(describeNetworkFailure(e))
        }
        if (byName is RefreshResult.Failure) failureReason = failureReason ?: byName.message
        dao.findByOsmId(shared.osmId)?.let {
            return SharedVenueResult.Saved(it.id, it.hasLocation)
        }

        // 4. Nothing found anywhere. The link itself still holds a name, often an
        // address, and usually coordinates.
        if (!allowUnlocated) {
            return SharedVenueResult.Failed(
                failureReason ?: "Couldn't find this place on OpenStreetMap."
            )
        }

        val point = shared.point
        return store(
            Restaurant(
                osmId = shared.osmId,
                name = shared.name,
                cuisine = OsmMapper.UNKNOWN_CUISINE,
                address = shared.address,
                latitude = point?.latitude ?: 0.0,
                longitude = point?.longitude ?: 0.0,
                // Without coordinates the row is deliberately marked unlocated rather
                // than stored at 0,0 and left to be drawn in the Gulf of Guinea.
                hasLocation = point != null,
                osmType = when (shared.elementType) {
                    ReviewLink.TYPE_NODE -> "node"
                    ReviewLink.TYPE_WAY -> "way"
                    ReviewLink.TYPE_RELATION -> "relation"
                    else -> ""
                }
            )
        )
    }

    /**
     * Writes a freshly found shared venue, then fills in its address if OSM had none.
     *
     * insertAll/updateOsmFields rather than a whole-row update, matching [upsert]: the
     * row may already exist from a concurrent search, and a whole-row write would discard
     * a favorite, note or rating the user had already set on it.
     */
    private suspend fun store(venue: Restaurant): SharedVenueResult {
        val stored = database.withTransaction {
            if (dao.findByOsmId(venue.osmId ?: return@withTransaction null) != null) {
                dao.updateOsmFields(
                    osmId = venue.osmId,
                    name = venue.name,
                    cuisine = venue.cuisine,
                    address = venue.address,
                    latitude = venue.latitude,
                    longitude = venue.longitude,
                    osmType = venue.osmType
                )
            } else {
                dao.insertAll(listOf(venue))
            }
            dao.findByOsmId(venue.osmId)
        } ?: return SharedVenueResult.Failed("Couldn't save this place.")

        // Most OSM venues carry no address tags, and the recipient should not have to
        // open the place and wait to find that out.
        if (stored.address.isBlank() && stored.hasLocation) {
            resolveAddress(stored)
        }

        return SharedVenueResult.Saved(stored.id, stored.hasLocation)
    }
    suspend fun setFavorite(restaurant: Restaurant, isFavorite: Boolean) {
        dao.update(restaurant.copy(isFavorite = isFavorite))
    }

    suspend fun setVisited(restaurant: Restaurant, isVisited: Boolean) {
        dao.update(restaurant.copy(isVisited = isVisited))
    }

    suspend fun updateNote(restaurant: Restaurant, note: String) {
        dao.update(restaurant.copy(personalNote = note))
    }

    suspend fun setRating(restaurant: Restaurant, rating: Int) {
        dao.update(restaurant.copy(rating = rating.coerceIn(0, MAX_RATING)))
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

    /**
     * Finds restaurants by name over a wide radius, regardless of the last search area.
     *
     * [exact] trades reach for speed: an `=` match returns in seconds, the case-insensitive
     * regex takes about a minute. The UI runs the fast one first and only offers the slow
     * one if it finds nothing.
     */
    suspend fun searchByName(
        name: String,
        exact: Boolean,
        radiusMeters: Int = NAME_SEARCH_RADIUS_METERS
    ): RefreshResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return RefreshResult.Success(added = 0, updated = 0)

        val origin = searchOriginState.value ?: refreshLocation() ?: return RefreshResult.NoLocation

        val fetched = when (val outcome = if (exact) {
            fetchByExactName(trimmed, origin, radiusMeters)
        } else {
            fetchByPartialName(trimmed, origin, radiusMeters)
        }) {
            is NameSearchOutcome.Found -> outcome.restaurants
            is NameSearchOutcome.Failed -> return outcome.result
        }
        // Deliberately no isRedundant() guard and no searchOrigin update: this is a
        // different intent from "show me what's around here", and suppressing it because a
        // nearby search just ran from the same spot would look like the feature is broken.
        // Leaving the origin alone also keeps distances measured from the user, which is
        // what makes "which branch is nearest" answerable.
        return if (fetched.isEmpty()) {
            RefreshResult.Success(added = 0, updated = 0)
        } else {
            upsert(fetched)
        }
    }



    /**
     * Exact-name lookup via Overpass. An `=` match is index-backed and measured at 8.1s
     * across all venue types, and it returns full OSM tags, so cuisine and address come
     * back properly populated.
     */
    private suspend fun fetchByExactName(
        name: String,
        origin: GeoPoint,
        radiusMeters: Int
    ): NameSearchOutcome {
        val response = try {
            api.query(
                OverpassClient.queryBody(
                    OverpassQueries.restaurantsByName(
                        name = name,
                        latitude = origin.latitude,
                        longitude = origin.longitude,
                        radiusMeters = radiusMeters,
                        exact = true
                    )
                )
            )
        } catch (e: Exception) {
            return NameSearchOutcome.Failed(RefreshResult.Failure(describeNetworkFailure(e)))
        }

        remarkFailure(response)?.let { return NameSearchOutcome.Failed(it) }
        return NameSearchOutcome.Found(OsmMapper.toRestaurants(response))
    }

    /**
     * Partial-name lookup via Nominatim rather than Overpass.
     *
     * Overpass has no name index, so a case-insensitive regex has to read every venue in
     * range. Measured against the live API it timed out at every scale tried - 127.8s over
     * 50 km, 115.8s even at 10 km, and 141.5s when split by venue type - always returning
     * nothing. Nominatim answers the same search in about 0.6s because names are indexed.
     *
     * The trade is thinner data: cuisine is often absent, so these rows lean on the same
     * "Unknown" fallback and the existing reverse-geocode lookup for their address.
     */
    private suspend fun fetchByPartialName(
        name: String,
        origin: GeoPoint,
        radiusMeters: Int
    ): NameSearchOutcome {
        throttleNominatim()

        val results = try {
            nominatimApi.searchVenues(
                query = name,
                format = "json",
                limit = NOMINATIM_VENUE_LIMIT,
                bounded = 1,
                viewbox = viewboxAround(origin, radiusMeters),
                extratags = 1,
                addressDetails = 1
            )
        } catch (e: Exception) {
            return NameSearchOutcome.Failed(RefreshResult.Failure(describeNetworkFailure(e)))
        }

        return NameSearchOutcome.Found(NominatimClient.toVenues(results))
    }

    /**
     * A lon/lat box approximating a radius, in the west,north,east,south order Nominatim
     * expects. Longitude degrees shrink towards the poles, hence the cosine.
     */
    private fun viewboxAround(origin: GeoPoint, radiusMeters: Int): String {
        val latDelta = radiusMeters / METERS_PER_DEGREE_LAT
        val cosLat = cos(Math.toRadians(origin.latitude)).coerceAtLeast(0.01)
        val lonDelta = latDelta / cosLat

        val west = origin.longitude - lonDelta
        val east = origin.longitude + lonDelta
        val north = origin.latitude + latDelta
        val south = origin.latitude - latDelta
        return "$west,$north,$east,$south"
    }

    private sealed interface NameSearchOutcome {
        data class Found(val restaurants: List<Restaurant>) : NameSearchOutcome
        data class Failed(val result: RefreshResult) : NameSearchOutcome
    }
    /**
     * Overpass answers HTTP 200 with an empty result and a `remark` when it aborts a
     * query, so without this a timeout is indistinguishable from "nothing matched" - and
     * was being reported to the user as exactly that.
     */
    private fun remarkFailure(response: OverpassResponse): RefreshResult.Failure? {
        val remark = response.remark?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        return RefreshResult.Failure(
            if (remark.contains("timed out", ignoreCase = true)) {
                "That search was too heavy for OpenStreetMap to finish. Try a narrower " +
                    "range, or search for the exact name rather than a broad match."
            } else {
                "OpenStreetMap couldn't complete the search: $remark"
            }
        )
    }

    /**
     * Turns a network failure into something the user can act on.
     *
     * 429 and 504 must not share a message even though both mean "it didn't work". A 429
     * is Overpass's per-IP slot limit, where waiting genuinely fixes it. A 504 means the
     * query itself was too expensive for the server to finish - retrying runs the same
     * costly query again, fails identically, and consumes another slot, which then causes
     * the 429s. Telling someone to "try again in a moment" after a 504 actively makes
     * things worse.
     */
    internal fun describeNetworkFailure(e: Throwable): String = when {
        e is HttpException && e.code() == 429 ->
            "OpenStreetMap only allows a couple of searches at a time from one network. " +
                "Wait about a minute, then try again."

        e is HttpException && e.code() == 504 ->
            "That search was too heavy for OpenStreetMap to finish. Try a narrower range, " +
                "or search for the exact name rather than a broad match."

        e is HttpException ->
            "OpenStreetMap returned an error (HTTP ${e.code()})."

        e is SocketTimeoutException ->
            "The search took too long to come back. Try a narrower range."

        e is IOException ->
            "Couldn't reach OpenStreetMap. Check your connection."

        else -> e.message ?: "Could not reach OpenStreetMap"
    }

    /** Searches around a geocoded place rather than the device's own position. */
    suspend fun refreshInPlace(
        place: Place,
        radiusMeters: Int = DEFAULT_RADIUS_METERS
    ): RefreshResult = refreshAround(place.latitude, place.longitude, radiusMeters)

    suspend fun refreshAround(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int = DEFAULT_RADIUS_METERS
    ): RefreshResult {
        // Distances are shown relative to whatever was searched most recently.
        searchOriginState.value = GeoPoint(latitude, longitude)

        if (isRedundant(latitude, longitude, radiusMeters)) return RefreshResult.UsedCache

        val response = try {
            api.query(
                OverpassClient.queryBody(
                    OverpassQueries.nearbyRestaurants(latitude, longitude, radiusMeters)
                )
            )
        } catch (e: Exception) {
            return RefreshResult.Failure(describeNetworkFailure(e))
        }

        remarkFailure(response)?.let { return it }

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
                    longitude = restaurant.longitude,
                    osmType = restaurant.osmType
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

        // Filtering by name keeps the result set tiny, so a radius this wide stays
        // affordable. Measured: 4 results / 1.7 KB across 50 km.
        const val NAME_SEARCH_RADIUS_METERS = 50_000

        const val MAX_RATING = 5

        private const val MIN_REFRESH_INTERVAL_MS = 60_000L
        private const val MIN_MOVE_METERS = 250f

        // Nominatim's policy is a hard cap of one request per second, enforced with
        // blocks. The extra 100ms is slack for clock granularity.
        private const val NOMINATIM_MIN_INTERVAL_MS = 1_100L

        // Nominatim caps limit at 50. A name search returns non-food matches too, which
        // the mapper filters out, so ask for headroom above what we expect to show.
        private const val NOMINATIM_VENUE_LIMIT = 50

        private const val METERS_PER_DEGREE_LAT = 111_320.0

        // SQLite caps host parameters per statement, so IN clauses are chunked.
        private const val SQLITE_VARIABLE_LIMIT = 900
    }
}
