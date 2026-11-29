package app.restaurantfinder.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.restaurantfinder.data.DeviceLocationProvider
import app.restaurantfinder.data.Restaurant
import app.restaurantfinder.data.RestaurantRepository
import app.restaurantfinder.ui.NameSearchUiState
import app.restaurantfinder.ui.RefreshUiState
import app.restaurantfinder.ui.RestaurantListItem
import app.restaurantfinder.ui.RestaurantViewModel
import app.restaurantfinder.ui.SearchRadius
import app.restaurantfinder.ui.SortOrder
import java.util.Locale
import kotlin.math.roundToInt

/** What to do once the location permission dialog comes back granted. */
private enum class PendingLocationAction { SEARCH, SORT_BY_DISTANCE }

private const val TAB_LIST = 0
private const val TAB_MAP = 1

private const val ALL_CUISINES_LABEL = "All cuisines"
private const val ALL_TYPES_LABEL = "All types"
private const val ALL_COLLECTIONS_LABEL = "All restaurants"

/** Thresholds offered by the rating filter. 0 is "any" and needs no chip of its own. */
private val MIN_RATING_OPTIONS = (1..RestaurantRepository.MAX_RATING).toList()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestaurantListScreen(
    viewModel: RestaurantViewModel,
    onRestaurantClick: (Long) -> Unit,
    onCollectionsClick: () -> Unit
) {
    val restaurants by viewModel.restaurants.collectAsStateWithLifecycle()
    val cuisines by viewModel.cuisines.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val refreshState by viewModel.refresh.collectAsStateWithLifecycle()
    val radius by viewModel.radius.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val placeSearchState by viewModel.placeSearch.collectAsStateWithLifecycle()
    val nameSearchState by viewModel.nameSearch.collectAsStateWithLifecycle()
    val venueTypes by viewModel.venueTypes.collectAsStateWithLifecycle()
    val collections by viewModel.collections.collectAsStateWithLifecycle()
    val origin by viewModel.origin.collectAsStateWithLifecycle()
    val mapCamera by viewModel.mapCamera.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showPlaceDialog by remember { mutableStateOf(false) }
    var filtersExpanded by remember { mutableStateOf(false) }
    // rememberSaveable so switching to the map and rotating does not bounce back to the list.
    var selectedTab by rememberSaveable { mutableStateOf(TAB_LIST) }

    // Both the location button and the distance sort need permission, and the dialog
    // result arrives asynchronously - so remember which one asked for it.
    var pendingAction by remember { mutableStateOf<PendingLocationAction?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) {
            when (pendingAction) {
                PendingLocationAction.SEARCH -> viewModel.searchNearMe()
                PendingLocationAction.SORT_BY_DISTANCE -> viewModel.onSortChange(SortOrder.DISTANCE)
                null -> Unit
            }
        } else {
            viewModel.onLocationPermissionDenied()
        }
        pendingAction = null
    }

    // Which action is waiting on the user reading the disclosure, before the system
    // prompt is allowed to appear at all.
    var disclosureFor by remember { mutableStateOf<PendingLocationAction?>(null) }

    fun withLocationPermission(action: PendingLocationAction, onGranted: () -> Unit) {
        if (viewModel.hasLocationPermission()) {
            onGranted()
        } else {
            // Play policy requires the app to explain what the location is for, and that
            // it leaves the device, *before* the system permission dialog - which says
            // none of that. Asking first also means a refusal here costs nothing: the
            // system prompt is never spent, so the user can change their mind later.
            disclosureFor = action
        }
    }

    disclosureFor?.let { action ->
        LocationDisclosureDialog(
            onContinue = {
                disclosureFor = null
                pendingAction = action
                permissionLauncher.launch(DeviceLocationProvider.PERMISSIONS)
            },
            onDismiss = { disclosureFor = null }
        )
    }

    LaunchedEffect(refreshState) {
        val message = when (val state = refreshState) {
            is RefreshUiState.Message -> state.text
            is RefreshUiState.Error -> state.text
            else -> null
        }
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissRefreshMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Restaurant Finder+") },
                actions = {
                    // No permission gate here on purpose: searching another area works
                    // with location switched off entirely.
                    IconButton(
                        onClick = { showPlaceDialog = true },
                        enabled = refreshState !is RefreshUiState.Loading
                    ) {
                        Icon(
                            Icons.Filled.TravelExplore,
                            contentDescription = "Search another area"
                        )
                    }
                    IconButton(onClick = onCollectionsClick) {
                        Icon(Icons.Filled.Bookmarks, contentDescription = "Collections")
                    }
                    IconButton(
                        onClick = {
                            withLocationPermission(PendingLocationAction.SEARCH) {
                                viewModel.searchNearMe()
                            }
                        },
                        enabled = refreshState !is RefreshUiState.Loading
                    ) {
                        Icon(Icons.Filled.MyLocation, contentDescription = "Search near me")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        if (showPlaceDialog) {
            PlaceSearchDialog(
                state = placeSearchState,
                onSearch = viewModel::searchPlaces,
                onPlaceSelected = { place ->
                    showPlaceDialog = false
                    viewModel.searchInPlace(place)
                },
                onDismiss = {
                    showPlaceDialog = false
                    // Clear results so reopening starts fresh rather than showing the
                    // previous query's hits.
                    viewModel.clearPlaceSearch()
                }
            )
        }

        Column(modifier = Modifier.padding(innerPadding)) {
            if (refreshState is RefreshUiState.Loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            OutlinedTextField(
                value = filter.query,
                onValueChange = viewModel::onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search by name or cuisine") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true
            )

            NameSearchPrompt(
                query = filter.query,
                state = nameSearchState,
                onSearch = { viewModel.searchByName(filter.query) },
                onSearchBroad = { viewModel.searchByName(filter.query, broad = true) }
            )

            // Collapsed by default: six controls stacked inline pushed the actual
            // restaurant list off a phone screen entirely.
            FiltersHeader(
                expanded = filtersExpanded,
                activeCount = filter.activeCount,
                onToggle = { filtersExpanded = !filtersExpanded }
            )

            AnimatedVisibility(visible = filtersExpanded) {
                Column {
                    Text(
                        text = "Search range",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(start = 16.dp, bottom = 4.dp)
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        SearchRadius.entries.forEachIndexed { index, option ->
                            SegmentedButton(
                                selected = radius == option,
                                onClick = { viewModel.onRadiusChange(option) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = SearchRadius.entries.size
                                ),
                                label = { Text(option.label) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Dropdown(
                            label = "Cuisine",
                            selectedLabel = filter.cuisine.ifEmpty { ALL_CUISINES_LABEL },
                            options = listOf("") + cuisines,
                            optionLabel = { it.ifEmpty { ALL_CUISINES_LABEL } },
                            onSelect = viewModel::onCuisineChange,
                            modifier = Modifier.weight(1f)
                        )
                        Dropdown(
                            label = "Type",
                            selectedLabel = filter.venueType
                                .ifEmpty { ALL_TYPES_LABEL }
                                .let { if (it == ALL_TYPES_LABEL) it else Restaurant.venueTypeLabel(it) },
                            options = listOf("") + venueTypes,
                            optionLabel = {
                                if (it.isEmpty()) ALL_TYPES_LABEL else Restaurant.venueTypeLabel(it)
                            },
                            onSelect = viewModel::onVenueTypeChange,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Dropdown(
                            label = "Collection",
                            selectedLabel = collections
                                .firstOrNull { it.id == filter.collectionId }
                                ?.name
                                ?: ALL_COLLECTIONS_LABEL,
                            options = listOf(0L) + collections.map { it.id },
                            optionLabel = { id ->
                                collections.firstOrNull { it.id == id }?.name
                                    ?: ALL_COLLECTIONS_LABEL
                            },
                            onSelect = viewModel::onCollectionFilterChange,
                            modifier = Modifier.weight(1f)
                        )
                        Dropdown(
                            label = "Sort by",
                            selectedLabel = sort.label,
                            options = SortOrder.entries,
                            optionLabel = { it.label },
                            onSelect = { selected ->
                                if (selected == SortOrder.DISTANCE) {
                                    withLocationPermission(PendingLocationAction.SORT_BY_DISTANCE) {
                                        viewModel.onSortChange(selected)
                                    }
                                } else {
                                    viewModel.onSortChange(selected)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    LazyRow(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            FilterChip(
                                selected = filter.favoritesOnly,
                                onClick = {
                                    viewModel.onFavoritesOnlyChange(!filter.favoritesOnly)
                                },
                                label = { Text("Favorites") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = filter.visitedOnly,
                                onClick = { viewModel.onVisitedOnlyChange(!filter.visitedOnly) },
                                label = { Text("Visited") }
                            )
                        }
                        // Rating joins this row rather than becoming a third pair of
                        // dropdowns: the row already scrolls sideways, so it costs no
                        // height on a phone - and height in this panel is exactly what
                        // pushed the restaurant list off screen the last time it grew.
                        items(MIN_RATING_OPTIONS) { stars ->
                            FilterChip(
                                selected = filter.minRating == stars,
                                // Tapping the active one clears it, the same gesture the
                                // detail screen's stars use to get back to unrated.
                                onClick = {
                                    viewModel.onMinRatingChange(
                                        if (filter.minRating == stars) 0 else stars
                                    )
                                },
                                label = { Text("$stars+ ★") }
                            )
                        }
                    }

                    // Its own full-width row: a name is awkward to read and edit in half
                    // a screen width, and unlike the chips it has no short form.
                    OutlinedTextField(
                        value = filter.reviewer,
                        onValueChange = viewModel::onReviewerChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        placeholder = { Text("Search by reviewer") },
                        leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                        singleLine = true
                    )
                }
            }

            // Tabs sit below the search field and filters, so both views show the same
            // filtered set and one set of controls serves both.
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == TAB_LIST,
                    onClick = { selectedTab = TAB_LIST },
                    text = { Text("List") }
                )
                Tab(
                    selected = selectedTab == TAB_MAP,
                    onClick = { selectedTab = TAB_MAP },
                    text = { Text("Map") }
                )
            }

            // weight(1f), not fillMaxSize: inside a Column the latter claims the whole
            // column height rather than what's left, so the content overlapped the search
            // bar and filters above it.
            when (selectedTab) {
                TAB_MAP -> RestaurantMapScreen(
                    restaurants = restaurants.map { it.restaurant },
                    origin = origin,
                    camera = mapCamera,
                    onCameraMoved = viewModel::onMapMoved,
                    onRestaurantClick = onRestaurantClick,
                    modifier = Modifier.weight(1f)
                )

                else -> RestaurantList(
                    restaurants = restaurants,
                    isFiltered = filter.isActive,
                    onRestaurantClick = { restaurant ->
                        // Aim the map at whatever was opened, so switching to the Map tab
                        // answers "where is this?" rather than showing the last position.
                        viewModel.focusMapOn(restaurant)
                        onRestaurantClick(restaurant.id)
                    },
                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                    onToggleVisited = { viewModel.toggleVisited(it) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Outside the tab switch, so one line credits both the map tiles and the
            // venue data whichever tab is showing. Required by the ODbL; the app had no
            // attribution anywhere a user could see.
            OsmAttribution()
        }
    }
}

@Composable
private fun RestaurantList(
    restaurants: List<RestaurantListItem>,
    isFiltered: Boolean,
    onRestaurantClick: (Restaurant) -> Unit,
    onToggleFavorite: (Restaurant) -> Unit,
    onToggleVisited: (Restaurant) -> Unit,
    modifier: Modifier = Modifier
) {
    if (restaurants.isEmpty()) {
        EmptyState(isFiltered = isFiltered, modifier = modifier)
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(restaurants, key = { it.restaurant.id }) { item ->
            RestaurantRow(
                item = item,
                onClick = { onRestaurantClick(item.restaurant) },
                onToggleFavorite = { onToggleFavorite(item.restaurant) },
                onToggleVisited = { onToggleVisited(item.restaurant) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> Dropdown(
    label: String,
    selectedLabel: String,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

/** Collapsed filter bar. The active count keeps hidden filters from being invisible. */
@Composable
private fun FiltersHeader(
    expanded: Boolean,
    activeCount: Int,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (activeCount > 0) "Filters · $activeCount active" else "Filters",
            style = MaterialTheme.typography.labelLarge,
            color = if (activeCount > 0) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
        Icon(
            imageVector = if (expanded) {
                Icons.Filled.ExpandLess
            } else {
                Icons.Filled.ExpandMore
            },
            contentDescription = if (expanded) "Hide filters" else "Show filters"
        )
    }
}

/**
 * Bridges the instant local filter and a live OpenStreetMap lookup. The local list only
 * contains areas already fetched, so without this a restaurant you've heard of but never
 * searched for simply appears not to exist.
 */
@Composable
private fun NameSearchPrompt(
    query: String,
    state: NameSearchUiState,
    onSearch: () -> Unit,
    onSearchBroad: () -> Unit
) {
    if (query.isBlank()) return

    when (state) {
        NameSearchUiState.Idle -> {
            TextButton(
                onClick = onSearch,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Icon(
                    Icons.Filled.Public,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "  Search OpenStreetMap for \"$query\"",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        is NameSearchUiState.Searching -> {
            // A minute of silent spinner reads as a hang, so say what's happening.
            Text(
                text = if (state.broad) {
                    "Searching a wider area…"
                } else {
                    "Searching OpenStreetMap…"
                },
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
            )
        }

        is NameSearchUiState.NoExactMatch -> {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp)) {
                Text(
                    text = "No exact match for \"${state.query}\".",
                    style = MaterialTheme.typography.labelMedium
                )
                TextButton(
                    onClick = onSearchBroad,
                    contentPadding = PaddingValues(vertical = 4.dp, horizontal = 0.dp)
                ) {
                    Text(
                        text = "Try a broader search",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

/**
 * Explains the location permission before the system asks for it.
 *
 * Required by Play policy, which wants the purpose and any sharing disclosed in the app
 * itself - the system dialog says only "allow access to this device's location", which
 * tells the user nothing about coordinates being sent to OpenStreetMap.
 *
 * The wording is deliberately specific about what happens, because it is checkable: the
 * device position lives only in memory, in the repository's searchOriginState, and is
 * never written to the database or to preferences.
 */
@Composable
private fun LocationDisclosureDialog(
    onContinue: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Use your location?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Your location is used to find places near you and to sort them by distance.")
                Text(
                    "To do that, your coordinates are sent to OpenStreetMap, which returns " +
                        "the venues around you and the map tiles you see. They are not " +
                        "saved on your device and are not linked to your name."
                )
                Text(
                    "You can skip this and search for a place by name instead.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } }
    )
}

@Composable
private fun EmptyState(isFiltered: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = if (isFiltered) {
                "No restaurants match your filters."
            } else {
                "No restaurants yet. Tap the location button to find places near you."
            },
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RestaurantRow(
    item: RestaurantListItem,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleVisited: () -> Unit
) {
    val restaurant = item.restaurant

    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(restaurant.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    // Blank until the address is looked up, which happens when the
                    // restaurant is opened.
                    "${restaurant.cuisine} · ${restaurant.address.ifBlank { "Address not listed" }}",
                    style = MaterialTheme.typography.bodyMedium
                )
                item.distanceMeters?.let { meters ->
                    Text(
                        formatDistance(meters),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Tappable, and always present. It used to appear only once a place was
                // already visited, which meant the one place you could set it was the
                // detail screen - and nothing on the row hinted that the state existed.
                IconButton(onClick = onToggleVisited) {
                    Icon(
                        imageVector = if (restaurant.isVisited) {
                            Icons.Filled.Visibility
                        } else {
                            Icons.Filled.VisibilityOff
                        },
                        contentDescription = if (restaurant.isVisited) {
                            "Visited. Tap to unmark"
                        } else {
                            "Not visited. Tap to mark as visited"
                        },
                        tint = if (restaurant.isVisited) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            // Dimmed rather than hidden, so "not visited" is legible
                            // without competing with the heart beside it.
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        }
                    )
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (restaurant.isFavorite) {
                            Icons.Filled.Favorite
                        } else {
                            Icons.Filled.FavoriteBorder
                        },
                        contentDescription = "Toggle favorite",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

private fun formatDistance(meters: Double): String =
    if (meters < 1_000) {
        "${meters.roundToInt()} m away"
    } else {
        String.format(Locale.getDefault(), "%.1f km away", meters / 1_000)
    }
