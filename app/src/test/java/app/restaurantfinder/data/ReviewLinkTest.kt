package app.restaurantfinder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The decoder's input comes from outside the app - a link someone was sent, possibly
 * mangled by a messaging client or crafted deliberately - so most of what matters here is
 * that bad input returns null instead of crashing.
 */
class ReviewLinkTest {

    private val SENDER = "Sam"

    private val restaurant = Restaurant(
        id = 1,
        osmId = 123456,
        name = "BJ's",
        cuisine = "American",
        address = "270 Broadway, New York",
        latitude = 40.7,
        longitude = -74.0,
        personalNote = "Great pad thai",
        rating = 4
    )

    // --- round trip ------------------------------------------------------------------

    @Test
    fun `a review survives encoding and decoding`() {
        val decoded = ReviewLink.decode(ReviewLink.encode(restaurant, SENDER)!!)

        assertNotNull(decoded)
        assertEquals(123456L, decoded!!.osmId)
        assertEquals("BJ's", decoded.name)
        assertEquals(4, decoded.rating)
        assertEquals("Great pad thai", decoded.note)
    }

    @Test
    fun `decoding tolerates the fragment marker being present`() {
        // What arrives is a whole URL, not a bare payload.
        val url = ReviewLink.shareUrl(restaurant, SENDER)!!
        assertNotNull(ReviewLink.decode(url))
    }

    @Test
    fun `unicode and emoji in a note survive the round trip`() {
        val note = "Café ☕ — 最高 🍜"
        val decoded = ReviewLink.decode(
            ReviewLink.encode(restaurant.copy(personalNote = note), SENDER)!!
        )
        assertEquals(note, decoded!!.note)
    }

    @Test
    fun `an unrated review round trips as unrated`() {
        val decoded = ReviewLink.decode(ReviewLink.encode(restaurant.copy(rating = 0), SENDER)!!)
        assertEquals(0, decoded!!.rating)
    }

    @Test
    fun `the payload is url-safe and unpadded`() {
        // '+', '/' and '=' would be mangled or truncated inside a URL.
        val encoded = ReviewLink.encode(restaurant.copy(personalNote = "?? ~~ >>> ???"), SENDER)!!
        assertTrue(encoded, encoded.none { it == '+' || it == '/' || it == '=' })
    }

    // --- hostile and malformed input --------------------------------------------------

    @Test
    fun `garbage returns null rather than throwing`() {
        listOf(
            "",
            "   ",
            "#",
            "not-base64-at-all!!!",
            "////",
            "eyJ2IjoyfQ",                       // valid base64, missing fields
            "bm90IGpzb24=",                     // valid base64, not JSON
            "https://example.com/r#"            // a URL with an empty fragment
        ).forEach { input ->
            assertNull("expected null for: $input", ReviewLink.decode(input))
        }
    }

    @Test
    fun `a payload from a newer version is refused`() {
        // Refusing beats showing a partial review assembled from fields this build may
        // be misreading.
        val future = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"v":3,"osm":1,"n":"X","r":5,"x":"hi"}""".toByteArray()
        )
        assertNull(ReviewLink.decode(future))
    }

    @Test
    fun `a missing osm id is refused`() {
        val noId = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"v":2,"n":"X","r":5,"x":"hi"}""".toByteArray()
        )
        assertNull(ReviewLink.decode(noId))
    }

    @Test
    fun `an out-of-range rating is clamped rather than trusted`() {
        val absurd = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"v":2,"osm":1,"n":"X","r":9999,"x":"hi"}""".toByteArray()
        )
        assertEquals(RestaurantRepository.MAX_RATING, ReviewLink.decode(absurd)!!.rating)
    }

    @Test
    fun `an over-long note from a link is truncated`() {
        val huge = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"v":2,"osm":1,"n":"X","r":1,"x":"${"a".repeat(5000)}"}""".toByteArray()
        )
        assertEquals(ReviewLink.MAX_NOTE_LENGTH, ReviewLink.decode(huge)!!.note.length)
    }

    // --- encoding limits ---------------------------------------------------------------

    @Test
    fun `an over-long note is not encoded into a link`() {
        // Better to fall back to plain text than emit a link some apps will truncate.
        val tooLong = restaurant.copy(personalNote = "a".repeat(ReviewLink.MAX_NOTE_LENGTH + 1))
        assertNull(ReviewLink.encode(tooLong, SENDER))
        assertNull(ReviewLink.shareUrl(tooLong, SENDER))
    }

    @Test
    fun `a venue with no osm id cannot be shared as a link`() {
        assertNull(ReviewLink.encode(restaurant.copy(osmId = null), SENDER))
    }

    // --- share text ----------------------------------------------------------------------

    @Test
    fun `share text is readable without following the link`() {
        val text = ReviewLink.shareText(restaurant, SENDER)

        assertTrue(text, text.contains("BJ's"))
        assertTrue(text, text.contains("270 Broadway"))
        assertTrue(text, text.contains("Great pad thai"))
        assertTrue(text, text.contains("★★★★☆"))
    }

    @Test
    fun `share text omits stars when unrated`() {
        val text = ReviewLink.shareText(restaurant.copy(rating = 0), SENDER)
        assertTrue(text, !text.contains("★") && !text.contains("☆"))
    }

    @Test
    fun `share text still works when the review is too long to link`() {
        // The link drops out, the readable summary does not.
        val text = ReviewLink.shareText(
            restaurant.copy(personalNote = "a".repeat(ReviewLink.MAX_NOTE_LENGTH + 1)),
            SENDER
        )
        assertTrue(text, text.contains("BJ's"))
        assertTrue(text, !text.contains("http"))
    }

    // --- sender attribution ------------------------------------------------------------

    @Test
    fun `the sender's name survives the round trip`() {
        // Without this, a "Friends' reviews" list has nothing to attribute anything to.
        val decoded = ReviewLink.decode(ReviewLink.encode(restaurant, "Sam")!!)
        assertEquals("Sam", decoded!!.sender)
    }

    @Test
    fun `a link with no sender falls back rather than showing an empty name`() {
        val anonymous = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"v":2,"osm":1,"n":"X","r":3,"x":"hi"}""".toByteArray()
        )
        assertEquals(ReviewLink.UNKNOWN_SENDER, ReviewLink.decode(anonymous)!!.sender)
    }

    @Test
    fun `an absurdly long sender name is truncated`() {
        val decoded = ReviewLink.decode(ReviewLink.encode(restaurant, "x".repeat(500))!!)
        assertEquals(UserProfile.MAX_NAME_LENGTH, decoded!!.sender.length)
    }
}
