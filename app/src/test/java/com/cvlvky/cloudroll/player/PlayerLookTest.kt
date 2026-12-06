package com.cvlvky.cloudroll.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The player's look and feel, measured. These are the values VideoPage hands to Media3, so a wrong
 * number here is a wrong subtitle on the screen.
 */
class PlayerLookTest {

    @Test
    fun `the four subtitle sizes grow in order`() {
        val scales = (0..3).map { PlayerLook.subtitleScale(it) }
        assertEquals(listOf(0.8f, 1f, 1.3f, 1.6f), scales)
        assertEquals("Normal is Media3's own size", 1f, PlayerLook.subtitleScale(1))
    }

    @Test
    fun `an unknown size falls back to normal`() {
        assertEquals(1f, PlayerLook.subtitleScale(-4))
        assertEquals(1f, PlayerLook.subtitleScale(9))
    }

    @Test
    fun `the subtitle box is fully transparent when turned off`() {
        assertEquals(0, PlayerLook.subtitleBackground(0))
    }

    @Test
    fun `the subtitle box opacity maps to alpha and stays inside it`() {
        // 60 per cent of 255 is 153, which is the alpha the box has always used.
        assertEquals(153 shl 24, PlayerLook.subtitleBackground(60))
        assertEquals(255 shl 24, PlayerLook.subtitleBackground(100))
        assertEquals(255 shl 24, PlayerLook.subtitleBackground(180))
        assertEquals(0, PlayerLook.subtitleBackground(-20))
    }

    @Test
    fun `subtitles rise as the height setting rises`() {
        val low = PlayerLook.subtitleBottom(0)
        val normal = PlayerLook.subtitleBottom(1)
        val high = PlayerLook.subtitleBottom(2)
        assertTrue("low sits below normal", low < normal)
        assertTrue("high sits above normal", high > normal)
        assertEquals("the middle setting is where Media3 puts them", 0.08f, normal)
        assertTrue("no setting pushes text off the picture", high < 0.5f)
    }

    @Test
    fun `swipe sensitivity scales brightness, volume and seeking`() {
        assertEquals(1f, PlayerLook.gestureGain(1))
        assertTrue(PlayerLook.gestureGain(0) < 1f)
        assertTrue(PlayerLook.gestureGain(2) > 1f)
        // An unknown value must not leave the player unable to swipe.
        assertEquals(1f, PlayerLook.gestureGain(7))
        assertEquals(1f, PlayerLook.gestureGain(-1))
    }

    @Test
    fun `a subtitle delay is kept within half a minute`() {
        assertEquals(0, PlayerLook.clampDelay(0))
        assertEquals(500, PlayerLook.clampDelay(500))
        assertEquals(30_000, PlayerLook.clampDelay(90_000))
        assertEquals(-30_000, PlayerLook.clampDelay(-90_000))
    }

    @Test
    fun `the delay label reads the way people say it`() {
        assertEquals("in step", PlayerLook.delayLabel(0))
        assertEquals("+0.5 s", PlayerLook.delayLabel(500))
        assertEquals("+2 s", PlayerLook.delayLabel(2_000))
        assertEquals("\u22121.5 s", PlayerLook.delayLabel(-1_500))
    }
}
