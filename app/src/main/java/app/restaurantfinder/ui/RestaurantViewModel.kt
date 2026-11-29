package app.restaurantfinder.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.restaurantfinder.data.Collection
import app.restaurantfinder.data.CollectionWithCount
import app.restaurantfinder.data.FriendReview
import app.restaurantfinder.data.GeoPoint
import app.restaurantfinder.data.GeoUtils
import app.restaurantfinder.data.MapCamera
import app.restaurantfinder.data.Place
import app.restaurantfinder.data.PlaceSearchResult
import app.restaurantfinder.data.RefreshResult
import app.restaurantfinder.data.Restaurant
import app.restaurantfinder.data.RestaurantRepository
import app.restaurantfinder.data.SharedReview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RestaurantFilterState(
    val query: String = "",
    val favoritesOnly: Boolean = false,
    val visitedOnly: Boolean = false,
    val cuisine: String = "",
    val venueType: String = "",
    val collectionId: Long = 0,
    /**
     * Lowest acceptable star rating, 0 meaning any. Matched against the user's own
     * rating *or* any friend's review of the place, so "4+" answers "somewhere one of us
     * rated highly" rather than only "somewhere I rated highly".
     */
    val minRating: Int = 0,
    /** Substring of a reviewer's name; empty means every reviewer. */
    val reviewer: String = ""
) {
    /** Lets the empty state distinguish "nothing matched" from "nothing saved yet". */
    val isActive: Boolean
        get() = query.isNotEmpty() || activeCount > 0

    /** Shown on the collapsed filter header so hidden filters aren't invisible. */
    val activeCount: Int
        get() = listOf(
            favoritesOnly,
            visitedOnly,
            cuisine.isNotEmpty(),
            venueType.isNotEmpty(),
            collectionId != 0L,
            minRating != 0,
            reviewer.isNotEmpty()
        ).count { it }
}

/**
 * How far out to search. Discrete steps rather than a free slider: the area covered grows
 * with the square of the radius, so 5 km in a dense city is already a large Overpass
 * query, and fixed values keep results cacheable instead of generating a slightly
 * different request on every drag.
 */
enum class SearchRadius(val meters: Int, val label: String) {
    HALF_KM(500, "500 m"),
    ONE_KM(1_000, "1 km"),
    TWO_KM(2_000, "2 km"),
    FIVE_KM(5_000, "5 km")
}


/** Filters applied inside one collection, kept separate from the main list's filters. */
data class CollectionContentsFilter(
    val query: String = "",
    val cuisine: String = "",
    val venueType: String = ""
)
/** Ordering applied to the visible list. */
enum class SortOrder(val label: String) {
    NAME("Name"),
    DISTANCE("Distance")
}

/**
 * A restaurant plus its distance from the user, which is null until a location fix
 * exists. Kept separate from the Restaurant entity because distance is relative to
 * wherever you happen to be standing - it isn't a property of the restaurant, and
 * storing it would mean rewriting every row each time you move.
 */
data class RestaurantListItem(
    val restaurant: Restaurant,
    val distanceMeters: Double?
)

/** What the list screen should show about the most recent network call. */
sealed interface RefreshUiState {
    data object Idle : RefreshUiState
    data object Loading : RefreshUiState
    data class Message(val text: String) : RefreshUiState
    data class Error(val text: String) : RefreshUiState
}

/** Progress of a by-name lookup against OpenStreetMap. */
sealed interface NameSearchUiState {
    data object Idle : NameSearchUiState
    data class Searching(val broad: Boolean) : NameSearchUiState
    /** The fast exact match found nothing, so the slow broad search is worth offering. */
    data class NoExactMatch(val query: String) : NameSearchUiState
}

/** State of the "search another area" dialog. */
sealed interface PlaceSearchUiState {
    data object Idle : PlaceSearchUiState
    data object Loading : PlaceSearchUiState
    data class Results(val places: List<Place>) : PlaceSearchUiState
    data class Error(val message: String) : PlaceSearchUiState
}

/**
 * A review that arrived by link, from the moment it is decoded to the moment its venue
 * is open on screen.
 *
 * Four states rather than a nullable id, because each of them has something different to
 * say to the user. The old code exposed only the final restaurant id, so the seconds
 * spent looking a venue up were entirely silent, and a failure was reported through the
 * list's snackbar long after the fact.
 */
sealed interface SharedReviewUiState {
    data object Idle : SharedReviewUiState

    /** Decoded and shown to the user, who has not accepted it yet. Nothing is stored. */
    data class Offered(val shared: SharedReview) : SharedReviewUiState

    /** Accepted, and the venue is being looked up. */
    data class Finding(val shared: SharedReview) : SharedReviewUiState

    /** Stored. [sender] lets the detail screen point out whose review just arrived. */
    data class Ready(val restaurantId: Long, val sender: String) : SharedReviewUiState

    /** No lookup found the venue. [shared] is kept so the user can retry or save anyway. */
    data class Failed(val shared: SharedReview, val message: String) : SharedReviewUiState
}

/**
 * MVVM: the ViewModel exposes UI state as Flow/StateFlow and survives configuration
 * changes (e.g. screen rotation) on its own, so Compose screens stay dumb - they just
 * render whatever state they're given and forward user actions back here. All the
 * "what data do we show" and "how do we mutate it" logic lives in one testable place
 * instead of being scattered across composables.
 */
class RestaurantViewModel(private val repository: RestaurantRepository) : ViewModel() {

    private val filterState = MutableStateFlow(RestaurantFilterState())
    val filter: StateFlow<RestaurantFilterState> = filterState.asStateFlow()

    private val refreshState = MutableStateFlow<RefreshUiState>(RefreshUiState.Idle)
    val refresh: StateFlow<RefreshUiState> = refreshState.asStateFlow()

    private val radiusState = MutableStateFlow(SearchRadius.TWO_KM)
    val radius: StateFlow<SearchRadius> = radiusState.asStateFlow()

    private val sortState = MutableStateFlow(SortOrder.NAME)
    val sort: StateFlow<SortOrder> = sortState.asStateFlow()

    private val placeSearchState = MutableStateFlow<PlaceSearchUiState>(PlaceSearchUiState.Idle)
    val placeSearch: StateFlow<PlaceSearchUiState> = placeSearchState.asStateFlow()

    private val nameSearchState = MutableStateFlow<NameSearchUiState>(NameSearchUiState.Idle)
    val nameSearch: StateFlow<NameSearchUiState> = nameSearchState.asStateFlow()

    /** Id of the restaurant currently having its address looked up, if any. */
    private val resolvingAddressFor = MutableStateFlow<Long?>(null)
    val resolvingAddress: StateFlow<Long?> = resolvingAddressFor.asStateFlow()

    // Ids already tried this session, so a failed lookup isn't retried on every
    // recomposition. Persistent failures are recorded on the row itself.
    private val addressLookupsAttempted = mutableSetOf<Long>()


    /**
     * Where the map is looking, held here rather than in the map composable because
     * opening a restaurant disposes that composable and takes its remembered state with
     * it. Null until the map has been positioned once.
     */
    private val mapCameraState = MutableStateFlow<MapCamera?>(null)
    val mapCamera: StateFlow<MapCamera?> = mapCameraState.asStateFlow()

    fun onMapMoved(camera: MapCamera) {
        mapCameraState.value = camera
    }

    /**
     * Aims the map at a venue the user just opened, keeping whatever zoom they had chosen -
     * re-centring at a default magnification would throw away half of what they set up.
     */
    fun focusMapOn(restaurant: Restaurant) {
        mapCameraState.update { existing ->
            existing?.centredOn(restaurant.latitude, restaurant.longitude)
                ?: MapCamera(
                    latitude = restaurant.latitude,
                    longitude = restaurant.longitude,
                    zoom = MapCamera.DEFAULT_ZOOM
                )
        }
    }
    /** Null until a location fix exists; drives whether distance sorting is meaningful. */
    val origin: StateFlow<GeoPoint?> = repository.searchOrigin

    private data class SearchInputs(
        val filter: RestaurantFilterState,
        val sort: SortOrder,
        val origin: GeoPoint?
    )

    // flatMapLatest re-runs the DB query whenever any input changes and cancels the
    // previous query's collection, so rapid typing in the search bar doesn't pile up
    // stale in-flight queries. Distances are recomputed here rather than stored, so the
    // list reorders on its own as soon as a location arrives.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val restaurants: StateFlow<List<RestaurantListItem>> =
        combine(filterState, sortState, repository.searchOrigin) { filter, sort, origin ->
            SearchInputs(filter, sort, origin)
        }
            .flatMapLatest { inputs ->
                repository.search(
                    query = inputs.filter.query,
                    favoritesOnly = inputs.filter.favoritesOnly,
                    visitedOnly = inputs.filter.visitedOnly,
                    cuisine = inputs.filter.cuisine,
                    venueType = inputs.filter.venueType,
                    collectionId = inputs.filter.collectionId,
                    minRating = inputs.filter.minRating,
                    reviewer = inputs.filter.reviewer
                ).map { list -> buildItems(list, inputs.sort, inputs.origin) }
            }
            // A 5 km search can return a few thousand rows; measuring and sorting them
            // belongs off the main thread.
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun buildItems(
        restaurants: List<Restaurant>,
        sort: SortOrder,
        origin: GeoPoint?
    ): List<RestaurantListItem> {
        val items = restaurants.map { restaurant ->
            RestaurantListItem(
                restaurant = restaurant,
                // An unlocated venue gets no distance rather than a measurement to 0,0,
                // which read as several thousand kilometres away. Null already sorts
                // last, so nothing else needs to change.
                distanceMeters = origin?.takeIf { restaurant.hasLocation }?.let {
                    GeoUtils.distanceMeters(it, restaurant.latitude, restaurant.longitude)
                }
            )
        }

        return when (sort) {
            // The DAO already returns rows ordered by name, so nothing to redo.
            SortOrder.NAME -> items
            SortOrder.DISTANCE -> items.sortedBy { it.distanceMeters ?: Double.MAX_VALUE }
        }
    }

    val cuisines: StateFlow<List<String>> = repository.getAllCuisines()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val venueTypes: StateFlow<List<String>> = repository.getAllVenueTypes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val collections: StateFlow<List<Collection>> = repository.getAllCollections()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun onQueryChange(query: String) {
        filterState.update { it.copy(query = query) }
        // Drop any "no exact match" offer from a previous term, which would otherwise
        // invite a slow search for text the user has already moved on from.
        if (nameSearchState.value is NameSearchUiState.NoExactMatch) {
            nameSearchState.value = NameSearchUiState.Idle
        }
    }

    fun onFavoritesOnlyChange(favoritesOnly: Boolean) {
        filterState.update { it.copy(favoritesOnly = favoritesOnly) }
    }

    fun onVisitedOnlyChange(visitedOnly: Boolean) {
        filterState.update { it.copy(visitedOnly = visitedOnly) }
    }

    fun onCuisineChange(cuisine: String) {
        filterState.update { it.copy(cuisine = cuisine) }
    }

    fun onVenueTypeChange(venueType: String) {
        filterState.update { it.copy(venueType = venueType) }
    }

    fun onCollectionFilterChange(collectionId: Long) {
        filterState.update { it.copy(collectionId = collectionId) }
    }

    fun onMinRatingChange(minRating: Int) {
        filterState.update { it.copy(minRating = minRating) }
    }

    fun onReviewerChange(reviewer: String) {
        filterState.update { it.copy(reviewer = reviewer) }
    }

    fun collectionsFor(restaurantId: Long): Flow<List<Collection>> =
        repository.getCollectionsFor(restaurantId)

    fun setInCollection(restaurantId: Long, collectionId: Long, member: Boolean) {
        viewModelScope.launch {
            repository.setInCollection(restaurantId, collectionId, member)
        }
    }

    /** Creates a collection and immediately puts the restaurant in it. */
    fun createCollectionWith(restaurantId: Long, name: String) {
        viewModelScope.launch {
            val collection = repository.createCollection(name) ?: return@launch
            repository.setInCollection(restaurantId, collection.id, member = true)
        }
    }

    // --- collection management screen -----------------------------------------------

    val collectionsWithCounts: StateFlow<List<CollectionWithCount>> =
        repository.getCollectionsWithCounts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val collectionFilterState = MutableStateFlow(CollectionContentsFilter())
    val collectionFilter: StateFlow<CollectionContentsFilter> =
        collectionFilterState.asStateFlow()

    fun onCollectionQueryChange(query: String) {
        collectionFilterState.update { it.copy(query = query) }
    }

    fun onCollectionCuisineChange(cuisine: String) {
        collectionFilterState.update { it.copy(cuisine = cuisine) }
    }

    fun onCollectionVenueTypeChange(venueType: String) {
        collectionFilterState.update { it.copy(venueType = venueType) }
    }

    /** Called when the screen opens so filters don't carry over between collections. */
    fun resetCollectionFilters() {
        collectionFilterState.value = CollectionContentsFilter()
    }

    fun collection(id: Long): Flow<Collection?> = repository.getCollection(id)

    /**
     * Contents of one collection, narrowed by that screen's own filters.
     *
     * A cold Flow for the same reason as restaurantById: the screen calls this during
     * composition, and stateIn would start a fresh coroutine on every recomposition.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun collectionContents(collectionId: Long): Flow<List<Restaurant>> =
        collectionFilterState.flatMapLatest { filter ->
            repository.search(
                query = filter.query,
                cuisine = filter.cuisine,
                venueType = filter.venueType,
                collectionId = collectionId
            )
        }

    fun createCollection(name: String) {
        viewModelScope.launch { repository.createCollection(name) }
    }

    fun renameCollection(id: Long, name: String) {
        viewModelScope.launch { repository.renameCollection(id, name) }
    }

    fun deleteCollection(id: Long) {
        viewModelScope.launch {
            repository.deleteCollection(id)
            // Stop filtering by a collection that no longer exists, which would otherwise
            // leave the main list permanently empty with no visible cause.
            if (filterState.value.collectionId == id) {
                filterState.update { it.copy(collectionId = 0) }
            }
        }
    }

    fun duplicateCollection(collection: CollectionWithCount) {
        viewModelScope.launch {
            repository.duplicateCollection(collection.id, collection.name)
        }
    }

    fun removeFromCollection(restaurantId: Long, collectionId: Long) {
        viewModelScope.launch {
            repository.setInCollection(restaurantId, collectionId, member = false)
        }
    }


    // --- friends' reviews --------------------------------------------------------------

    private val sharedReviewState = MutableStateFlow<SharedReviewUiState>(SharedReviewUiState.Idle)
    val sharedReview: StateFlow<SharedReviewUiState> = sharedReviewState.asStateFlow()

    fun friendReviewsFor(restaurantId: Long): Flow<List<FriendReview>> =
        repository.getFriendReviewsFor(restaurantId)

    fun deleteFriendReview(id: Long) {
        viewModelScope.launch { repository.deleteFriendReview(id) }
    }

    /**
     * A review has arrived by link. Offer it, and write nothing yet.
     *
     * Everything worth showing - who sent it, the place, their stars, their note and
     * usually the address - is already in the link, so the dialog appears instantly.
     * That is the point: the lookup that follows can take seconds, and the app used to
     * sit on the restaurant list showing no sign that anything had happened at all.
     *
     * Waiting for confirmation also makes redelivery harmless. Android hands the same
     * intent back after a process death, and since nothing has been stored, the worst
     * case is the dialog appearing a second time.
     */
    fun offerSharedReview(shared: SharedReview) {
        sharedReviewState.value = SharedReviewUiState.Offered(shared)
    }

    /**
     * The user accepted the review: find the venue, then store both.
     *
     * [allowUnlocated] is what "Save it anyway" passes - keep the friend's opinion on
     * whatever the link itself carried, after every lookup has failed.
     */
    fun acceptSharedReview(shared: SharedReview, allowUnlocated: Boolean = false) {
        if (sharedReviewState.value is SharedReviewUiState.Finding) return

        viewModelScope.launch {
            sharedReviewState.value = SharedReviewUiState.Finding(shared)

            sharedReviewState.value = when (
                val result = repository.saveSharedReview(shared, allowUnlocated)
            ) {
                is RestaurantRepository.SharedVenueResult.Saved ->
                    SharedReviewUiState.Ready(result.restaurantId, shared.sender)

                is RestaurantRepository.SharedVenueResult.Failed ->
                    SharedReviewUiState.Failed(shared, result.reason)
            }
        }
    }

    /** The user dismissed the dialog, or the UI has finished acting on its result. */
    fun dismissSharedReview() {
        sharedReviewState.value = SharedReviewUiState.Idle
    }
    fun hasLocationPermission(): Boolean = repository.hasLocationPermission()

    fun onRadiusChange(radius: SearchRadius) {
        radiusState.value = radius
    }

    /**
     * Sorting by distance needs somewhere to measure from, so the first switch resolves a
     * location if one isn't cached. The sort selection is applied either way - if the fix
     * fails the list simply stays in its current order rather than silently reverting the
     * control the user just pressed.
     */
    fun onSortChange(sort: SortOrder) {
        sortState.value = sort
        if (sort != SortOrder.DISTANCE || repository.searchOrigin.value != null) return

        viewModelScope.launch {
            refreshState.value = RefreshUiState.Loading
            refreshState.value = if (repository.refreshLocation() == null) {
                RefreshUiState.Error("Couldn't get your location to sort by distance")
            } else {
                RefreshUiState.Idle
            }
        }
    }

    fun searchNearMe() {
        if (refreshState.value is RefreshUiState.Loading) return

        val selectedRadius = radiusState.value
        viewModelScope.launch {
            refreshState.value = RefreshUiState.Loading
            refreshState.value = messageFor(
                result = repository.refreshNearby(selectedRadius.meters),
                areaLabel = "within ${selectedRadius.label}"
            )
        }
    }

    /** Searches around a geocoded place instead of the device's own position. */
    fun searchInPlace(place: Place) {
        if (refreshState.value is RefreshUiState.Loading) return

        val selectedRadius = radiusState.value
        clearPlaceSearch()
        viewModelScope.launch {
            refreshState.value = RefreshUiState.Loading
            refreshState.value = messageFor(
                result = repository.refreshInPlace(place, selectedRadius.meters),
                areaLabel = "near ${place.name}"
            )
        }
    }

    /**
     * Shared by both search paths so a nearby search and a place search phrase their
     * outcomes identically - only the area description differs.
     */
    private fun messageFor(result: RefreshResult, areaLabel: String): RefreshUiState =
        when (result) {
            is RefreshResult.Success -> RefreshUiState.Message(
                when {
                    result.added == 0 && result.updated == 0 ->
                        "No restaurants found $areaLabel"
                    result.added == 0 ->
                        "Refreshed ${result.updated} restaurants $areaLabel"
                    else ->
                        "Added ${result.added} restaurants $areaLabel"
                }
            )

            RefreshResult.UsedCache ->
                RefreshUiState.Message("Showing recently fetched results")

            RefreshResult.NoLocation ->
                RefreshUiState.Error("Couldn't get your location. Is location turned on?")

            is RefreshResult.Failure ->
                RefreshUiState.Error(result.message)
        }

    /**
     * Looks up the typed name on OpenStreetMap over a wide radius, so a restaurant can be
     * found even when it falls well outside the last search area.
     *
     * [broad] runs the forgiving-but-slow regex match. The fast exact match runs first and
     * only escalates on the user's say-so, because the broad one takes about a minute.
     */
    fun searchByName(query: String, broad: Boolean = false) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        if (nameSearchState.value is NameSearchUiState.Searching) return

        viewModelScope.launch {
            nameSearchState.value = NameSearchUiState.Searching(broad = broad)
            refreshState.value = RefreshUiState.Loading

            val result = repository.searchByName(name = trimmed, exact = !broad)
            val foundNothing = result is RefreshResult.Success &&
                result.added == 0 && result.updated == 0

            // Offer the slower search rather than reporting failure, but only after the
            // fast attempt - there is nothing left to escalate to once broad has run.
            nameSearchState.value = if (foundNothing && !broad) {
                NameSearchUiState.NoExactMatch(trimmed)
            } else {
                NameSearchUiState.Idle
            }

            refreshState.value = if (foundNothing && !broad) {
                RefreshUiState.Idle
            } else {
                messageFor(result, areaLabel = "named \"$trimmed\" within 50 km")
            }
        }
    }

    /**
     * Looks up a street address for a restaurant that OpenStreetMap has no address tags
     * for. Guarded by a set of ids already tried, because the detail screen calls this on
     * composition and without it every recomposition would spend another request.
     */
    fun resolveAddressIfMissing(restaurant: Restaurant) {
        if (restaurant.address.isNotBlank() || restaurant.addressLookupFailed) return
        // An unlocated venue has no coordinates to reverse geocode, so a lookup would
        // only record a dead end against it.
        if (!restaurant.hasLocation) return
        if (!addressLookupsAttempted.add(restaurant.id)) return

        viewModelScope.launch {
            resolvingAddressFor.value = restaurant.id
            repository.resolveAddress(restaurant)
            resolvingAddressFor.value = null
        }
    }

    /**
     * Looks an address up again after a previous attempt recorded a dead end.
     *
     * The session guard has to be released as well as the stored flag: it exists to stop
     * recomposition spending requests, and left in place it would silently swallow a
     * retry the user deliberately asked for.
     */
    fun retryAddressLookup(restaurant: Restaurant) {
        if (!restaurant.hasLocation) return
        if (resolvingAddressFor.value == restaurant.id) return

        addressLookupsAttempted.remove(restaurant.id)

        viewModelScope.launch {
            resolvingAddressFor.value = restaurant.id
            repository.retryAddress(restaurant)
            resolvingAddressFor.value = null
        }
    }

    fun dismissNameSearch() {
        nameSearchState.value = NameSearchUiState.Idle
    }

    /** Geocodes free text into candidate places for the user to choose from. */
    fun searchPlaces(query: String) {
        if (placeSearchState.value is PlaceSearchUiState.Loading) return

        viewModelScope.launch {
            placeSearchState.value = PlaceSearchUiState.Loading
            placeSearchState.value = when (val result = repository.searchPlaces(query)) {
                is PlaceSearchResult.Success -> PlaceSearchUiState.Results(result.places)
                is PlaceSearchResult.Failure -> PlaceSearchUiState.Error(result.message)
            }
        }
    }

    fun clearPlaceSearch() {
        placeSearchState.value = PlaceSearchUiState.Idle
    }

    fun onLocationPermissionDenied() {
        refreshState.value =
            RefreshUiState.Error("Location permission is needed to search near you")
    }

    fun dismissRefreshMessage() {
        refreshState.value = RefreshUiState.Idle
    }

    fun toggleFavorite(restaurant: Restaurant) {
        viewModelScope.launch { repository.setFavorite(restaurant, !restaurant.isFavorite) }
    }

    fun toggleVisited(restaurant: Restaurant) {
        viewModelScope.launch { repository.setVisited(restaurant, !restaurant.isVisited) }
    }

    fun updateNote(restaurant: Restaurant, note: String) {
        viewModelScope.launch { repository.updateNote(restaurant, note) }
    }

    /** Tapping the already-selected star clears the rating, so it can be undone. */
    fun setRating(restaurant: Restaurant, rating: Int) {
        val next = if (restaurant.rating == rating) 0 else rating
        viewModelScope.launch { repository.setRating(restaurant, next) }
    }

    /**
     * Returns a cold Flow rather than a StateFlow: the detail screen calls this during
     * composition, and stateIn() would start a fresh coroutine in viewModelScope on every
     * recomposition, leaking one collector per frame.
     */
    fun restaurantById(id: Long): Flow<Restaurant?> = repository.getById(id)

    class Factory(private val repository: RestaurantRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            RestaurantViewModel(repository) as T
    }
}
