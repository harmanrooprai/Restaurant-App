package com.harman.restaurantfinderplus.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Nominatim returns coordinates as JSON strings rather than numbers, and any field can be
 * absent. These cover the conversion and the discard rules.
 */
class NominatimMappingTest {

    private fun dto(
        name: String? = "Brooklyn",
        displayName: String? = "Brooklyn, Kings County, New York, United States",
        lat: String? = "40.6526006",
        lon: String? = "-73.9497211"
    ) = NominatimPlaceDto(name = name, displayName = displayName, lat = lat, lon = lon)

    @Test
    fun `parses string coordinates into doubles`() {
        val places = NominatimClient.toPlaces(listOf(dto()))

        assertEquals(1, places.size)
        assertEquals(40.6526006, places[0].latitude, 0.0000001)
        assertEquals(-73.9497211, places[0].longitude, 0.0000001)
        assertEquals("Brooklyn", places[0].name)
        assertEquals("Brooklyn, Kings County, New York, United States", places[0].displayName)
    }

    @Test
    fun `drops entries with missing coordinates`() {
        val places = NominatimClient.toPlaces(
            listOf(dto(lat = null), dto(lon = null))
        )
        assertTrue(places.isEmpty())
    }

    @Test
    fun `drops entries whose coordinates are not numeric`() {
        val places = NominatimClient.toPlaces(listOf(dto(lat = "not-a-number")))
        assertTrue(places.isEmpty())
    }

    @Test
    fun `drops entries with no display name`() {
        val places = NominatimClient.toPlaces(
            listOf(dto(displayName = null), dto(displayName = "   "))
        )
        assertTrue(places.isEmpty())
    }

    @Test
    fun `falls back to the leading display name segment when name is absent`() {
        val places = NominatimClient.toPlaces(listOf(dto(name = null)))

        assertEquals(1, places.size)
        assertEquals("Brooklyn", places[0].name)
    }

    @Test
    fun `keeps the good entries when some in the batch are malformed`() {
        val places = NominatimClient.toPlaces(
            listOf(dto(lat = null), dto(), dto(displayName = null))
        )
        assertEquals(1, places.size)
    }

    @Test
    fun `empty response yields no places`() {
        assertTrue(NominatimClient.toPlaces(emptyList()).isEmpty())
    }
}
