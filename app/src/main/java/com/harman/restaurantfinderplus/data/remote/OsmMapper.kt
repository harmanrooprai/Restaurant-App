package com.harman.restaurantfinderplus.data.remote

import com.harman.restaurantfinderplus.data.Restaurant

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
            sourceType = Restaurant.SOURCE_OSM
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

    private const val UNKNOWN_CUISINE = "Unknown"
}
