package app.restaurantfinder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * The address, coordinates and element type that links now carry.
 *
 * The address is the point of the exercise: most OSM venues have no address tags, so
 * without the sender's copy the recipient sees a bare name - which is exactly what was
 * reported. The coordinates make the venue placeable even when every lookup fails, and
 * the element type disambiguates an id that node and way number separately.
 *
 * Kept separate from ReviewLinkTest, which covers the original payload and its hostile
 * input handling.
 */
class SharedLinkPayloadTest {

    private val SENDER = "Sam"

    private val restaurant = Restaurant(
        id = 1,
        osmId = 123456,
        name = "BJ's",
        cuisine = "American",
        address = "270 Broadway, New York",
        latitude = 40.712812,
        longitude = -74.006015,
        personalNote = "Great pad thai",
        rating = 4,
        osmType = "way"
    )

    private fun payload(json: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())

    // --- the new fields ----------------------------------------------------------------

    @Test
    fun `the address survives the round trip`() {
        val decoded = ReviewLink.decode(ReviewLink.encode(restaurant, SENDER)!!)
        assertEquals("270 Broadway, New York", decoded!!.address)
    }

    @Test
    fun `coordinates survive the round trip`() {
        val decoded = ReviewLink.decode(ReviewLink.encode(restaurant, SENDER)!!)!!
        assertEquals(40.712812, decoded.latitude!!, 1e-6)
        assertEquals(-74.006015, decoded.longitude!!, 1e-6)
        assertNotNull(decoded.point)
    }

    @Test
    fun `the element type survives the round trip`() {
        val decoded = ReviewLink.decode(ReviewLink.encode(restaurant, SENDER)!!)
        assertEquals(ReviewLink.TYPE_WAY, decoded!!.elementType)
    }

    @Test
    fun `an unlocated venue sends no coordinates rather than sending 0,0`() {
        // 0,0 would hand the recipient the Gulf of Guinea dressed up as a real location.
        val unlocated = restaurant.copy(latitude = 0.0, longitude = 0.0, hasLocation = false)
        val decoded = ReviewLink.decode(ReviewLink.encode(unlocated, SENDER)!!)!!

        assertNull(decoded.latitude)
        assertNull(decoded.longitude)
        assertNull(decoded.point)
    }

    @Test
    fun `a venue with no address sends none`() {
        val decoded = ReviewLink.decode(ReviewLink.encode(restaurant.copy(address = ""), SENDER)!!)
        assertEquals("", decoded!!.address)
    }

    @Test
    fun `an unknown osm type is omitted rather than guessed`() {
        val decoded = ReviewLink.decode(ReviewLink.encode(restaurant.copy(osmType = ""), SENDER)!!)
        assertNull(decoded!!.elementType)
    }

    @Test
    fun `coordinates are rounded, not sent at full precision`() {
        // Six decimals is ~0.1 m. Full double precision would add a dozen characters per
        // coordinate to carry noise far below the accuracy of the source data.
        val precise = restaurant.copy(latitude = 40.71281234567891, longitude = -74.0)
        val decoded = ReviewLink.decode(ReviewLink.encode(precise, SENDER)!!)!!
        assertEquals(40.712812, decoded.latitude!!, 1e-9)
    }

    // --- backward compatibility ---------------------------------------------------------

    @Test
    fun `a link sent before these fields existed still decodes`() {
        // This is why the version was not bumped: the fields are purely additive, so an
        // older payload reads cleanly and a build that predates them ignores the extras.
        val old = payload("""{"v":2,"osm":99,"n":"Old","r":3,"x":"fine","s":"Sam"}""")
        val decoded = ReviewLink.decode(old)

        assertNotNull(decoded)
        assertEquals("Old", decoded!!.name)
        assertEquals(3, decoded.rating)
        assertEquals("", decoded.address)
        assertNull(decoded.latitude)
        assertNull(decoded.elementType)
    }

    @Test
    fun `an unknown extra key is ignored rather than refused`() {
        val future = payload("""{"v":2,"osm":99,"n":"X","r":1,"x":"","s":"Sam","zz":"new"}""")
        assertNotNull(ReviewLink.decode(future))
    }

    // --- hostile input ------------------------------------------------------------------

    @Test
    fun `absent coordinates decode as null rather than NaN`() {
        // optDouble returns NaN for a missing key - it neither throws nor returns null -
        // so a NaN would otherwise sail through and land in a Double column.
        val decoded = ReviewLink.decode(payload("""{"v":2,"osm":5,"n":"X","r":0,"x":""}"""))!!
        assertNull(decoded.latitude)
        assertNull(decoded.longitude)
    }

    @Test
    fun `out-of-range coordinates are refused`() {
        val decoded = ReviewLink.decode(
            payload("""{"v":2,"osm":5,"n":"X","r":0,"x":"","y":91.5,"g":200.0}""")
        )!!
        assertNull(decoded.latitude)
        assertNull(decoded.longitude)
    }

    @Test
    fun `a non-numeric coordinate is refused rather than crashing`() {
        val decoded = ReviewLink.decode(
            payload("""{"v":2,"osm":5,"n":"X","r":0,"x":"","y":"north","g":"west"}""")
        )!!
        assertNull(decoded.latitude)
        assertNull(decoded.longitude)
    }

    @Test
    fun `an invented element type is refused`() {
        val decoded = ReviewLink.decode(
            payload("""{"v":2,"osm":5,"n":"X","r":0,"x":"","t":"wormhole"}""")
        )!!
        assertNull(decoded.elementType)
    }

    @Test
    fun `an over-long address from a link is truncated`() {
        val huge = payload(
            """{"v":2,"osm":5,"n":"X","r":0,"x":"","a":"${"a".repeat(5000)}"}"""
        )
        assertEquals(ReviewLink.MAX_ADDRESS_LENGTH, ReviewLink.decode(huge)!!.address.length)
    }

    @Test
    fun `an over-long name from a link is truncated`() {
        // Previously uncapped, unlike note and sender, and it goes straight into a
        // database column.
        val huge = payload("""{"v":2,"osm":5,"n":"${"n".repeat(5000)}","r":0,"x":""}""")
        assertEquals(ReviewLink.MAX_NAME_LENGTH, ReviewLink.decode(huge)!!.name.length)
    }

    // --- link size -----------------------------------------------------------------------

    @Test
    fun `a fully populated link stays short enough to paste`() {
        // The extra fields cost length, and a messaging client that truncates the URL
        // breaks the whole feature.
        val url = ReviewLink.shareUrl(
            restaurant.copy(personalNote = "a".repeat(ReviewLink.MAX_NOTE_LENGTH)),
            "a".repeat(UserProfile.MAX_NAME_LENGTH)
        )!!
        assertTrue("${url.length} chars", url.length < 800)
    }

    // --- element type mapping -------------------------------------------------------------

    @Test
    fun `osm element types map to their single-character form`() {
        assertEquals(ReviewLink.TYPE_NODE, ReviewLink.elementTypeFor("node"))
        assertEquals(ReviewLink.TYPE_WAY, ReviewLink.elementTypeFor("way"))
        assertEquals(ReviewLink.TYPE_RELATION, ReviewLink.elementTypeFor("relation"))
        assertEquals(ReviewLink.TYPE_WAY, ReviewLink.elementTypeFor("WAY"))
        assertNull(ReviewLink.elementTypeFor(""))
        assertNull(ReviewLink.elementTypeFor(null))
        assertNull(ReviewLink.elementTypeFor("nonsense"))
    }

    // --- one star renderer ----------------------------------------------------------------

    @Test
    fun `stars render the same everywhere they are shown`() {
        assertEquals("", ReviewLink.stars(0))
        assertEquals("★☆☆☆☆", ReviewLink.stars(1))
        assertEquals("★★★★☆", ReviewLink.stars(4))
        assertEquals("★★★★★", ReviewLink.stars(5))
    }
}
