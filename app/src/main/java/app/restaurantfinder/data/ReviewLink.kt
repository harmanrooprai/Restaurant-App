package app.restaurantfinder.data

import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.Base64

/** A review received from someone else's link. */
data class SharedReview(
    val osmId: Long,
    val name: String,
    val rating: Int,
    val note: String,
    /** Who shared it. Falls back when a link carries no sender. */
    val sender: String
)

/**
 * Encodes a review into a shareable link and back.
 *
 * Only the OSM id travels, not the venue: the name, address, cuisine and coordinates are
 * all recoverable from OpenStreetMap by id, which is what keeps the link short enough to
 * paste into a message. The name is carried purely so the recipient sees something
 * meaningful before the network lookup finishes.
 *
 * The payload lives in the URL *fragment*, which browsers never send to the server - so
 * even once the landing page is hosted, review text never reaches the host.
 */
object ReviewLink {

    /** Bumped if the payload shape changes; older apps then refuse rather than misread. */
    const val VERSION = 2

    const val SCHEME_LINK_PREFIX = "restaurantfinder://r#"

    /**
     * Where the web fallback lives. A single constant so pointing it at a deployed host is
     * a one-line change - the app works through the custom scheme until then.
     */
    const val WEB_LINK_PREFIX = "https://restaurant-app-562.pages.dev/r#"

    /**
     * Past this the link becomes unwieldy to paste and some apps truncate it, so the
     * caller falls back to sharing plain text instead of emitting something broken.
     */
    const val MAX_NOTE_LENGTH = 280

    /** Shown when a link carries no sender name. */
    const val UNKNOWN_SENDER = "Someone"

    fun encode(restaurant: Restaurant, sender: String): String? {
        val osmId = restaurant.osmId ?: return null
        val note = restaurant.personalNote.trim()
        if (note.length > MAX_NOTE_LENGTH) return null

        val json = JSONObject()
            .put("v", VERSION)
            .put("osm", osmId)
            .put("n", restaurant.name)
            .put("r", restaurant.rating)
            .put("x", note)
            .put("s", sender.trim().take(UserProfile.MAX_NAME_LENGTH))
            .toString()

        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(json.toByteArray(StandardCharsets.UTF_8))
    }

    /**
     * Returns null for anything malformed rather than throwing.
     *
     * This string arrives from outside the app - a link someone was sent, possibly
     * mangled by a messaging client or crafted deliberately - so every field is treated as
     * untrusted and nothing here is allowed to crash the app on bad input.
     */
    fun decode(payload: String): SharedReview? {
        val trimmed = payload.substringAfter('#').trim().ifEmpty { return null }

        val json = try {
            val bytes = Base64.getUrlDecoder().decode(trimmed)
            JSONObject(String(bytes, StandardCharsets.UTF_8))
        } catch (e: Exception) {
            return null
        }

        // A newer payload may mean fields this build cannot interpret, so refuse rather
        // than silently showing a partial review.
        if (json.optInt("v", 0) != VERSION) return null

        val osmId = json.optLong("osm", 0L).takeIf { it != 0L } ?: return null
        val name = json.optString("n").trim().ifEmpty { return null }

        return SharedReview(
            osmId = osmId,
            name = name,
            rating = json.optInt("r", 0).coerceIn(0, RestaurantRepository.MAX_RATING),
            note = json.optString("x").trim().take(MAX_NOTE_LENGTH),
            sender = json.optString("s").trim().take(UserProfile.MAX_NAME_LENGTH)
                .ifEmpty { UNKNOWN_SENDER }
        )
    }

    /** The link itself, or null when the review is too long to encode. */
    fun shareUrl(restaurant: Restaurant, sender: String): String? =
        encode(restaurant, sender)?.let { WEB_LINK_PREFIX + it }

    /**
     * The message body. Carries a readable summary alongside the link so a recipient
     * without the app still gets something useful rather than an opaque URL.
     */
    fun shareText(restaurant: Restaurant, sender: String): String {
        val stars = if (restaurant.rating > 0) {
            " " + "★".repeat(restaurant.rating) +
                "☆".repeat(RestaurantRepository.MAX_RATING - restaurant.rating)
        } else {
            ""
        }
        val where = restaurant.address.takeIf { it.isNotBlank() }?.let { " - $it" }.orEmpty()
        val note = restaurant.personalNote.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { "\n\"$it\"" }
            .orEmpty()

        return buildString {
            append(restaurant.name).append(stars).append(where).append(note)
            shareUrl(restaurant, sender)?.let { append("\n\n").append(it) }
        }
    }
}
