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
    val sender: String,
    /**
     * The sender's address for the venue, if they had one.
     *
     * Over half of OSM venues carry no `addr:*` tags, so the sender's copy - which may
     * itself have come from a reverse-geocode lookup - is often the only address either
     * side will ever have. Empty when the link predates this field.
     */
    val address: String = "",
    /**
     * Where the sender had the venue. Null when the link carried no coordinates, which
     * means a lookup failure leaves the recipient with nothing to place on a map.
     */
    val latitude: Double? = null,
    val longitude: Double? = null,
    /**
     * Which OSM element kind the id refers to: "n", "w" or "r". Null for links that
     * predate it, in which case all three have to be tried.
     */
    val elementType: String? = null
) {
    /** Coordinates are only usable as a pair. */
    val point: GeoPoint?
        get() = if (latitude != null && longitude != null) {
            GeoPoint(latitude, longitude)
        } else {
            null
        }
}

/**
 * Encodes a review into a shareable link and back.
 *
 * The OSM id is what identifies the venue, so the bulk of its record - cuisine, opening
 * hours, exact geometry - is recovered from OpenStreetMap rather than carried, which is
 * what keeps the link short enough to paste into a message. Name, address and coordinates
 * ride along anyway because they are small, and they are what lets the recipient see a
 * real place immediately, before any network call, and still have something usable if
 * every lookup fails.
 *
 * The payload lives in the URL *fragment*, which browsers never send to the server - so
 * even though the landing page is hosted, review text never reaches the host.
 */
object ReviewLink {

    /**
     * Bumped only when the payload's *meaning* changes, so an older app refuses rather
     * than misreading it.
     *
     * Deliberately still 2 after address, coordinates and element type were added:
     * [decode] only reads keys it knows about, so extra keys are invisible to an older
     * build, which renders such a link exactly as it did before. Bumping would have
     * killed every link already sent, for no benefit.
     */
    const val VERSION = 2

    const val SCHEME_LINK_PREFIX = "restaurantfinder://r#"

    /**
     * Where the web fallback lives. A single constant so pointing it at a different host
     * stays a one-line change.
     */
    const val WEB_LINK_PREFIX = "https://restaurant-app-562.pages.dev/r#"

    /**
     * Past this the link becomes unwieldy to paste and some apps truncate it, so the
     * caller falls back to sharing plain text instead of emitting something broken.
     */
    const val MAX_NOTE_LENGTH = 280

    /** Long enough for any real street address, short enough to keep links pasteable. */
    const val MAX_ADDRESS_LENGTH = 120

    /**
     * Venue names are not user-authored here, but they arrive from outside the app and
     * land straight in a database column, so they are bounded like every other field.
     */
    const val MAX_NAME_LENGTH = 120

    /** Shown when a link carries no sender name. */
    const val UNKNOWN_SENDER = "Someone"

    /**
     * ~0.1 m. Full double precision would add a dozen characters per coordinate to carry
     * noise far below the accuracy of the underlying OSM data.
     */
    private const val COORDINATE_DECIMALS = 6

    /** OSM element kinds, one character each to keep the payload small. */
    const val TYPE_NODE = "n"
    const val TYPE_WAY = "w"
    const val TYPE_RELATION = "r"

    private val ELEMENT_TYPES = setOf(TYPE_NODE, TYPE_WAY, TYPE_RELATION)

    /** Maps the `type` Overpass returns onto the single character carried in a link. */
    fun elementTypeFor(osmType: String?): String? = when (osmType?.trim()?.lowercase()) {
        "node" -> TYPE_NODE
        "way" -> TYPE_WAY
        "relation" -> TYPE_RELATION
        else -> null
    }

    private fun round(value: Double): Double {
        var factor = 1.0
        repeat(COORDINATE_DECIMALS) { factor *= 10 }
        return Math.round(value * factor) / factor
    }

    fun encode(restaurant: Restaurant, sender: String): String? {
        val osmId = restaurant.osmId ?: return null
        val note = restaurant.personalNote.trim()
        if (note.length > MAX_NOTE_LENGTH) return null

        val json = JSONObject()
            .put("v", VERSION)
            .put("osm", osmId)
            .put("n", restaurant.name.take(MAX_NAME_LENGTH))
            .put("r", restaurant.rating)
            .put("x", note)
            .put("s", sender.trim().take(UserProfile.MAX_NAME_LENGTH))

        restaurant.address.trim().takeIf { it.isNotEmpty() }?.let {
            json.put("a", it.take(MAX_ADDRESS_LENGTH))
        }

        // An unlocated row has nothing worth sending: 0,0 would hand the recipient a
        // coordinate in the Gulf of Guinea dressed up as a real location.
        if (restaurant.hasLocation) {
            json.put("y", round(restaurant.latitude))
            json.put("g", round(restaurant.longitude))
        }

        elementTypeFor(restaurant.osmType)?.let { json.put("t", it) }

        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(json.toString().toByteArray(StandardCharsets.UTF_8))
    }

    /**
     * Returns null for anything malformed rather than throwing.
     *
     * This string arrives from outside the app - a link someone was sent, possibly
     * mangled by a messaging client or crafted deliberately - so every field is treated as
     * untrusted: bounded in length, clamped to range, and never allowed to crash the app.
     */
    fun decode(payload: String): SharedReview? {
        val trimmed = payload.substringAfter('#').trim().ifEmpty { return null }

        val json = try {
            val bytes = Base64.getUrlDecoder().decode(trimmed)
            JSONObject(String(bytes, StandardCharsets.UTF_8))
        } catch (e: Exception) {
            return null
        }

        // A payload whose meaning differs from this build's could mean fields interpreted
        // wrongly, so refuse rather than silently showing a misread review. Unknown extra
        // keys are not a meaning change and are simply ignored.
        if (json.optInt("v", 0) != VERSION) return null

        val osmId = json.optLong("osm", 0L).takeIf { it != 0L } ?: return null
        val name = json.optString("n").trim().take(MAX_NAME_LENGTH).ifEmpty { return null }

        return SharedReview(
            osmId = osmId,
            name = name,
            rating = json.optInt("r", 0).coerceIn(0, RestaurantRepository.MAX_RATING),
            note = json.optString("x").trim().take(MAX_NOTE_LENGTH),
            sender = json.optString("s").trim().take(UserProfile.MAX_NAME_LENGTH)
                .ifEmpty { UNKNOWN_SENDER },
            address = json.optString("a").trim().take(MAX_ADDRESS_LENGTH),
            // optDouble yields NaN for an absent key rather than throwing or returning
            // null, so the absence has to be tested for explicitly.
            latitude = json.optDouble("y").takeIf { !it.isNaN() && it in -90.0..90.0 },
            longitude = json.optDouble("g").takeIf { !it.isNaN() && it in -180.0..180.0 },
            elementType = json.optString("t").trim().lowercase().takeIf { it in ELEMENT_TYPES }
        )
    }

    /** The link itself, or null when the review is too long to encode. */
    fun shareUrl(restaurant: Restaurant, sender: String): String? =
        encode(restaurant, sender)?.let { WEB_LINK_PREFIX + it }

    /**
     * The star row, shared by the message body and every on-screen use.
     *
     * One implementation rather than the three that had accumulated, so a shared review
     * reads the same in a text message, in the confirm dialog and on the detail screen.
     */
    fun stars(rating: Int): String =
        if (rating <= 0) {
            ""
        } else {
            "★".repeat(rating) +
                "☆".repeat(RestaurantRepository.MAX_RATING - rating)
        }

    /**
     * The message body. Carries a readable summary alongside the link so a recipient
     * without the app still gets something useful rather than an opaque URL.
     */
    fun shareText(restaurant: Restaurant, sender: String): String {
        val starRow = stars(restaurant.rating).takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()
        val where = restaurant.address.takeIf { it.isNotBlank() }?.let { " - $it" }.orEmpty()
        val note = restaurant.personalNote.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { "\n\"$it\"" }
            .orEmpty()

        return buildString {
            append(restaurant.name).append(starRow).append(where).append(note)
            shareUrl(restaurant, sender)?.let { append("\n\n").append(it) }
        }
    }
}
