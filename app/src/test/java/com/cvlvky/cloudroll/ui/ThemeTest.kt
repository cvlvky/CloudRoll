package com.cvlvky.cloudroll.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The design system's readability rules, checked as arithmetic rather than by eye.
 *
 * Every pair the theme actually uses for text is measured with the WCAG relative-luminance formula:
 * 4.5:1 for ordinary text, 7:1 for body text on the app background. A new accent that fails these
 * cannot ship without this test failing first.
 */
class ThemeTest {

    private fun channel(value: Int): Double {
        val c = value / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(argb: Int): Double {
        val r = channel((argb shr 16) and 0xFF)
        val g = channel((argb shr 8) and 0xFF)
        val b = channel(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun `every accent keeps its text readable in both themes`() {
        Accents.all.forEach { accent ->
            assertTrue("${accent.name} dark primary", contrast(accent.darkOnPrimary, accent.darkPrimary) >= 4.5)
            assertTrue("${accent.name} dark container", contrast(accent.darkOnContainer, accent.darkContainer) >= 4.5)
            assertTrue("${accent.name} light primary", contrast(accent.lightOnPrimary, accent.lightPrimary) >= 4.5)
            assertTrue("${accent.name} light container", contrast(accent.lightOnContainer, accent.lightContainer) >= 4.5)
            assertTrue("${accent.name} light secondary on white", contrast(0xFFFFFFFF.toInt(), accent.lightSecondary) >= 4.5)
        }
    }

    @Test
    fun `body text is comfortable on both backgrounds`() {
        assertTrue("dark body", contrast(Brand.TextDark, Brand.Ink) >= 7.0)
        assertTrue("dark soft", contrast(Brand.TextDarkSoft, Brand.Ink) >= 4.5)
        assertTrue("light body", contrast(Brand.TextLight, Brand.Paper) >= 7.0)
        assertTrue("light soft", contrast(Brand.TextLightSoft, Brand.Paper) >= 4.5)
        assertTrue("dark on raised surface", contrast(Brand.TextDark, Brand.InkHighest) >= 7.0)
    }

    @Test
    fun `true black is actually black, and still readable`() {
        assertEquals(0xFF000000.toInt(), Brand.Amoled)
        assertTrue(contrast(Brand.TextDark, Brand.Amoled) >= 7.0)
        assertTrue(contrast(Brand.TextDarkSoft, Brand.Amoled) >= 4.5)
        // Raised surfaces on AMOLED stay near-black, so cards read as layers, not as grey slabs.
        assertTrue(luminance(Brand.AmoledRaised) < 0.01)
    }

    @Test
    fun `the neutral ladder is ordered, deepest to highest`() {
        val ladder = listOf(Brand.InkLowest, Brand.Ink, Brand.InkLow, Brand.InkMid, Brand.InkHigh, Brand.InkHighest)
        ladder.zipWithNext().forEach { (low, high) ->
            assertTrue("ladder must lighten upwards", luminance(high) >= luminance(low))
        }
    }

    @Test
    fun `an unknown accent index falls back instead of crashing`() {
        assertEquals(Accents.Azure, Accents.byIndex(-1))
        assertEquals(Accents.Azure, Accents.byIndex(99))
        assertEquals(Accents.all.size, Accents.all.map { it.name }.distinct().size)
    }
}
