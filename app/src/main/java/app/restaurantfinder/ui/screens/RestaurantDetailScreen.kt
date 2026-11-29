package app.restaurantfinder.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import app.restaurantfinder.data.MapsLink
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
    /**
     * Whose review brought us here, when the screen was opened from a shared link. Their
     * entry is called out, so an arriving review is visible instead of sitting anonymously
     * in a list of them.
     */
    highlightReviewer: String? = null,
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
                // Scrollable because the content outgrew the screen: friends' reviews
                // already ran off the bottom before the Maps button was added.
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text(current.cuisine, style = MaterialTheme.typography.titleMedium)

            AddressRow(
                restaurant = current,
                resolving = resolvingAddressFor == current.id,
                onRetry = { viewModel.retryAddressLookup(current) },
                onSearchOsm = { viewModel.searchByName(current.name) }
            )

            MapsButton(restaurant = current)

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusToggle(
                    label = "Favorite",
                    checked = current.isFavorite,
                    onIcon = Icons.Filled.Favorite,
                    offIcon = Icons.Filled.FavoriteBorder,
                    onToggle = { viewModel.toggleFavorite(current) },
                    modifier = Modifier.weight(1f)
                )
                StatusToggle(
                    label = "Visited",
                    checked = current.isVisited,
                    onIcon = Icons.Filled.Visibility,
                    offIcon = Icons.Filled.VisibilityOff,
                    onToggle = { viewModel.toggleVisited(current) },
                    modifier = Modifier.weight(1f)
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
                highlightReviewer = highlightReviewer,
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

            // This screen's name, address and cuisine are all OpenStreetMap data, so the
            // same credit is owed here as on the map.
            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            OsmAttribution()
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
 * Opens a URL in whatever handles it.
 *
 * No `<queries>` manifest entry and no resolveActivity check. Package-visibility
 * filtering applies to PackageManager queries, not to dispatching an implicit intent, so
 * asking first would return nothing even when a handler exists and would hide the button
 * on exactly the devices where it works. Catching the failure instead is both simpler and
 * correct - a device with no browser and no maps app is the only case that reaches it.
 */
private fun Context.openUrl(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, "No app available to open maps", Toast.LENGTH_SHORT).show()
    }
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
    highlightReviewer: String?,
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
        val isNew = highlightReviewer != null &&
            review.reviewerName.equals(highlightReviewer, ignoreCase = true)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = review.reviewerName + "  " + ReviewLink.stars(review.rating),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = if (isNew) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                if (review.note.isNotBlank()) {
                    Text(review.note, style = MaterialTheme.typography.bodyMedium)
                }
                // Says which of several reviews is the one that just arrived, which the
                // list order alone does not: it is sorted by arrival, but re-opening an
                // older link moves that one back to the top too.
                if (isNew) {
                    Text(
                        text = "Just added from their link",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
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

/**
 * The address, and what to do when there isn't one.
 *
 * Three outcomes rather than two, because they need different offers. A blank address on
 * a located venue can be looked up again; a venue no lookup could place has no
 * coordinates to look up, so offering Retry there would be offering something that cannot
 * work, and the useful action is to go searching OSM for the name instead.
 */
@Composable
private fun AddressRow(
    restaurant: Restaurant,
    resolving: Boolean,
    onRetry: () -> Unit,
    onSearchOsm: () -> Unit
) {
    if (restaurant.address.isNotBlank()) {
        Text(restaurant.address, style = MaterialTheme.typography.bodyMedium)
        return
    }

    if (resolving) {
        Text("Looking up address…", style = MaterialTheme.typography.bodyMedium)
        return
    }

    if (!restaurant.hasLocation) {
        Text(
            text = "Not found on OpenStreetMap yet",
            style = MaterialTheme.typography.bodyMedium
        )
        TextButton(onClick = onSearchOsm, contentPadding = PaddingValues(0.dp)) {
            Text("Search OpenStreetMap for this name")
        }
        return
    }

    Text("Address not listed", style = MaterialTheme.typography.bodyMedium)
    TextButton(onClick = onRetry, contentPadding = PaddingValues(0.dp)) {
        Text("Look up address")
    }
}

/**
 * Hands the place to Google Maps.
 *
 * Hidden rather than disabled when there is nothing to hand over, which only happens for
 * a venue imported from a link that carried no coordinates and whose lookups all failed.
 */
@Composable
private fun MapsButton(restaurant: Restaurant) {
    val context = LocalContext.current
    val url = MapsLink.urlFor(restaurant) ?: return

    OutlinedButton(
        onClick = { context.openUrl(url) },
        modifier = Modifier.padding(top = 12.dp)
    ) {
        Icon(
            Icons.Filled.Place,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Text("Open in Google Maps", modifier = Modifier.padding(start = 8.dp))
    }
}

/** Favorite and visited as icon toggles, so their state reads at a glance. */
@Composable
private fun StatusToggle(
    label: String,
    checked: Boolean,
    onIcon: androidx.compose.ui.graphics.vector.ImageVector,
    offIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = checked,
        onClick = onToggle,
        modifier = modifier,
        label = { Text(label) },
        leadingIcon = {
            Icon(
                imageVector = if (checked) onIcon else offIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
    )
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
