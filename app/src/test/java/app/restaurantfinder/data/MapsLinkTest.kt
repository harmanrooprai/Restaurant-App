package app.restaurantfinder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Google Maps URL.
 *
 * Testable at all only because the builder avoids android.net.Uri, which is stubbed in
 * the unit-test source set and throws "not mocked" on every call - the same trap that
 * put a real org.json on the test classpath.
 */
class MapsLinkTest {

    private val venue = Restaurant(
        name = "BJ's Restaurant & Brewhouse",
        cuisine = "American",
        address = "270 Broadway, New York",
        latitude = 40.7128,
        longitude = -74.0060
    )

    @Test
    fun `name and address are preferred over coordinates`() {
        // Resolves to the actual business listing - hours, phone, reviews - where bare
        // coordinates only drop an unnamed pin.
        assertEquals(
            "BJ's Restaurant & Brewhouse, 270 Broadway, New York",
            MapsLink.queryFor(venue)
        )
    }

    @Test
    fun `coordinates are the fallback when there is no address`() {
        // The common case: most OSM venues carry no addr tags at all.
        assertEquals("40.7128,-74.006", MapsLink.queryFor(venue.copy(address = "")))
    }

    @Test
    fun `a blank address is treated as absent`() {
        assertEquals("40.7128,-74.006", MapsLink.queryFor(venue.copy(address = "   ")))
    }

    @Test
    fun `an unlocated venue with no address has nothing to point at`() {
        // The button is hidden rather than offering a link to nowhere.
        assertNull(
            MapsLink.urlFor(
                venue.copy(address = "", latitude = 0.0, longitude = 0.0, hasLocation = false)
            )
        )
    }

    @Test
    fun `an unlocated venue still uses its address if the link carried one`() {
        val unlocated = venue.copy(latitude = 0.0, longitude = 0.0, hasLocation = false)
        assertEquals(
            "BJ's Restaurant & Brewhouse, 270 Broadway, New York",
            MapsLink.queryFor(unlocated)
        )
    }

    @Test
    fun `an ampersand is encoded rather than starting a new parameter`() {
        // Unencoded, everything after the & in this venue's name would be read by Google
        // as a separate query parameter.
        val url = MapsLink.urlFor(venue)!!
        assertTrue(url, url.contains("%26"))
        assertEquals(1, url.count { it == '&' })
    }

    @Test
    fun `spaces are percent-encoded, not turned into plus signs`() {
        // URLEncoder is form encoding and emits '+' for a space, which Google Maps reads
        // literally inside a venue name.
        val url = MapsLink.urlFor(venue)!!
        assertTrue(url, url.contains("%20"))
        assertTrue(url, !url.contains("+"))
    }

    @Test
    fun `the url needs no api key`() {
        // Keyless by design: the whole app avoids anything requiring a key or billing.
        val url = MapsLink.urlFor(venue)!!
        assertTrue(url, url.startsWith("https://www.google.com/maps/search/?api=1&query="))
        assertTrue(url, !url.contains("key="))
    }

    @Test
    fun `unicode in a name survives encoding`() {
        val url = MapsLink.urlFor(venue.copy(name = "Café ☕"))!!
        assertTrue(url, url.contains("Caf%C3%A9"))
    }
}
