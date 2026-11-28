package app.restaurantfinder.ui.screens

import android.content.Context
import android.content.Intent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.restaurantfinder.data.Collection
import app.restaurantfinder.data.FriendReview
import app.restaurantfinder.data.UserProfile
import app.restaurantfinder.data.Restaurant
import app.restaurantfinder.data.RestaurantRepository
import app.restaurantfinder.data.ReviewLink
import app.restaurantfinder.ui.RestaurantViewModel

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
    val allCollections by viewModel.collections.collectAsStateWithLifecycle()

    val memberFlow = remember(restaurantId) { viewModel.collectionsFor(restaurantId) }
    val memberCollections by memberFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    var showNewCollectionDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val profile = remember(context) { UserProfile(context) }
    var showNameDialog by remember { mutableStateOf(false) }

    val friendReviewsFlow = remember(restaurantId) { viewModel.friendReviewsFor(restaurantId) }
    val friendReviews by friendReviewsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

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
                },
                actions = {
                    restaurant?.let { current ->
                        IconButton(
                            onClick = {
                                // Ask for a name once, so shared reviews arrive attributed
                                // rather than as "Someone".
                                if (profile.hasDisplayName) {
                                    context.shareReview(current, profile.displayName)
                                } else {
                                    showNameDialog = true
                                }
                            }
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "Share this review")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (showNameDialog) {
            DisplayNameDialog(
                initial = profile.displayName,
                onConfirm = { name ->
                    profile.displayName = name
                    showNameDialog = false
                    restaurant?.let { context.shareReview(it, profile.displayName) }
                },
                onDismiss = { showNameDialog = false }
            )
        }

        if (showNewCollectionDialog) {
            NewCollectionDialog(
                onConfirm = { name ->
                    restaurant?.let { viewModel.createCollectionWith(it.id, name) }
                    showNewCollectionDialog = false
                },
                onDismiss = { showNewCollectionDialog = false }
            )
        }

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

            Text("Your rating", style = MaterialTheme.typography.titleSmall)
            RatingRow(
                rating = current.rating,
                onRate = { viewModel.setRating(current, it) }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

            CollectionsSection(
                allCollections = allCollections,
                memberOf = memberCollections,
                onToggle = { collectionId, member ->
                    viewModel.setInCollection(current.id, collectionId, member)
                },
                onCreate = { showNewCollectionDialog = true }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

            FriendReviewsSection(
                reviews = friendReviews,
                onDelete = viewModel::deleteFriendReview
            )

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

/**
 * Membership toggles for the user's collections, plus the only route to creating one.
 * Chips rather than a dropdown because a restaurant can sit in several at once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollectionsSection(
    allCollections: List<Collection>,
    memberOf: List<Collection>,
    onToggle: (collectionId: Long, member: Boolean) -> Unit,
    onCreate: () -> Unit
) {
    val memberIds = memberOf.map { it.id }.toSet()

    Text("Collections", style = MaterialTheme.typography.titleSmall)

    if (allCollections.isEmpty()) {
        Text(
            text = "No collections yet.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp)
        )
    }

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        allCollections.forEach { collection ->
            val isMember = collection.id in memberIds
            FilterChip(
                selected = isMember,
                onClick = { onToggle(collection.id, !isMember) },
                label = { Text(collection.name) }
            )
        }
        AssistChip(
            onClick = onCreate,
            label = { Text("New collection") },
            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) }
        )
    }
}

@Composable
private fun NewCollectionDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New collection") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text("Date night, Cheap lunch…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Five tappable stars. Tapping the current rating clears it, since there is otherwise no
 * way back to "unrated" once a star has been pressed.
 */
@Composable
private fun RatingRow(
    rating: Int,
    onRate: (Int) -> Unit
) {
    Row(modifier = Modifier.padding(top = 4.dp)) {
        (1..RestaurantRepository.MAX_RATING).forEach { star ->
            IconButton(
                onClick = { onRate(star) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = if (star <= rating) {
                        Icons.Filled.Star
                    } else {
                        Icons.Filled.StarBorder
                    },
                    contentDescription = "Rate $star out of ${RestaurantRepository.MAX_RATING}",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * Hands the review to the Android share sheet.
 *
 * Plain text rather than a bare URL, so the message is readable even to someone without
 * the app - the link is an extra, not the whole payload.
 */
private fun Context.shareReview(restaurant: Restaurant, sender: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, restaurant.name)
        putExtra(Intent.EXTRA_TEXT, ReviewLink.shareText(restaurant, sender))
    }
    startActivity(Intent.createChooser(intent, "Share review"))
}

/**
 * Reviews other people have shared with you for this place.
 *
 * Kept visually distinct from your own rating above: these are opinions you received, and
 * conflating them with your own would be the one thing this section must not do.
 */
@Composable
private fun FriendReviewsSection(
    reviews: List<FriendReview>,
    onDelete: (Long) -> Unit
) {
    Text("Friends' reviews", style = MaterialTheme.typography.titleSmall)

    if (reviews.isEmpty()) {
        Text(
            text = "None yet. Shared reviews you open will appear here.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp)
        )
        return
    }

    reviews.forEach { review ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = review.reviewerName + "  " + starsFor(review.rating),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                if (review.note.isNotBlank()) {
                    Text(review.note, style = MaterialTheme.typography.bodyMedium)
                }
            }
            IconButton(onClick = { onDelete(review.id) }) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Remove " + review.reviewerName + "'s review"
                )
            }
        }
    }
}

private fun starsFor(rating: Int): String =
    if (rating <= 0) {
        ""
    } else {
        "★".repeat(rating) + "☆".repeat(RestaurantRepository.MAX_RATING - rating)
    }

/** Asked once, before the first share, so reviews arrive with a name on them. */
@Composable
private fun DisplayNameDialog(
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your name") },
        text = {
            Column {
                Text(
                    text = "Shown to whoever you send reviews to.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(UserProfile.MAX_NAME_LENGTH) },
                    placeholder = { Text("Sam") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text("Share")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
