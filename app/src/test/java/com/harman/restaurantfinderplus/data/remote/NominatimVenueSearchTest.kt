package com.harman.restaurantfinderplus.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Nominatim name search returns anything matching the text, so the filter down to food
 * venues carries real weight. Searching "BJ" against the live API returned a wholesale
 * club, a petrol station and a landuse polygon ahead of the actual restaurant.
 */
class NominatimVenueSearchTest {

    private fun venue(
        name: String? = "BJ's",
        osmClass: String? = "amenity",
        type: String? = "restaurant",
        lat: String? = "40.7",
        lon: String? = "-74.0",
        osmId: Long? = 1,
        address: NominatimAddressDto? = null,
        extratags: Map<String, String>? = null
    ) = NominatimVenueDto(
        name = name,
        displayName = "$name, Somewhere, United States",
        lat = lat,
        lon = lon,
        osmId = osmId,
        osmClass = osmClass,
        type = type,
        address = address,
        extratags = extratags
    )

    @Test
    fun `keeps food venues`() {
        val venues = NominatimClient.toVenues(listOf(venue()))
        assertEquals(1, venues.size)
        assertEquals("BJ's", venues[0].name)
        assertEquals("restaurant", venues[0].venueType)
    }

    @Test
    fun `drops shops and other non-amenity results`() {
        // These are the real distractors a "BJ" search returns.
        val venues = NominatimClient.toVenues(
            listOf(
                venue(name = "BJ's Wholesale Club", osmClass = "shop", type = "wholesale", osmId = 2),
                venue(name = "BJ's Wholesale Club", osmClass = "landuse", type = "construction", osmId = 3),
                venue(name = "BJ Pizza&Deli", osmClass = "shop", type = "deli", osmId = 4)
            )
        )
        assertTrue(venues.toString(), venues.isEmpty())
    }

    @Test
    fun `drops amenities that are not food venues`() {
        // "BJ's Gas" is amenity=fuel - right class, wrong type.
        val venues = NominatimClient.toVenues(
            listOf(venue(name = "BJ's Gas", type = "fuel", osmId = 5))
        )
        assertTrue(venues.isEmpty())
    }

    @Test
    fun `keeps every food venue type, not just restaurants`() {
        val venues = NominatimClient.toVenues(
            listOf(
                venue(type = "fast_food", osmId = 10),
                venue(type = "cafe", osmId = 11),
                venue(type = "bar", osmId = 12),
                venue(type = "ice_cream", osmId = 13)
            )
        )
        assertEquals(
            listOf("fast_food", "cafe", "bar", "ice_cream"),
            venues.map { it.venueType }
        )
    }

    @Test
    fun `drops entries with unusable coordinates`() {
        val venues = NominatimClient.toVenues(
            listOf(
                venue(lat = null, osmId = 20),
                venue(lon = "not-a-number", osmId = 21)
            )
        )
        assertTrue(venues.isEmpty())
    }

    @Test
    fun `reads cuisine from extratags when present`() {
        val venues = NominatimClient.toVenues(
            listOf(venue(extratags = mapOf("cuisine" to "chinese;dumplings")))
        )
        assertEquals("Chinese", venues[0].cuisine)
    }

    @Test
    fun `falls back to Unknown cuisine when extratags are absent`() {
        val venues = NominatimClient.toVenues(listOf(venue()))
        assertEquals("Unknown", venues[0].cuisine)
    }

    @Test
    fun `builds an address when address details are returned`() {
        val venues = NominatimClient.toVenues(
            listOf(
                venue(
                    address = NominatimAddressDto(
                        houseNumber = "270",
                        road = "Broadway",
                        city = "New York"
                    )
                )
            )
        )
        assertEquals("270 Broadway, New York", venues[0].address)
    }

    @Test
    fun `leaves the address blank when none is returned, so lookup can fill it later`() {
        val venues = NominatimClient.toVenues(listOf(venue()))
        assertEquals("", venues[0].address)
    }

    @Test
    fun `deduplicates repeated osm ids`() {
        val venues = NominatimClient.toVenues(listOf(venue(osmId = 7), venue(osmId = 7)))
        assertEquals(1, venues.size)
    }
}
