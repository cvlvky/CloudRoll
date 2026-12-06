package com.cvlvky.cloudroll.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The seek arithmetic behind the gestures, tested without a phone. */
class SeekMathTest {

    @Test
    fun `window is the film when it is shorter than the base`() {
        assertEquals(45_000L, SeekMath.windowMs(45_000L, 1))
    }

    @Test
    fun `window never exceeds the film`() {
        val window = SeekMath.windowMs(120_000L, 2)
        assertTrue("window $window", window <= 120_000L)
        // A fast setting covers less of the film, never more.
        assertEquals(66_000L, window)
    }

    @Test
    fun `a slow setting covers more of the film than a fast one`() {
        val slow = SeekMath.windowMs(3_600_000L, 0)
        val normal = SeekMath.windowMs(3_600_000L, 1)
        val fast = SeekMath.windowMs(3_600_000L, 2)
        assertTrue(slow > normal)
        assertTrue(normal > fast)
        assertEquals(90_000L, normal)
    }

    @Test
    fun `dragging across the whole width moves by one window`() {
        val landed = SeekMath.fromDrag(60_000L, 1000f, 1000, 90_000L, 600_000L)
        assertEquals(150_000L, landed)
    }

    @Test
    fun `dragging back stops at the start`() {
        val landed = SeekMath.fromDrag(10_000L, -1000f, 1000, 90_000L, 600_000L)
        assertEquals(0L, landed)
    }

    @Test
    fun `dragging forward stops at the end`() {
        val landed = SeekMath.fromDrag(590_000L, 1000f, 1000, 90_000L, 600_000L)
        assertEquals(600_000L, landed)
    }

    @Test
    fun `a zero width never divides by zero`() {
        assertEquals(5_000L, SeekMath.fromDrag(5_000L, 300f, 0, 90_000L, 600_000L))
    }

    @Test
    fun `a double tap step stays inside the film`() {
        assertEquals(30_000L, SeekMath.stepped(20_000L, true, 10_000L, 600_000L))
        assertEquals(10_000L, SeekMath.stepped(20_000L, false, 10_000L, 600_000L))
        assertEquals(0L, SeekMath.stepped(5_000L, false, 10_000L, 600_000L))
        assertEquals(600_000L, SeekMath.stepped(595_000L, true, 10_000L, 600_000L))
    }

    @Test
    fun `an unknown duration does not clamp the seek`() {
        assertEquals(900_000L, SeekMath.clamp(900_000L, 0L))
    }

    @Test
    fun `aspect falls back to fit for an unknown index`() {
        assertEquals(Aspect.FIT, Aspect.of(99))
        assertEquals(Aspect.ZOOM, Aspect.of(2))
    }
}
