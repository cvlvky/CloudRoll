package com.cvlvky.cloudroll.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Lyrics read from LRC text and from made-up tag bytes of each format. */
class LyricsTest {

    // ---- The LRC text itself ----

    @Test
    fun timedLinesKeepTheirTimes() {
        val l = Lyrics.parse("[00:12.34]First line\n[00:18.00]Second line")
        assertNotNull(l)
        assertTrue(l!!.synced)
        assertEquals(2, l.lines.size)
        assertEquals(12_340L, l.lines[0].atMs)
        assertEquals("First line", l.lines[0].text)
        assertEquals(18_000L, l.lines[1].atMs)
    }

    @Test
    fun hundredthsAreReadFromOneTwoOrThreeDigits() {
        val l = Lyrics.parse("[00:01.5]a\n[00:02.50]b\n[00:03.500]c")!!
        assertEquals(1_500L, l.lines[0].atMs)
        assertEquals(2_500L, l.lines[1].atMs)
        assertEquals(3_500L, l.lines[2].atMs)
    }

    @Test
    fun theOffsetLineShiftsEverything() {
        // A positive offset brings the words sooner (the LRC convention), so a negative one delays them.
        val l = Lyrics.parse("[offset:-500]\n[00:10.00]Words")!!
        assertEquals(10_500L, l.lines[0].atMs)
        val sooner = Lyrics.parse("[offset:500]\n[00:10.00]Words")!!
        assertEquals(9_500L, sooner.lines[0].atMs)
    }

    @Test
    fun oneLineSungTwiceGetsTwoTimes() {
        val l = Lyrics.parse("[00:10.00][01:20.00]Chorus")!!
        assertEquals(2, l.lines.size)
        assertEquals(10_000L, l.lines[0].atMs)
        assertEquals(80_000L, l.lines[1].atMs)
    }

    @Test
    fun wordStampsInsideALineAreDropped() {
        val l = Lyrics.parse("[00:10.00]<00:10.00>Hold <00:11.20>on")!!
        assertEquals("Hold on", l.lines[0].text)
    }

    @Test
    fun aStampWithNoWordsIsAGapNotALine() {
        val l = Lyrics.parse("[00:00.00]\n[00:05.00]Singing")!!
        assertEquals(1, l.lines.size)
        assertEquals("Singing", l.lines[0].text)
    }

    @Test
    fun plainLyricsHaveNoTimings() {
        val l = Lyrics.parse("First line\n\nSecond line")!!
        assertFalse(l.synced)
        assertEquals(2, l.lines.size)
        assertEquals(-1, l.lineAt(5_000))
    }

    @Test
    fun theFilesOwnTagsAreNotWords() {
        val l = Lyrics.parse("[ar:Someone]\n[ti:A Song]\n[length:03:21]\nReal words")!!
        assertEquals(1, l.lines.size)
        assertEquals("Real words", l.lines[0].text)
    }

    @Test
    fun nothingWorthShowingIsNull() {
        assertNull(Lyrics.parse(""))
        assertNull(Lyrics.parse("   \n  "))
        assertNull(Lyrics.parse("[ar:Someone]"))
        assertNull(Lyrics.parse("[00:00.00]"))
    }

    @Test
    fun theLineBeingSungIsFound() {
        val l = Lyrics.parse("[00:00.00]One\n[00:10.00]Two\n[00:20.00]Three")!!
        assertEquals(0, l.lineAt(0))
        assertEquals(0, l.lineAt(9_999))
        assertEquals(1, l.lineAt(10_000))
        assertEquals(2, l.lineAt(60_000))
    }

    // ---- Reading them out of the file's own tags ----

    private fun syncsafe(n: Int) = byteArrayOf(((n shr 21) and 0x7f).toByte(), ((n shr 14) and 0x7f).toByte(), ((n shr 7) and 0x7f).toByte(), (n and 0x7f).toByte())

    private fun be32(n: Int) = byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte())

    private fun le32(n: Int) = byteArrayOf(n.toByte(), (n ushr 8).toByte(), (n ushr 16).toByte(), (n ushr 24).toByte())

    private fun id3v23(frames: List<Pair<String, ByteArray>>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((id, data) in frames) {
            body.write(id.toByteArray(Charsets.ISO_8859_1))
            body.write(be32(data.size))
            body.write(byteArrayOf(0, 0))
            body.write(data)
        }
        val b = body.toByteArray()
        return "ID3".toByteArray() + byteArrayOf(3, 0, 0) + syncsafe(b.size) + b + ByteArray(64)
    }

    /** A USLT frame: encoding, three language bytes, an empty name, then the words. */
    private fun uslt(words: String, enc: Int = 3): ByteArray {
        val text = when (enc) {
            1 -> byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + words.toByteArray(Charsets.UTF_16LE)
            0 -> words.toByteArray(Charsets.ISO_8859_1)
            else -> words.toByteArray(Charsets.UTF_8)
        }
        val nameEnd = if (enc == 1) byteArrayOf(0, 0) else byteArrayOf(0)
        return byteArrayOf(enc.toByte()) + "eng".toByteArray(Charsets.ISO_8859_1) + nameEnd + text
    }

    /** A TXXX frame: encoding, the field's name, then its value. */
    private fun txxx(name: String, value: String): ByteArray =
        byteArrayOf(3) + name.toByteArray(Charsets.UTF_8) + byteArrayOf(0) + value.toByteArray(Charsets.UTF_8)

    private fun vorbisComments(vararg pairs: String): ByteArray {
        val out = ByteArrayOutputStream()
        val vendor = "sample".toByteArray()
        out.write(le32(vendor.size))
        out.write(vendor)
        out.write(le32(pairs.size))
        for (p in pairs) {
            val b = p.toByteArray()
            out.write(le32(b.size))
            out.write(b)
        }
        return out.toByteArray()
    }

    @Test
    fun lyricsInAnId3Frame() {
        val bytes = id3v23(listOf("TALB" to (byteArrayOf(3) + "Album".toByteArray()), "USLT" to uslt("[00:01.00]Hello\n[00:02.00]World")))
        val words = TagReader.lyrics(bytes)
        assertTrue(words.contains("Hello"))
        val l = Lyrics.parse(words)!!
        assertTrue(l.synced)
        assertEquals(2, l.lines.size)
    }

    @Test
    fun lyricsInUtf16() {
        val bytes = id3v23(listOf("USLT" to uslt("Na na na", enc = 1)))
        assertEquals("Na na na", TagReader.lyrics(bytes))
    }

    @Test
    fun lyricsInAFlacComment() {
        val comments = vorbisComments("ALBUM=Flac Album", "LYRICS=One line\nTwo line")
        val block = byteArrayOf((0x80 or 4).toByte(), 0, (comments.size shr 8).toByte(), comments.size.toByte()) + comments
        val bytes = "fLaC".toByteArray() + block
        val words = TagReader.lyrics(bytes)
        assertTrue(words.startsWith("One line"))
    }

    @Test
    fun noLyricsIsEmpty() {
        val bytes = id3v23(listOf("TALB" to (byteArrayOf(3) + "Album".toByteArray())))
        assertEquals("", TagReader.lyrics(bytes))
    }

    @Test
    fun replayGainFromATxxxFrame() {
        val bytes = id3v23(listOf("TXXX" to txxx("REPLAYGAIN_TRACK_GAIN", "-7.23 dB")))
        assertEquals(-7.23f, TagReader.replayGainDb(bytes)!!, 0.001f)
    }

    @Test
    fun replayGainFromAFlacComment() {
        val comments = vorbisComments("REPLAYGAIN_TRACK_GAIN=+2.50 dB")
        val block = byteArrayOf((0x80 or 4).toByte(), 0, (comments.size shr 8).toByte(), comments.size.toByte()) + comments
        assertEquals(2.5f, TagReader.replayGainDb("fLaC".toByteArray() + block)!!, 0.001f)
    }

    @Test
    fun theAlbumReaderCarriesTheGainToo() {
        val bytes = id3v23(
            listOf(
                "TALB" to (byteArrayOf(3) + "Album".toByteArray()),
                "TXXX" to txxx("REPLAYGAIN_TRACK_GAIN", "-4.00 dB"),
            ),
        )
        val tags = TagReader.read(bytes).tags
        assertNotNull(tags)
        assertEquals("Album", tags!!.album)
        assertEquals(-4f, tags.gainDb!!, 0.001f)
    }

    @Test
    fun noReplayGainIsNull() {
        val bytes = id3v23(listOf("TALB" to (byteArrayOf(3) + "Album".toByteArray())))
        assertNull(TagReader.replayGainDb(bytes))
    }
}
