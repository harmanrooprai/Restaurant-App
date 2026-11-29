package app.restaurantfinder.data

import java.net.URLEncoder

/**
 * Builds a Google Maps URL for a venue.
 *
 * Maps URLs are a documented, keyless interface - no API key, no billing account, nothing
 * to register - so this stays inside the same constraint as the rest of the app. Android
 * routes the link to the Google Maps app when it is installed and to a browser when it
 * isn't, which is why an `https` URL is used rather than a `geo:` URI: `geo:` needs a
 * maps app to exist, and silently fails on a device with none.
 *
 * Deliberately pure, with no Android types. `android.net.Uri` is stubbed in the unit-test
 * source set and throws "not mocked" on every call, so building the URL here with
 * [URLEncoder] is what makes it testable off-device; [android.net.Uri.parse] stays at the
 * point the intent is actually launched.
 */
object MapsLink {

    private const val SEARCH_BASE = "https://www.google.com/maps/search/?api=1&query="

    /**
     * Returns null when there is nothing to point at, so the caller can hide the control
     * rather than offer a link to nowhere.
     *
     * Name plus address is preferred over coordinates because it resolves to the actual
     * business listing - reviews, hours, phone number - whereas coordinates only drop an
     * unnamed pin. Coordinates are the fallback for the majority of OSM venues, which
     * carry no address tags at all.
     */
    fun urlFor(restaurant: Restaurant): String? {
        val query = queryFor(restaurant) ?: return null
        return SEARCH_BASE + encode(query)
    }

    internal fun queryFor(restaurant: Restaurant): String? {
        val address = restaurant.address.trim()
        val name = restaurant.name.trim()

        return when {
            address.isNotEmpty() && name.isNotEmpty() -> "$name, $address"
            address.isNotEmpty() -> address
            restaurant.hasLocation -> "${restaurant.latitude},${restaurant.longitude}"
            else -> null
        }
    }

    /**
     * URLEncoder is form encoding, which differs from URL encoding in one place that
     * matters here: it emits `+` for a space, which Google Maps reads literally inside a
     * venue name.
     */
    internal fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
