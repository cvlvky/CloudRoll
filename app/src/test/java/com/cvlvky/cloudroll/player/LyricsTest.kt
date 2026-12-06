package com.cvlvky.cloudroll.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** LRC reading and the "which line is being sung" lookup. */
class LyricsTest {

    @Test
    fun `timed lines are read and sorted`() {
        val lines = Lyrics.parse(
            """
            [00:18.40] Second line
            [00:12.00] First line
            """.trimIndent(),
        )
        assertEquals(2, lines.size)
        assertEquals(12_000L, lines[0].timeMs)
        assertEquals("First line", lines[0].text)
        assertEquals(18_400L, lines[1].timeMs)
        assertTrue(Lyrics.isSynced(lines))
    }

    @Test
    fun `one line can carry several times, as repeated choruses do`() {
        val lines = Lyrics.parse("[00:10.00][00:40.00] Chorus")
        assertEquals(2, lines.size)
        assertEquals(10_000L, lines[0].timeMs)
        assertEquals(40_000L, lines[1].timeMs)
        assertEquals("Chorus", lines[0].text)
        assertEquals("Chorus", lines[1].text)
    }

    @Test
    fun `plain text is kept without timing`() {
        val lines = Lyrics.parse("Just words\nand more words")
        assertEquals(2, lines.size)
        assertEquals(0L, lines[0].timeMs)
        assertFalse(Lyrics.isSynced(lines))
    }

    @Test
    fun `the current line follows the position`() {
        val lines = Lyrics.parse("[00:00.00] One\n[00:05.00] Two\n[00:10.00] Three")
        assertEquals(0, Lyrics.lineAt(lines, 0))
        // A line is shown 120 ms early, so 4 900 already belongs to the line at 5 000.
        assertEquals(0, Lyrics.lineAt(lines, 4_700))
        assertEquals(1, Lyrics.lineAt(lines, 4_900))
        assertEquals(1, Lyrics.lineAt(lines, 5_000))
        assertEquals(2, Lyrics.lineAt(lines, 60_000))
    }

    @Test
    fun `before the first timed line there is no current line`() {
        val lines = Lyrics.parse("[00:05.00] Later")
        assertEquals(-1, Lyrics.lineAt(lines, 1_000))
    }

    @Test
    fun `hundredths and milliseconds both read`() {
        val lines = Lyrics.parse("[01:02.5] Half\n[01:02.55] Hundredths\n[01:02.555] Thousandths")
        assertEquals(62_500L, lines[0].timeMs)
        assertEquals(62_550L, lines[1].timeMs)
        assertEquals(62_555L, lines[2].timeMs)
    }
}
