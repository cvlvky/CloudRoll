package com.cvlvky.cloudroll.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Range headers a TV sends when it plays and seeks a video. */
class LanStreamTest {
    private val size = 1_000L

    @Test
    fun noRangeIsTheWholeFile() {
        assertNull(LanStream.parseRange(null, size))
        assertNull(LanStream.parseRange("", size))
        assertNull(LanStream.parseRange("items=0-1", size))
    }

    @Test
    fun openEndedRange() {
        assertEquals(LongRange(100, 999), LanStream.parseRange("bytes=100-", size))
    }

    @Test
    fun closedRangeStopsAtTheEnd() {
        assertEquals(LongRange(0, 99), LanStream.parseRange("bytes=0-99", size))
        assertEquals(LongRange(900, 999), LanStream.parseRange("bytes=900-5000", size))
    }

    @Test
    fun lastBytes() {
        assertEquals(LongRange(500, 999), LanStream.parseRange("bytes=-500", size))
        assertEquals(LongRange(0, 999), LanStream.parseRange("bytes=-5000", size))
    }

    @Test
    fun onlyTheFirstOfSeveralRanges() {
        assertEquals(LongRange(10, 19), LanStream.parseRange("bytes=10-19, 50-59", size))
    }

    @Test
    fun rangesThatCantBeServed() {
        assertEquals(LanStream.INVALID, LanStream.parseRange("bytes=1000-", size))
        assertEquals(LanStream.INVALID, LanStream.parseRange("bytes=50-10", size))
        assertEquals(LanStream.INVALID, LanStream.parseRange("bytes=-0", size))
        assertEquals(LanStream.INVALID, LanStream.parseRange("bytes=abc", size))
    }
}
