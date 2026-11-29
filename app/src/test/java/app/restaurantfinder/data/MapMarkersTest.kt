package app.restaurantfinder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * osmdroid draws one overlay per marker and a 2 km search already returns ~1,770 venues,
 * so the map draws a bounded subset. Getting the cap wrong either makes the map crawl or
 * hides the venues nearest the user.
 */
class MapMarkersTest {

    private fun venue(id: Long, lat: Double, lon: Double) = Restaurant(
        id = id,
        name = "Venue $id",
        cuisine = "Italian",
        address = "",
        latitude = lat,
        longitude = lon
    )

    /** [count] venues marching steadily east, so distance order equals id order. */
    private fun spread(count: Int) = (1..count).map { i ->
        venue(i.toLong(), 40.0, -74.0 + i * 0.01)
    }

    private val origin = GeoPoint(40.0, -74.0)

    @Test
    fun `everything is drawn when under the limit`() {
        val markers = MapMarkers.nearestTo(origin, spread(10), limit = 300)

        assertEquals(10, markers.visible.size)
        assertEquals(10, markers.total)
        assertFalse(markers.isCapped)
    }

    @Test
    fun `exactly the limit is not treated as capped`() {
        val markers = MapMarkers.nearestTo(origin, spread(50), limit = 50)

        assertEquals(50, markers.visible.size)
        assertFalse(markers.isCapped)
    }

    @Test
    fun `over the limit draws only the limit`() {
        val markers = MapMarkers.nearestTo(origin, spread(500), limit = 300)

        assertEquals(300, markers.visible.size)
        assertTrue(markers.isCapped)
    }

    @Test
    fun `the true total is reported so the UI can say how many are hidden`() {
        val markers = MapMarkers.nearestTo(origin, spread(500), limit = 300)
        assertEquals(500, markers.total)
    }

    @Test
    fun `the nearest venues are the ones kept`() {
        val markers = MapMarkers.nearestTo(origin, spread(500), limit = 5)

        // Venue 1 is closest to the origin, 500 the furthest.
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), markers.visible.map { it.id })
    }

    @Test
    fun `distance is measured from the given centre, not the first venue`() {
        // Centre sits at the far end, so the order reverses.
        val farEast = GeoPoint(40.0, -74.0 + 500 * 0.01)
        val markers = MapMarkers.nearestTo(farEast, spread(500), limit = 3)

        assertEquals(listOf(500L, 499L, 498L), markers.visible.map { it.id })
    }

    @Test
    fun `a null centre still returns a bounded set rather than everything`() {
        // No fix yet is not a reason to hand the map 500 overlays.
        val markers = MapMarkers.nearestTo(null, spread(500), limit = 300)

        assertEquals(300, markers.visible.size)
        assertEquals(500, markers.total)
        assertTrue(markers.isCapped)
    }

    @Test
    fun `an unlocated venue is not drawn`() {
        // A venue imported from a shared link that no lookup could place has no
        // coordinates. It used to be stored at 0,0 and drawn as a pin in the Gulf of
        // Guinea, because everything is drawn when there are fewer than the limit.
        val venues = spread(3) + venue(99, 0.0, 0.0).copy(hasLocation = false)
        val markers = MapMarkers.nearestTo(origin, venues, limit = 300)

        assertEquals(listOf(1L, 2L, 3L), markers.visible.map { it.id })
    }

    @Test
    fun `an unlocated venue is not counted as hidden`() {
        // total means "venues this map could show", so the UI does not report a venue as
        // hidden when it simply has nowhere to be drawn.
        val venues = spread(3) + venue(99, 0.0, 0.0).copy(hasLocation = false)
        val markers = MapMarkers.nearestTo(origin, venues, limit = 300)

        assertEquals(3, markers.total)
        assertFalse(markers.isCapped)
    }

    @Test
    fun `the cap counts only locatable venues`() {
        val venues = spread(500) + venue(9999, 0.0, 0.0).copy(hasLocation = false)
        val markers = MapMarkers.nearestTo(origin, venues, limit = 300)

        assertEquals(300, markers.visible.size)
        assertEquals(500, markers.total)
        assertTrue(markers.isCapped)
    }

    @Test
    fun `an empty list is not capped`() {
        val markers = MapMarkers.nearestTo(origin, emptyList(), limit = 300)

        assertTrue(markers.visible.isEmpty())
        assertEquals(0, markers.total)
        assertFalse(markers.isCapped)
    }
}
