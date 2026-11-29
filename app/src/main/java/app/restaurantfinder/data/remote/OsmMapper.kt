package app.restaurantfinder.data.remote

import app.restaurantfinder.data.GeoPoint
import app.restaurantfinder.data.Restaurant

/**
 * Converts Overpass elements into [Restaurant] rows.
 *
 * OSM is crowd-sourced, so almost nothing is guaranteed: an element may have no tags at
 * all, no name, no coordinates (if it's a way and the query forgot `out center`), a
 * semicolon-delimited list where you expected one cuisine, or an address split across
 * four separate `addr:*` tags with any subset present.
 */
object OsmMapper {

    fun toRestaurants(response: OverpassResponse): List<Restaurant> =
        response.elements.orEmpty()
            .mapNotNull { toRestaurant(it) }
            .distinctBy { it.osmId }
            // The same place is occasionally mapped as both a node and a building way,
            // which get different ids. Deduping on name plus a coarse location catches
            // that. Note this deliberately does NOT key on address: most OSM entries have
            // no address tags, so two distinct branches of one chain would collide.
            .distinctBy { Triple(it.name, it.latitude.coarse(), it.longitude.coarse()) }

    /** ~100m buckets, enough to treat a double-mapped place as one entry. */
    private fun Double.coarse(): Long = Math.round(this * 1_000)

    private fun toRestaurant(element: OverpassElement): Restaurant? {
        val osmId = element.id ?: return null
        val latitude = element.lat ?: element.center?.lat ?: return null
        val longitude = element.lon ?: element.center?.lon ?: return null

        val tags = element.tags.orEmpty()

        // An unnamed row is useless in a searchable list, so drop it rather than
        // filling the UI with "Unnamed restaurant" entries.
        val name = tags["name"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        return Restaurant(
            osmId = osmId,
            name = name,
            cuisine = parseCuisine(tags["cuisine"]),
            address = parseAddress(tags),
            latitude = latitude,
            longitude = longitude,
            // Falls back to restaurant, which is what the query asked for if the tag is
            // somehow absent from the response.
            venueType = tags["amenity"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: Restaurant.VENUE_RESTAURANT,
            sourceType = Restaurant.SOURCE_OSM,
            osmType = element.type?.trim()?.lowercase().orEmpty()
        )
    }

    /**
     * Maps one element fetched by id, for resolving a venue from a shared review link.
     *
     * Looser than [toRestaurant] on purpose. That one drops an element with no `name` tag
     * or no coordinates, which is right for a neighbourhood search: such a row would be
     * unusable in a list of places. But a by-id fetch is not a search - the caller asked
     * for this specific element and the link already supplies a name and, usually,
     * coordinates. Dropping the element here meant discarding a *successful* lookup of a
     * way-mapped venue simply because the way carried no name, and falling back to a
     * sparse placeholder instead.
     *
     * [fallbackName] and [fallbackPoint] come from the link. The result is unlocated only
     * when neither OSM nor the link knows where the place is.
     */
    fun toSharedVenue(
        response: OverpassResponse,
        osmId: Long,
        fallbackName: String,
        fallbackAddress: String,
        fallbackPoint: GeoPoint?
    ): Restaurant? {
        val elements = response.elements.orEmpty().filter { it.id == osmId }
        if (elements.isEmpty()) return null

        // Node and way ids come from separate spaces, so a type-less query for an id can
        // return two different real venues. Preferring the one whose name matches the
        // link stops the wrong place being imported under a plausible name.
        val element = elements.firstOrNull { candidate ->
            candidate.tags?.get("name")?.trim().equals(fallbackName.trim(), ignoreCase = true)
        } ?: elements.first()

        val tags = element.tags.orEmpty()
        val point = element.lat?.let { lat ->
            element.lon?.let { lon -> GeoPoint(lat, lon) }
        }
            ?: element.center?.let { centre ->
                centre.lat?.let { lat -> centre.lon?.let { lon -> GeoPoint(lat, lon) } }
            }
            ?: fallbackPoint

        return Restaurant(
            osmId = osmId,
            name = tags["name"]?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName,
            cuisine = parseCuisine(tags["cuisine"]),
            address = parseAddress(tags).ifBlank { fallbackAddress },
            latitude = point?.latitude ?: 0.0,
            longitude = point?.longitude ?: 0.0,
            venueType = tags["amenity"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: Restaurant.VENUE_RESTAURANT,
            sourceType = Restaurant.SOURCE_OSM,
            hasLocation = point != null,
            osmType = element.type?.trim()?.lowercase().orEmpty()
        )
    }

    /**
     * `cuisine` is a semicolon-delimited list of lowercase, underscore-joined values,
     * e.g. "italian;pizza" or "middle_eastern". Keep the first value so it groups
     * cleanly in the cuisine filter, and make it presentable.
     */
    internal fun parseCuisine(raw: String?): String {
        val first = raw?.split(';')
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return UNKNOWN_CUISINE

        return first.split('_', ' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word ->
                word.lowercase().replaceFirstChar { it.uppercase() }
            }
    }

    /**
     * Assembles a street address from whichever `addr:*` tags happen to be present,
     * falling back to `addr:full` and then to a bare city name.
     */
    private fun parseAddress(tags: Map<String, String>): String {
        tags["addr:full"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }

        val houseNumber = tags["addr:housenumber"]?.trim().orEmpty()
        val street = tags["addr:street"]?.trim().orEmpty()
        val city = tags["addr:city"]?.trim().orEmpty()

        val streetLine = listOf(houseNumber, street)
            .filter { it.isNotEmpty() }
            .joinToString(" ")

        // Empty rather than a "not listed" label: storing display copy in the database
        // would mean detecting a missing address by string-matching UI text, and there is
        // a real difference between "we have no address" and "the address is that phrase".
        return listOf(streetLine, city)
            .filter { it.isNotEmpty() }
            .joinToString(", ")
    }

    /** Shared with the link-import path, which also has no cuisine to work from. */
    internal const val UNKNOWN_CUISINE = "Unknown"
}
