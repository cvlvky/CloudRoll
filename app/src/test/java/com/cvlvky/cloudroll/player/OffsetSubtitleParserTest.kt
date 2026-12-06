package com.cvlvky.cloudroll.player

import android.app.Application
import androidx.media3.common.Format
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The delay is applied to real subtitle bytes, not just to a preference. Media3 parses the file
 * once, so this is the only place the shift can happen.
 */
// Media3's subtitle parser touches android.util.Log, so it needs an Android environment.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OffsetSubtitleParserTest {

    private val srt = """
        1
        00:00:01,000 --> 00:00:03,000
        First line

        2
        00:00:05,000 --> 00:00:07,000
        Second line
    """.trimIndent().toByteArray()

    private val format = Format.Builder().setSampleMimeType("application/x-subrip").build()

    private fun starts(delayMs: Long): List<Long> {
        val parser = OffsetSubtitleParserFactory { delayMs }.create(format)
        val out = mutableListOf<Long>()
        parser.parse(srt, 0, srt.size, SubtitleParser.OutputOptions.allCues()) { cues: CuesWithTiming ->
            if (cues.cues.isNotEmpty()) out += cues.startTimeUs
        }
        return out
    }

    @Test
    fun `no delay leaves the timing alone`() {
        val times = starts(0)
        assertTrue("the file parsed", times.isNotEmpty())
        assertEquals(1_000_000L, times.first())
    }

    @Test
    fun `a positive delay makes the text appear later`() {
        val plain = starts(0)
        val later = starts(500)
        assertEquals("same number of cues", plain.size, later.size)
        assertEquals(plain.first() + 500_000L, later.first())
    }

    @Test
    fun `a negative delay makes the text appear sooner and never before zero`() {
        val sooner = starts(-1_500)
        assertTrue("nothing is scheduled before the film starts", sooner.all { it >= 0L })
        assertEquals(0L, sooner.first())
    }

    @Test
    fun `a delay far past the last cue keeps the cues in the file`() {
        val late = starts(2_000)
        assertEquals(2, late.size)
        assertEquals(3_000_000L, late.first())
    }
}
