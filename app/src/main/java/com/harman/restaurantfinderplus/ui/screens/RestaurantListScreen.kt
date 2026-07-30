package com.harman.restaurantfinderplus.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.harman.restaurantfinderplus.data.DeviceLocationProvider
import com.harman.restaurantfinderplus.data.Restaurant
import com.harman.restaurantfinderplus.ui.RefreshUiState
import com.harman.restaurantfinderplus.ui.RestaurantViewModel
import com.harman.restaurantfinderplus.ui.SearchRadius

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestaurantListScreen(
    viewModel: RestaurantViewModel,
    onRestaurantClick: (Long) -> Unit
) {
    val restaurants by viewModel.restaurants.collectAsStateWithLifecycle()
    val cuisines by viewModel.cuisines.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val refreshState by viewModel.refresh.collectAsStateWithLifecycle()
    val radius by viewModel.radius.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    // The system dialog is the only way to get location access, and the result arrives
    // asynchronously - so the search is kicked off from the callback, not inline.
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) {
            viewModel.searchNearMe()
        } else {
            viewModel.onLocationPermissionDenied()
        }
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
                    IconButton(
                        onClick = {
                            if (viewModel.hasLocationPermission()) {
                                viewModel.searchNearMe()
                            } else {
                                permissionLauncher.launch(DeviceLocationProvider.PERMISSIONS)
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

            Text(
                text = "Search range",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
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

            LazyRow(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = filter.favoritesOnly,
                        onClick = { viewModel.onFavoritesOnlyChange(!filter.favoritesOnly) },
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
                item {
                    FilterChip(
                        selected = filter.cuisine.isEmpty(),
                        onClick = { viewModel.onCuisineChange("") },
                        label = { Text("All cuisines") }
                    )
                }
                items(cuisines) { cuisine ->
                    FilterChip(
                        selected = filter.cuisine == cuisine,
                        onClick = {
                            viewModel.onCuisineChange(if (filter.cuisine == cuisine) "" else cuisine)
                        },
                        label = { Text(cuisine) }
                    )
                }
            }

            if (restaurants.isEmpty()) {
                EmptyState(isFiltered = filter.isActive)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(restaurants, key = { it.id }) { restaurant ->
                        RestaurantRow(
                            restaurant = restaurant,
                            onClick = { onRestaurantClick(restaurant.id) },
                            onToggleFavorite = { viewModel.toggleFavorite(restaurant) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(isFiltered: Boolean) {
    Column(
        modifier = Modifier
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
    restaurant: Restaurant,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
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
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(restaurant.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${restaurant.cuisine} · ${restaurant.address}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (restaurant.isVisited) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = "Visited",
                        tint = MaterialTheme.colorScheme.primary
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
