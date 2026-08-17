package com.harman.restaurantfinderplus.data.remote

import com.harman.restaurantfinderplus.data.Restaurant
import org.junit.Assert.assertEquals
import org.junit.Test

class OsmMapperTest {

    private fun element(
        id: Long? = 1,
        lat: Double? = 40.7,
        lon: Double? = -74.0,
        tags: Map<String, String>? = mapOf("name" to "Somewhere", "amenity" to "restaurant")
    ) = OverpassElement(type = "node", id = id, lat = lat, lon = lon, tags = tags)

    private fun response(vararg elements: OverpassElement) =
        OverpassResponse(elements = elements.toList())

    @Test
    fun `captures the amenity as the venue type`() {
        val results = OsmMapper.toRestaurants(
            response(element(tags = mapOf("name" to "McDonald's", "amenity" to "fast_food")))
        )
        assertEquals(1, results.size)
        assertEquals("fast_food", results[0].venueType)
    }

    @Test
    fun `keeps each venue type distinct rather than flattening to restaurant`() {
        val results = OsmMapper.toRestaurants(
            response(
                element(id = 1, tags = mapOf("name" to "A", "amenity" to "cafe")),
                element(id = 2, tags = mapOf("name" to "B", "amenity" to "bar")),
                element(id = 3, tags = mapOf("name" to "C", "amenity" to "ice_cream"))
            )
        )
        assertEquals(
            listOf("cafe", "bar", "ice_cream"),
            results.sortedBy { it.osmId }.map { it.venueType }
        )
    }

    @Test
    fun `falls back to restaurant when the amenity tag is absent`() {
        val results = OsmMapper.toRestaurants(response(element(tags = mapOf("name" to "X"))))
        assertEquals(Restaurant.VENUE_RESTAURANT, results[0].venueType)
    }

    @Test
    fun `venue type labels are presentable`() {
        assertEquals("Fast food", Restaurant.venueTypeLabel("fast_food"))
        assertEquals("Restaurant", Restaurant.venueTypeLabel("restaurant"))
        assertEquals("Ice cream", Restaurant.venueTypeLabel("ice_cream"))
        assertEquals("Food court", Restaurant.venueTypeLabel("food_court"))
    }

    @Test
    fun `missing address is empty rather than a placeholder label`() {
        // The UI renders the placeholder; storing it would make "no address" undetectable
        // and block the reverse-geocode lookup.
        val results = OsmMapper.toRestaurants(response(element(tags = mapOf("name" to "X"))))
        assertEquals("", results[0].address)
    }

    @Test
    fun `builds an address from the addr tags`() {
        val results = OsmMapper.toRestaurants(
            response(
                element(
                    tags = mapOf(
                        "name" to "X",
                        "addr:housenumber" to "12",
                        "addr:street" to "Elm Street",
                        "addr:city" to "New York"
                    )
                )
            )
        )
        assertEquals("12 Elm Street, New York", results[0].address)
    }

    @Test
    fun `takes the first value of a semicolon delimited cuisine`() {
        val results = OsmMapper.toRestaurants(
            response(element(tags = mapOf("name" to "X", "cuisine" to "chinese;dumplings")))
        )
        assertEquals("Chinese", results[0].cuisine)
    }

    @Test
    fun `drops elements with no name`() {
        val results = OsmMapper.toRestaurants(
            response(element(tags = mapOf("amenity" to "restaurant")))
        )
        assertEquals(0, results.size)
    }

    @Test
    fun `uses the center point when a way has no direct coordinates`() {
        val way = OverpassElement(
            type = "way",
            id = 5,
            lat = null,
            lon = null,
            center = OverpassCenter(lat = 48.85, lon = 2.35),
            tags = mapOf("name" to "Péniche", "amenity" to "restaurant")
        )
        val results = OsmMapper.toRestaurants(response(way))
        assertEquals(1, results.size)
        assertEquals(48.85, results[0].latitude, 0.0001)
    }
}
