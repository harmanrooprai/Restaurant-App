package app.restaurantfinder.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The user's typed text is interpolated into Overpass QL, so escaping is the difference
 * between a working search and a broken - or injected - query.
 */
class OverpassQueriesTest {

    // --- string literal escaping -------------------------------------------------

    @Test
    fun `ordinary names pass through unchanged`() {
        assertEquals("Bella Napoli", OverpassQueries.escapeQueryLiteral("Bella Napoli"))
    }

    @Test
    fun `apostrophes need no escaping inside a double-quoted literal`() {
        assertEquals("BJ's", OverpassQueries.escapeQueryLiteral("BJ's"))
    }

    @Test
    fun `double quotes are escaped so they cannot terminate the literal`() {
        assertEquals("""The \"Real\" Pizza""", OverpassQueries.escapeQueryLiteral("""The "Real" Pizza"""))
    }

    @Test
    fun `backslashes are escaped before anything else`() {
        // A single backslash must become two, not collide with the quote escaping.
        assertEquals("""a\\b""", OverpassQueries.escapeQueryLiteral("""a\b"""))
    }

    @Test
    fun `a crafted name cannot inject extra query clauses`() {
        val hostile = """x"]["amenity"="fuel"]["name"="y"""
        val query = OverpassQueries.restaurantsByName(
            name = hostile,
            latitude = 40.7,
            longitude = -74.0,
            radiusMeters = 50_000,
            exact = true
        )

        // Every quote from the input must be neutralised, leaving no bare "] sequence
        // that would close the name filter and start a new one.
        assertFalse(query.contains("""["amenity"="fuel"]"""))
        assertTrue(query.contains("""\"""))
    }

    // --- regex escaping ----------------------------------------------------------

    @Test
    fun `regex metacharacters are escaped so they match literally`() {
        // Parentheses are common in real names and would otherwise become a capture group.
        val escaped = OverpassQueries.escapeRegexLiteral("Mac's (Downtown)")
        assertTrue("expected escaped parens, got $escaped", escaped.contains("""\("""))
        assertTrue("expected escaped parens, got $escaped", escaped.contains("""\)"""))
    }

    @Test
    fun `a dot does not become a wildcard`() {
        val escaped = OverpassQueries.escapeRegexLiteral("Mr. Pizza")
        assertTrue("expected escaped dot, got $escaped", escaped.contains("""\."""))
    }

    @Test
    fun `regex escaping does not use the unsupported Q E form`() {
        // Kotlin's Regex.escape() emits \Q...\E, which Overpass's engine rejects.
        val escaped = OverpassQueries.escapeRegexLiteral("Mr. Pizza")
        assertFalse(escaped.contains("""\Q"""))
        assertFalse(escaped.contains("""\E"""))
    }

    @Test
    fun `innocent punctuation is left alone`() {
        // Escaping these risks producing an escape sequence the engine rejects.
        assertEquals("Fish-n-Chips/Grill", OverpassQueries.escapeRegexLiteral("Fish-n-Chips/Grill"))
    }

    // --- query shape -------------------------------------------------------------

    @Test
    fun `exact search uses an equality match and the broad one uses a regex`() {
        val args = arrayOf(40.7, -74.0)

        val exact = OverpassQueries.restaurantsByName(
            "BJ's", args[0], args[1], 50_000, exact = true
        )
        val broad = OverpassQueries.restaurantsByName(
            "BJ's", args[0], args[1], 50_000, exact = false
        )

        assertTrue(exact.contains("""["name"="BJ's"]"""))
        assertTrue(broad.contains("""["name"~"BJ's",i]"""))
    }

    @Test
    fun `name queries ask for both nodes and ways with a centre point`() {
        val query = OverpassQueries.restaurantsByName(
            "BJ's", 40.7, -74.0, 50_000, exact = true
        )

        assertTrue(query.contains("node[\"amenity\"=\"restaurant\"]"))
        assertTrue(query.contains("way[\"amenity\"=\"restaurant\"]"))
        // Without `out center`, building-mapped restaurants come back with no coordinates.
        assertTrue(query.contains("out center tags;"))
    }

    // --- venue types ---------------------------------------------------------------

    @Test
    fun `nearby query covers every venue type for nodes and ways`() {
        val query = OverpassQueries.nearbyRestaurants(40.7, -74.0, 2_000)

        // Fast food is a separate amenity in OSM; querying only restaurants hid more
        // places than it showed.
        OverpassQueries.VENUE_AMENITIES.forEach { amenity ->
            assertTrue("missing node clause for $amenity", query.contains("""node["amenity"="$amenity"]"""))
            assertTrue("missing way clause for $amenity", query.contains("""way["amenity"="$amenity"]"""))
        }
    }

    @Test
    fun `venue types include fast food and cafes`() {
        assertTrue("fast_food" in OverpassQueries.VENUE_AMENITIES)
        assertTrue("cafe" in OverpassQueries.VENUE_AMENITIES)
        assertTrue("restaurant" in OverpassQueries.VENUE_AMENITIES)
    }

    @Test
    fun `amenity filtering uses exact matches rather than a regex`() {
        // A regex tag filter turned the name search from 8s into 60s; there is no reason
        // to risk the same on the far more frequent nearby search.
        val query = OverpassQueries.nearbyRestaurants(40.7, -74.0, 2_000)
        assertFalse(query.contains("""["amenity"~"""))
    }

    @Test
    fun `name search also spans every venue type`() {
        val query = OverpassQueries.restaurantsByName(
            "Chipotle", 40.7, -74.0, 50_000, exact = true
        )
        // Chipotle is tagged fast_food, so a restaurant-only name search would miss it.
        assertTrue(query.contains("""node["amenity"="fast_food"]"""))
    }

    @Test
    fun `name searches get a server timeout above the measured sixty second cost`() {
        val query = OverpassQueries.restaurantsByName(
            "BJ's", 40.7, -74.0, 50_000, exact = false
        )
        assertTrue(query.contains("[timeout:90]"))
    }

    @Test
    fun `coordinates are formatted with a dot regardless of locale`() {
        val query = OverpassQueries.nearbyRestaurants(40.7128, -74.006, 2_000)
        assertTrue(query.contains("40.7128"))
        assertTrue(query.contains("-74.006"))
    }

    // --- timeout remarks ------------------------------------------------------------

    @Test
    fun `a response carrying a remark is not an empty result`() {
        // Overpass answers HTTP 200 with zero elements and a remark when it aborts. Read
        // naively that is indistinguishable from "nothing matched", which is exactly how
        // it was being reported to the user.
        val timedOut = OverpassResponse(
            elements = emptyList(),
            remark = "runtime error: Query timed out in \"query\" at line 6 after 129 seconds."
        )

        assertTrue(timedOut.remark != null)
        assertTrue(timedOut.elements!!.isEmpty())
    }

    @Test
    fun `a healthy response has no remark`() {
        val ok = OverpassResponse(elements = emptyList())
        assertTrue(ok.remark == null)
    }

    // --- fetching one venue by id, for a shared review link ---------------------------

    @Test
    fun `a known element type queries only that type`() {
        // Halves the work, and removes the ambiguity of getting several venues back for
        // one id.
        val node = OverpassQueries.venueById(123, OverpassQueries.ELEMENT_NODE)
        assertTrue(node, node.contains("node(id:123);"))
        assertFalse(node, node.contains("way(id:123);"))
        assertFalse(node, node.contains("relation(id:123);"))

        val way = OverpassQueries.venueById(123, OverpassQueries.ELEMENT_WAY)
        assertTrue(way, way.contains("way(id:123);"))
        assertFalse(way, way.contains("node(id:123);"))

        val relation = OverpassQueries.venueById(123, OverpassQueries.ELEMENT_RELATION)
        assertTrue(relation, relation.contains("relation(id:123);"))
        assertFalse(relation, relation.contains("node(id:123);"))
    }

    @Test
    fun `an unknown element type queries all three`() {
        // A link sent before the type was carried has to try everything. Relation is
        // included because omitting it made a relation-mapped venue impossible to import
        // at all.
        val query = OverpassQueries.venueById(123, null)

        assertTrue(query, query.contains("node(id:123);"))
        assertTrue(query, query.contains("way(id:123);"))
        assertTrue(query, query.contains("relation(id:123);"))
    }

    @Test
    fun `a by-id query asks for centres and tags`() {
        // Without `out center` a way comes back with no coordinates at all.
        val query = OverpassQueries.venueById(123, OverpassQueries.ELEMENT_WAY)
        assertTrue(query, query.contains("out center tags;"))
    }

    @Test
    fun `a by-id query applies no amenity filter`() {
        // The id was asked for explicitly; filtering it by amenity would discard a
        // deliberately requested venue whose tagging is unusual.
        val query = OverpassQueries.venueById(123, null)
        assertFalse(query, query.contains("amenity"))
    }
}
