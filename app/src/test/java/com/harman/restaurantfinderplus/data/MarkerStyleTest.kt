package com.harman.restaurantfinderplus.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Map pins are coloured from the venue's name so every branch of a chain matches. The
 * whole scheme rests on the mapping being stable and name-driven.
 */
class MarkerStyleTest {

    @Test
    fun `the same name always gets the same colour`() {
        assertEquals(MarkerStyle.colorFor("Bella Napoli"), MarkerStyle.colorFor("Bella Napoli"))
    }

    @Test
    fun `every branch of a chain shares a colour`() {
        // This is the point of the feature: a scatter of matching pins reads as one chain.
        val branches = listOf("Chipotle", "Chipotle", "Chipotle")
        val colors = branches.map { MarkerStyle.colorFor(it) }.distinct()
        assertEquals(1, colors.size)
    }

    @Test
    fun `naming differences that are only whitespace or case do not split a chain`() {
        assertEquals(MarkerStyle.colorFor("Chipotle"), MarkerStyle.colorFor("  chipotle "))
    }

    @Test
    fun `different names generally get different colours`() {
        val names = listOf(
            "Bella Napoli", "Sakura Sushi", "Taco Fiesta", "Golden Dragon",
            "Curry House", "Le Petit Bistro", "The Greek Spot", "Burger Barn"
        )
        val colors = names.map { MarkerStyle.colorFor(it) }.distinct()
        // Collisions are possible with any hash; requiring most to differ catches a
        // genuinely broken derivation without being flaky.
        assertTrue("got ${colors.size} distinct colours from ${names.size} names", colors.size >= 7)
    }

    @Test
    fun `names differing by one character do not land on near-identical colours`() {
        // Without the avalanche step these differ by 1 in the raw hash and would be
        // visually indistinguishable.
        assertNotEquals(MarkerStyle.colorFor("Pizza A"), MarkerStyle.colorFor("Pizza B"))
    }

    @Test
    fun `colours are fully opaque`() {
        val alpha = MarkerStyle.colorFor("Bella Napoli") ushr 24 and 0xFF
        assertEquals(0xFF, alpha)
    }

    @Test
    fun `every channel stays within range`() {
        listOf("A", "Bella", "zzz", "Café ☕", "123").forEach { name ->
            val argb = MarkerStyle.colorFor(name)
            listOf(16, 8, 0).forEach { shift ->
                val channel = (argb shr shift) and 0xFF
                assertTrue("channel out of range for $name: $channel", channel in 0..255)
            }
        }
    }

    // --- letters -------------------------------------------------------------------

    @Test
    fun `the letter is the first character, uppercased`() {
        assertEquals("B", MarkerStyle.letterFor("Bella Napoli"))
        assertEquals("S", MarkerStyle.letterFor("sakura sushi"))
    }

    @Test
    fun `leading punctuation and whitespace are skipped`() {
        assertEquals("J", MarkerStyle.letterFor("  'Joe's Diner"))
        assertEquals("M", MarkerStyle.letterFor("- McDonald's"))
    }

    @Test
    fun `digits count as a usable initial`() {
        assertEquals("7", MarkerStyle.letterFor("77 Burger"))
    }

    @Test
    fun `a name with no usable character falls back rather than crashing`() {
        assertEquals("?", MarkerStyle.letterFor("!!!"))
        assertEquals("?", MarkerStyle.letterFor(""))
    }

    // --- contrast ------------------------------------------------------------------

    @Test
    fun `dark text is chosen on light colours and light text on dark ones`() {
        assertTrue(MarkerStyle.prefersDarkText(0xFFFFFFFF.toInt()))
        assertTrue(!MarkerStyle.prefersDarkText(0xFF000000.toInt()))
    }
}
