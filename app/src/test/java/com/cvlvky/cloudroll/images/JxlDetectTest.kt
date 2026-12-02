package com.cvlvky.cloudroll.images

import okio.Buffer
import okio.ByteString.Companion.decodeHex
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JPEG XL is recognised by its first bytes, without reading the rest of the file. */
class JxlDetectTest {
    private fun source(hex: String) = Buffer().write(hex.decodeHex())

    @Test
    fun bareCodestream() = assertTrue(JxlDecoder.isJxl(source("ff0a0102030405")))

    @Test
    fun container() = assertTrue(JxlDecoder.isJxl(source("0000000c4a584c200d0a870a0000001466747970")))

    @Test
    fun otherFormatsAreNot() {
        assertFalse(JxlDecoder.isJxl(source("ffd8ffe000104a464946"))) // JPEG
        assertFalse(JxlDecoder.isJxl(source("89504e470d0a1a0a"))) // PNG
        assertFalse(JxlDecoder.isJxl(source("ff"))) // too short
        assertFalse(JxlDecoder.isJxl(Buffer()))
    }

    @Test
    fun detectionDoesNotConsumeTheFile() {
        val s = source("ff0a0102")
        JxlDecoder.isJxl(s)
        assertTrue(s.size == 4L)
    }
}
