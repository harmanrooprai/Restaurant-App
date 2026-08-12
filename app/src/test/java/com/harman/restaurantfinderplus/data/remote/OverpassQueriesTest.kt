package com.harman.restaurantfinderplus.data.remote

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
}
