package app.restaurantfinder.data.remote

import app.restaurantfinder.data.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mapping a venue fetched by id for a shared review.
 *
 * Looser than the search mapper on purpose. The strict one drops an element with no
 * `name` tag or no coordinates, which is right for a neighbourhood search but wrong here:
 * the caller asked for this specific element and the link already supplies both. The old
 * code used the strict mapper and so threw away *successful* lookups of way-mapped
 * venues that carried no name, falling back to a placeholder at 0,0.
 */
class SharedVenueMappingTest {

    private val point = GeoPoint(40.7, -74.0)

    private fun response(vararg elements: OverpassElement) =
        OverpassResponse(elements = elements.toList())

    private fun element(
        id: Long = 123,
        type: String? = "node",
        lat: Double? = 40.75,
        lon: Double? = -73.98,
        center: OverpassCenter? = null,
        tags: Map<String, String>? = mapOf("name" to "Bella", "amenity" to "restaurant")
    ) = OverpassElement(type = type, id = id, lat = lat, lon = lon, center = center, tags = tags)

    private fun map(
        response: OverpassResponse,
        name: String = "Bella",
        address: String = "",
        fallback: GeoPoint? = point
    ) = OsmMapper.toSharedVenue(
        response = response,
        osmId = 123,
        fallbackName = name,
        fallbackAddress = address,
        fallbackPoint = fallback
    )

    @Test
    fun `a fully tagged element maps straight through`() {
        val venue = map(response(element(tags = mapOf(
            "name" to "Bella",
            "amenity" to "cafe",
            "cuisine" to "italian",
            "addr:housenumber" to "270",
            "addr:street" to "Broadway",
            "addr:city" to "New York"
        ))))!!

        assertEquals("Bella", venue.name)
        assertEquals("cafe", venue.venueType)
        assertEquals("Italian", venue.cuisine)
        assertEquals("270 Broadway, New York", venue.address)
        assertEquals(40.75, venue.latitude, 1e-9)
        assertTrue(venue.hasLocation)
        assertEquals("node", venue.osmType)
    }

    @Test
    fun `an element with no name uses the name from the link`() {
        // The regression: a building way with no name tag used to discard the whole
        // lookup even though it had just succeeded.
        val venue = map(
            response(element(tags = mapOf("amenity" to "restaurant"))),
            name = "From the link"
        )!!

        assertEquals("From the link", venue.name)
        assertTrue(venue.hasLocation)
    }

    @Test
    fun `a way with only a center still gets coordinates`() {
        val venue = map(
            response(element(type = "way", lat = null, lon = null, center = OverpassCenter(41.0, -73.0)))
        )!!

        assertEquals(41.0, venue.latitude, 1e-9)
        assertEquals(-73.0, venue.longitude, 1e-9)
        assertEquals("way", venue.osmType)
        assertTrue(venue.hasLocation)
    }

    @Test
    fun `an element with no coordinates falls back to the link's`() {
        val venue = map(response(element(lat = null, lon = null)))!!

        assertEquals(40.7, venue.latitude, 1e-9)
        assertEquals(-74.0, venue.longitude, 1e-9)
        assertTrue(venue.hasLocation)
    }

    @Test
    fun `with coordinates nowhere the venue is marked unlocated`() {
        val venue = map(response(element(lat = null, lon = null)), fallback = null)!!

        assertFalse(venue.hasLocation)
        assertEquals(0.0, venue.latitude, 1e-9)
    }

    @Test
    fun `an element with no address tags falls back to the link's address`() {
        // Over half of OSM venues have no addr tags, which is why links carry one.
        val venue = map(
            response(element()),
            address = "270 Broadway, New York"
        )!!

        assertEquals("270 Broadway, New York", venue.address)
    }

    @Test
    fun `OSM's own address wins over the link's`() {
        val venue = map(
            response(element(tags = mapOf(
                "name" to "Bella",
                "addr:full" to "1 Real Street"
            ))),
            address = "Stale address from the link"
        )!!

        assertEquals("1 Real Street", venue.address)
    }

    @Test
    fun `an empty response maps to nothing`() {
        // So the caller escalates to the name search rather than storing a placeholder.
        assertNull(map(OverpassResponse(elements = emptyList())))
        assertNull(map(OverpassResponse(elements = null)))
    }

    @Test
    fun `elements with a different id are ignored`() {
        assertNull(map(response(element(id = 999))))
    }

    @Test
    fun `a node and a way sharing an id are disambiguated by name`() {
        // Node and way ids come from separate spaces, so a type-less query for one id can
        // return two genuinely different venues. Without this the wrong place was
        // imported under a plausible name, because the mapper just kept the first.
        val wrong = element(type = "node", tags = mapOf("name" to "Some Other Place"))
        val right = element(type = "way", tags = mapOf("name" to "Bella"))

        val venue = map(response(wrong, right), name = "Bella")!!

        assertEquals("Bella", venue.name)
        assertEquals("way", venue.osmType)
    }

    @Test
    fun `name matching ignores case`() {
        val wrong = element(type = "node", tags = mapOf("name" to "Other"))
        val right = element(type = "way", tags = mapOf("name" to "BELLA"))

        assertEquals("way", map(response(wrong, right), name = "bella")!!.osmType)
    }

    @Test
    fun `with no name match the first element is used`() {
        // Better than refusing: the id was asked for explicitly, and a renamed venue is
        // more likely than an id collision.
        val venue = map(
            response(element(type = "node", tags = mapOf("name" to "Renamed"))),
            name = "Old Name"
        )!!

        assertEquals("Renamed", venue.name)
    }

    @Test
    fun `cuisine falls back rather than being left blank`() {
        assertEquals("Unknown", map(response(element(tags = mapOf("name" to "Bella"))))!!.cuisine)
    }
}
