package com.harman.restaurantfinderplus.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.harman.restaurantfinderplus.ui.RestaurantViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestaurantDetailScreen(
    viewModel: RestaurantViewModel,
    restaurantId: Long,
    onBack: () -> Unit
) {
    // remember(id) so recomposition reuses the same Flow instead of rebuilding a query.
    val restaurantFlow = remember(restaurantId) { viewModel.restaurantById(restaurantId) }
    val restaurant by restaurantFlow.collectAsStateWithLifecycle(initialValue = null)

    val resolvingAddressFor by viewModel.resolvingAddress.collectAsStateWithLifecycle()

    var noteText by remember { mutableStateOf("") }
    LaunchedEffect(restaurant?.id) {
        noteText = restaurant?.personalNote.orEmpty()
    }

    // Most OSM restaurants carry no address tags, so fill the gap on open.
    LaunchedEffect(restaurant?.id) {
        restaurant?.let(viewModel::resolveAddressIfMissing)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(restaurant?.name ?: "Restaurant") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        val current = restaurant
        if (current == null) {
            Column(modifier = Modifier.padding(innerPadding).fillMaxSize().padding(16.dp)) {
                Text("Loading…")
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Text(current.cuisine, style = MaterialTheme.typography.titleMedium)
            Text(
                text = current.address.ifBlank {
                    if (resolvingAddressFor == current.id) {
                        "Looking up address…"
                    } else {
                        "Address not listed"
                    }
                },
                style = MaterialTheme.typography.bodyMedium
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Favorite", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = current.isFavorite,
                    onCheckedChange = { viewModel.toggleFavorite(current) }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Visited", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = current.isVisited,
                    onCheckedChange = { viewModel.toggleVisited(current) }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

            Text("Personal notes", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = noteText,
                onValueChange = {
                    noteText = it
                    viewModel.updateNote(current, it)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                placeholder = { Text("Add a note about this place…") },
                minLines = 3
            )
        }
    }
}
