package com.harman.restaurantfinderplus.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.harman.restaurantfinderplus.data.RefreshResult
import com.harman.restaurantfinderplus.data.Restaurant
import com.harman.restaurantfinderplus.data.RestaurantRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RestaurantFilterState(
    val query: String = "",
    val favoritesOnly: Boolean = false,
    val visitedOnly: Boolean = false,
    val cuisine: String = ""
) {
    /** Lets the empty state distinguish "nothing matched" from "nothing saved yet". */
    val isActive: Boolean
        get() = query.isNotEmpty() || favoritesOnly || visitedOnly || cuisine.isNotEmpty()
}

/** What the list screen should show about the most recent network call. */
sealed interface RefreshUiState {
    data object Idle : RefreshUiState
    data object Loading : RefreshUiState
    data class Message(val text: String) : RefreshUiState
    data class Error(val text: String) : RefreshUiState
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

    // flatMapLatest re-runs the DB query whenever the filter changes and cancels the
    // previous query's collection, so rapid typing in the search bar doesn't pile up
    // stale in-flight queries.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val restaurants: StateFlow<List<Restaurant>> = filterState
        .flatMapLatest { f ->
            repository.search(
                query = f.query,
                favoritesOnly = f.favoritesOnly,
                visitedOnly = f.visitedOnly,
                cuisine = f.cuisine
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cuisines: StateFlow<List<String>> = repository.getAllCuisines()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch { repository.seedIfEmpty() }
    }

    fun onQueryChange(query: String) {
        filterState.update { it.copy(query = query) }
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

    fun hasLocationPermission(): Boolean = repository.hasLocationPermission()

    fun searchNearMe() {
        if (refreshState.value is RefreshUiState.Loading) return

        viewModelScope.launch {
            refreshState.value = RefreshUiState.Loading
            refreshState.value = when (val result = repository.refreshNearby()) {
                is RefreshResult.Success -> RefreshUiState.Message(
                    when {
                        result.added == 0 && result.updated == 0 ->
                            "No restaurants found nearby in OpenStreetMap"
                        result.added == 0 ->
                            "Refreshed ${result.updated} nearby restaurants"
                        else ->
                            "Added ${result.added} nearby restaurants"
                    }
                )

                RefreshResult.UsedCache ->
                    RefreshUiState.Message("Showing recently fetched results")

                RefreshResult.NoLocation ->
                    RefreshUiState.Error("Couldn't get your location. Is location turned on?")

                is RefreshResult.Failure ->
                    RefreshUiState.Error(result.message)
            }
        }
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
