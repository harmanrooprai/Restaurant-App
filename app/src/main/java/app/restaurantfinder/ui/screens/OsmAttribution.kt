package app.restaurantfinder.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

/**
 * Credit for the data the whole app is built on.
 *
 * This is a condition of using OpenStreetMap, not a courtesy: the data is licensed under
 * the ODbL, which requires attribution, and the tiles come with the same obligation. The
 * app had none anywhere a user could see - the only mentions of OpenStreetMap were code
 * comments, spinner labels and error messages, none of which is attribution.
 *
 * "© OpenStreetMap contributors" is the wording the OSM Foundation's guideline names as
 * acceptable, and the link to the copyright page is what makes it usable rather than
 * decorative.
 *
 * Placed once in the shared column beneath the List/Map tabs rather than per tab, so it
 * sits adjacent to both the rendered map and the venue data without being drawn twice and
 * without costing height on each screen separately. osmdroid's own CopyrightOverlay would
 * cover only the map, and its text is not tappable.
 */
@Composable
internal fun OsmAttribution(modifier: Modifier = Modifier) {
    val context = LocalContext.current

    Text(
        text = "© OpenStreetMap contributors",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        textDecoration = TextDecoration.Underline,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Open the OpenStreetMap copyright page") {
                context.openOsmCopyright()
            }
            .padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

/** Where the licence actually lives, as the attribution guideline asks. */
private const val OSM_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"

private fun Context.openOsmCopyright() {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OSM_COPYRIGHT_URL)))
    } catch (e: ActivityNotFoundException) {
        // A device with no browser at all. Showing the URL is still attribution the user
        // can act on, which silently doing nothing would not be.
        Toast.makeText(this, OSM_COPYRIGHT_URL, Toast.LENGTH_LONG).show()
    }
}
