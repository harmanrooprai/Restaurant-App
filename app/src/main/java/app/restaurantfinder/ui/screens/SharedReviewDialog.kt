package app.restaurantfinder.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.restaurantfinder.data.ReviewLink
import app.restaurantfinder.data.SharedReview
import app.restaurantfinder.ui.SharedReviewUiState

/**
 * Confirms a review that arrived by link, before anything is written.
 *
 * Deliberately a dialog rather than a screen. A link can arrive at any moment, including
 * while the app is cold-starting, and a dialog can appear over whatever is already there
 * without disturbing the back stack - which is what previously picked up a duplicate
 * entry on every rotation.
 *
 * The important property is that everything here except the lookup comes out of the link
 * itself, so the dialog is on screen before any network call starts. Finding the venue
 * can take seconds; the app used to spend them looking like nothing had happened.
 */
@Composable
fun SharedReviewDialog(
    state: SharedReviewUiState,
    onAccept: (SharedReview) -> Unit,
    onSaveAnyway: (SharedReview) -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        // Ready navigates, so showing a dialog over the transition would only flicker.
        is SharedReviewUiState.Idle, is SharedReviewUiState.Ready -> return

        is SharedReviewUiState.Offered -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("${state.shared.sender} shared a review") },
            text = { SharedReviewSummary(state.shared) },
            confirmButton = {
                TextButton(onClick = { onAccept(state.shared) }) { Text("Add review") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Not now") }
            }
        )

        is SharedReviewUiState.Finding -> AlertDialog(
            // Not dismissable: a lookup is already in flight and writing its result to a
            // dialog the user has closed would be worse than making them wait.
            onDismissRequest = {},
            title = { Text(state.shared.name) },
            text = {
                Column {
                    SharedReviewSummary(state.shared)
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        Text(
                            text = "Finding this place on OpenStreetMap…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {}
        )

        is SharedReviewUiState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Couldn't find that place") },
            text = {
                Column {
                    SharedReviewSummary(state.shared)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(text = state.message, style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "You can keep the review anyway - it will be saved with " +
                            "the details from the link, and filled in next time the place " +
                            "turns up in a search.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onAccept(state.shared) }) { Text("Try again") }
            },
            dismissButton = {
                TextButton(onClick = { onSaveAnyway(state.shared) }) { Text("Save it anyway") }
            }
        )
    }
}

/**
 * The venue and the friend's opinion, entirely from the link.
 *
 * The address is the reason links carry one at all: most OSM venues have no address tags,
 * so without it the recipient would see a bare name here and, often, nothing more even
 * after the lookup finished.
 */
@Composable
private fun SharedReviewSummary(shared: SharedReview) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = shared.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )

        if (shared.address.isNotBlank()) {
            Text(
                text = shared.address,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        ReviewLink.stars(shared.rating).takeIf { it.isNotEmpty() }?.let { stars ->
            Text(
                text = stars,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (shared.note.isNotBlank()) {
            Text(
                text = "“${shared.note}”",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
