package com.harman.restaurantfinderplus.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    // --- reverse geocoding ---------------------------------------------------------

    private fun reverse(
        houseNumber: String? = "270",
        road: String? = "Broadway",
        city: String? = "New York",
        town: String? = null,
        village: String? = null,
        suburb: String? = null
    ) = NominatimReverseDto(
        address = NominatimAddressDto(
            houseNumber = houseNumber,
            road = road,
            city = city,
            town = town,
            village = village,
            suburb = suburb
        )
    )

    @Test
    fun `builds a street address from the structured fields`() {
        assertEquals("270 Broadway, New York", NominatimClient.toAddress(reverse()))
    }

    @Test
    fun `omits a missing house number rather than leaving a gap`() {
        assertEquals("Broadway, New York", NominatimClient.toAddress(reverse(houseNumber = null)))
    }

    @Test
    fun `returns null without a road`() {
        // "New York" alone reads like an address without being one.
        assertNull(NominatimClient.toAddress(reverse(road = null)))
        assertNull(NominatimClient.toAddress(reverse(road = "  ")))
    }

    @Test
    fun `returns null when the response carries no address block at all`() {
        assertNull(NominatimClient.toAddress(NominatimReverseDto(address = null)))
    }

    @Test
    fun `falls back through town village and suburb for the locality`() {
        assertEquals(
            "270 Broadway, Ashford",
            NominatimClient.toAddress(reverse(city = null, town = "Ashford"))
        )
        assertEquals(
            "270 Broadway, Little Bourton",
            NominatimClient.toAddress(reverse(city = null, village = "Little Bourton"))
        )
        assertEquals(
            "270 Broadway, Tribeca",
            NominatimClient.toAddress(reverse(city = null, suburb = "Tribeca"))
        )
    }

    @Test
    fun `a road with no locality still produces an address`() {
        assertEquals("270 Broadway", NominatimClient.toAddress(reverse(city = null)))
    }
}
