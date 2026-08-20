package com.harman.restaurantfinderplus.data

import kotlin.math.abs

/**
 * Decides how a venue is drawn on the map: an initial, and a colour derived from its name.
 *
 * Deriving the colour from the name means every branch of a chain shares one colour, so a
 * scatter of identical pins reads as "these are all the same place" without opening any of
 * them. Pure Kotlin with no Android types, so the derivation is unit-testable off-device.
 */
object MarkerStyle {

    /**
     * A stable colour for a name.
     *
     * String.hashCode is specified by the JDK (s[0]*31^(n-1) + ...), so it is deterministic
     * across runs and devices - the same name always lands on the same colour, which is the
     * entire point. An arbitrary hash would give a different palette on every launch.
     */
    fun colorFor(name: String): Int {
        val hash = name.trim().lowercase().hashCode()

        val hue = (abs(mix(hash)) % 360).toFloat()

        // Hue alone isn't enough: measured against real chain names, "Burger King" and
        // "Subway" landed 5 degrees apart, which reads as the same colour. A second,
        // independent derivation varies the brightness so near-neighbours still separate.
        val brightness = VALUE_STEPS[abs(mix(hash * 31 + 17)) % VALUE_STEPS.size]

        // Saturation stays fixed so pins still look like one set rather than confetti.
        return hsvToArgb(hue, SATURATION, brightness)
    }

    /** The character drawn inside the pin. */
    fun letterFor(name: String): String {
        val char = name.trim().firstOrNull { it.isLetterOrDigit() }
            ?: return FALLBACK_LETTER
        return char.uppercaseChar().toString()
    }

    /**
     * True when the pin colour is light enough that dark text reads better on it.
     * Yellows and cyans are bright enough at this saturation to make white text vanish.
     */
    fun prefersDarkText(argb: Int): Boolean = relativeLuminance(argb) > LUMINANCE_THRESHOLD

    /**
     * Avalanche step so similar names don't land on adjacent hues. Without it, "Pizza A"
     * and "Pizza B" differ by one in the raw hash and would be indistinguishable.
     */
    private fun mix(hash: Int): Int {
        var h = hash
        h = h xor (h ushr 16)
        h *= 0x7feb352d.toInt()
        h = h xor (h ushr 15)
        return h
    }

    private fun relativeLuminance(argb: Int): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** Hand-rolled rather than android.graphics.Color.HSVToColor, to keep this testable. */
    private fun hsvToArgb(hue: Float, saturation: Float, value: Float): Int {
        val c = value * saturation
        val x = c * (1 - abs((hue / 60f) % 2 - 1))
        val m = value - c

        val (r, g, b) = when {
            hue < 60 -> Triple(c, x, 0f)
            hue < 120 -> Triple(x, c, 0f)
            hue < 180 -> Triple(0f, c, x)
            hue < 240 -> Triple(0f, x, c)
            hue < 300 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        return (0xFF shl 24) or
            (((r + m) * 255).toInt() shl 16) or
            (((g + m) * 255).toInt() shl 8) or
            ((b + m) * 255).toInt()
    }

    private const val SATURATION = 0.62f
    // Distinct enough to tell apart, all bright enough to stay legible on map tiles.
    private val VALUE_STEPS = floatArrayOf(0.62f, 0.78f, 0.92f)
    private const val LUMINANCE_THRESHOLD = 0.55
    private const val FALLBACK_LETTER = "?"
}
