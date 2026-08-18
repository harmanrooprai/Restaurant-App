package com.harman.restaurantfinderplus.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import com.harman.restaurantfinderplus.data.Restaurant
import com.harman.restaurantfinderplus.ui.RestaurantViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionDetailScreen(
    viewModel: RestaurantViewModel,
    collectionId: Long,
    onRestaurantClick: (Long) -> Unit,
    onBack: () -> Unit
) {
    // remember(id) so recomposition reuses the same Flows rather than rebuilding queries.
    val collectionFlow = remember(collectionId) { viewModel.collection(collectionId) }
    val collection by collectionFlow.collectAsStateWithLifecycle(initialValue = null)

    val contentsFlow = remember(collectionId) { viewModel.collectionContents(collectionId) }
    val restaurants by contentsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val filter by viewModel.collectionFilter.collectAsStateWithLifecycle()
    val cuisines by viewModel.cuisines.collectAsStateWithLifecycle()
    val venueTypes by viewModel.venueTypes.collectAsStateWithLifecycle()

    // Filters live in the ViewModel so they survive rotation, which means they must be
    // cleared on entry or the previous collection's narrowing would silently apply here.
    LaunchedEffect(collectionId) {
        viewModel.resetCollectionFilters()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(collection?.name ?: "Collection") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {
            OutlinedTextField(
                value = filter.query,
                onValueChange = viewModel::onCollectionQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search in this collection") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CollectionFilterDropdown(
                    label = "Cuisine",
                    selected = filter.cuisine,
                    options = cuisines,
                    allLabel = "All cuisines",
                    optionLabel = { it },
                    onSelect = viewModel::onCollectionCuisineChange,
                    modifier = Modifier.weight(1f)
                )
                CollectionFilterDropdown(
                    label = "Type",
                    selected = filter.venueType,
                    options = venueTypes,
                    allLabel = "All types",
                    optionLabel = { Restaurant.venueTypeLabel(it) },
                    onSelect = viewModel::onCollectionVenueTypeChange,
                    modifier = Modifier.weight(1f)
                )
            }

            if (restaurants.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (filter.query.isNotEmpty() ||
                            filter.cuisine.isNotEmpty() ||
                            filter.venueType.isNotEmpty()
                        ) {
                            "Nothing in this collection matches those filters."
                        } else {
                            "This collection is empty. Add restaurants from their detail screen."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(restaurants, key = { it.id }) { restaurant ->
                        CollectionMemberRow(
                            restaurant = restaurant,
                            onClick = { onRestaurantClick(restaurant.id) },
                            onRemove = {
                                viewModel.removeFromCollection(restaurant.id, collectionId)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionMemberRow(
    restaurant: Restaurant,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(restaurant.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = restaurant.cuisine + " · " +
                        restaurant.address.ifBlank { "Address not listed" },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Filled.RemoveCircleOutline,
                    // Names the collection action, not deletion - the restaurant itself
                    // stays in the database.
                    contentDescription = "Remove " + restaurant.name + " from this collection"
                )
            }
        }
    }
}

/**
 * Thin wrapper over the shared Dropdown, adding the "all" entry that clears the filter.
 * Empty string is the no-filter value the DAO query already understands.
 */
@Composable
private fun CollectionFilterDropdown(
    label: String,
    selected: String,
    options: List<String>,
    allLabel: String,
    optionLabel: (String) -> String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Dropdown(
        label = label,
        selectedLabel = if (selected.isEmpty()) allLabel else optionLabel(selected),
        options = listOf("") + options,
        optionLabel = { if (it.isEmpty()) allLabel else optionLabel(it) },
        onSelect = onSelect,
        modifier = modifier
    )
}
