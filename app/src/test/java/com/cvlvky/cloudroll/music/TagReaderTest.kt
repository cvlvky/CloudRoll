package com.cvlvky.cloudroll.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Album names read from made-up tag bytes of each format. */
class TagReaderTest {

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

    private fun text(s: String, enc: Int = 3): ByteArray = byteArrayOf(enc.toByte()) + when (enc) {
        1 -> byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(Charsets.UTF_16LE)
        0 -> s.toByteArray(Charsets.ISO_8859_1)
        else -> s.toByteArray(Charsets.UTF_8)
    }

    @Test
    fun id3AlbumInUtf8() {
        val bytes = id3v23(listOf("TIT2" to text("First Song"), "TALB" to text("Sample Album"), "TYER" to text("2021")))
        val r = TagReader.read(bytes)
        assertEquals("Sample Album", r.tags?.album)
        assertEquals(2021, r.tags?.year)
        assertTrue(r.complete)
    }

    @Test
    fun id3AlbumInUtf16() {
        val r = TagReader.read(id3v23(listOf("TALB" to text("Monsoon Tunes", 1))))
        assertEquals("Monsoon Tunes", r.tags?.album)
    }

    @Test
    fun id3v24SyncsafeFrames() {
        val data = text("River Songs")
        val frame = "TALB".toByteArray() + syncsafe(data.size) + byteArrayOf(0, 0) + data
        val bytes = "ID3".toByteArray() + byteArrayOf(4, 0, 0) + syncsafe(frame.size) + frame
        assertEquals("River Songs", TagReader.read(bytes).tags?.album)
    }

    @Test
    fun id3v22ThreeLetterFrames() {
        val data = text("Old Format", 0)
        val frame = "TAL".toByteArray() + byteArrayOf(0, 0, data.size.toByte()) + data
        val bytes = "ID3".toByteArray() + byteArrayOf(2, 0, 0) + syncsafe(frame.size) + frame
        assertEquals("Old Format", TagReader.read(bytes).tags?.album)
    }

    @Test
    fun albumPastTheBytesReadIsUnknownNotMissing() {
        // A big picture frame first: the album comes after the bytes we have.
        val full = id3v23(listOf("APIC" to ByteArray(5_000), "TALB" to text("Later")))
        val r = TagReader.read(full.copyOf(1_000))
        assertNull(r.tags)
        assertFalse(r.complete)
    }

    @Test
    fun id3WithoutAlbumIsComplete() {
        val r = TagReader.read(id3v23(listOf("TIT2" to text("Just a title"))))
        assertNull(r.tags)
        assertTrue(r.complete)
    }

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
    fun flacVorbisComment() {
        val comments = vorbisComments("TITLE=Track One", "ALBUM=Flac Album", "DATE=2019-05-01")
        val streamInfo = byteArrayOf(0, 0, 0, 34) + ByteArray(34)
        val block = byteArrayOf((0x80 or 4).toByte(), 0, (comments.size shr 8).toByte(), comments.size.toByte()) + comments
        val r = TagReader.read("fLaC".toByteArray() + streamInfo + block)
        assertEquals("Flac Album", r.tags?.album)
        assertEquals(2019, r.tags?.year)
    }

    @Test
    fun opusTagsInOgg() {
        val packet = "OpusTags".toByteArray() + vorbisComments("ALBUM=Opus Album")
        fun page(body: ByteArray): ByteArray {
            val segments = ArrayList<Byte>()
            var left = body.size
            while (left >= 255) {
                segments += 255.toByte()
                left -= 255
            }
            segments += left.toByte()
            return "OggS".toByteArray() + ByteArray(22) + byteArrayOf(segments.size.toByte()) + segments.toByteArray() + body
        }
        val bytes = page("OpusHead".toByteArray() + ByteArray(11)) + page(packet)
        assertEquals("Opus Album", TagReader.read(bytes).tags?.album)
    }

    private fun box(name: String, vararg children: ByteArray): ByteArray {
        val body = children.fold(ByteArray(0)) { a, b -> a + b }
        return be32(8 + body.size) + name.toByteArray(Charsets.ISO_8859_1) + body
    }

    @Test
    fun mp4Album() {
        val data = be32(16 + "M4A Album".length) + "data".toByteArray() + ByteArray(8) + "M4A Album".toByteArray()
        val alb = box("©alb", data)
        val ilst = box("ilst", alb)
        val meta = be32(12 + ilst.size) + "meta".toByteArray() + ByteArray(4) + ilst
        val moov = box("moov", box("mvhd", ByteArray(20)), box("udta", meta))
        val bytes = box("ftyp", "M4A ".toByteArray(), ByteArray(4)) + moov
        assertEquals("M4A Album", TagReader.read(bytes).tags?.album)
    }

    @Test
    fun unknownFilesHaveNoTags() {
        val r = TagReader.read(ByteArray(100) { 7 })
        assertNull(r.tags)
        assertTrue(r.complete)
    }
}
