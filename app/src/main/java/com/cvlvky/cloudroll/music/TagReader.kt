package com.cvlvky.cloudroll.music

import java.nio.charset.Charset

/** What a song file's own tags say (only what Telegram doesn't tell: the album). */
data class SongTags(
    val album: String,
    val albumArtist: String = "",
    val year: Int = 0,
    /** The gain the file asks for, in dB (negative plays it quieter), or null when it asks for none. */
    val gainDb: Float? = null,
)

/**
 * Reads the album from the first bytes of a song file: ID3v2 (MP3), FLAC, Ogg (Vorbis and Opus)
 * and MP4/M4A tags. [complete] is false when the tag goes on past the bytes given, so a missing
 * album may just not have been reached.
 */
object TagReader {

    data class Result(val tags: SongTags?, val complete: Boolean)

    fun read(bytes: ByteArray): Result = when {
        startsWith(bytes, "ID3") -> id3(bytes)
        startsWith(bytes, "fLaC") -> flac(bytes)
        startsWith(bytes, "OggS") -> ogg(bytes)
        bytes.size >= 8 && String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> mp4(bytes)
        else -> Result(null, true)
    }

    private fun startsWith(b: ByteArray, s: String): Boolean =
        b.size >= s.length && s.indices.all { b[it] == s[it].code.toByte() }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xff

    private fun be32(b: ByteArray, i: Int): Long =
        (u8(b, i).toLong() shl 24) or (u8(b, i + 1).toLong() shl 16) or (u8(b, i + 2).toLong() shl 8) or u8(b, i + 3).toLong()

    private fun le32(b: ByteArray, i: Int): Long =
        u8(b, i).toLong() or (u8(b, i + 1).toLong() shl 8) or (u8(b, i + 2).toLong() shl 16) or (u8(b, i + 3).toLong() shl 24)

    private fun syncsafe(b: ByteArray, i: Int): Int =
        (u8(b, i) shl 21) or (u8(b, i + 1) shl 14) or (u8(b, i + 2) shl 7) or u8(b, i + 3)

    // ---- ID3v2.2, 2.3 and 2.4 ----

    private fun id3(b: ByteArray): Result {
        if (b.size < 10) return Result(null, false)
        val version = u8(b, 3)
        val flags = u8(b, 5)
        val tagSize = syncsafe(b, 6)
        val end = 10 + tagSize
        var pos = 10
        if (flags and 0x40 != 0 && version >= 3 && b.size >= 14) {
            // Extended header: skip it.
            pos += if (version == 4) syncsafe(b, 10) else (be32(b, 10).toInt() + 4)
        }
        var album = ""
        var albumArtist = ""
        var year = 0
        var gain: Float? = null
        val idLen = if (version == 2) 3 else 4
        val headLen = if (version == 2) 6 else 10
        while (pos + headLen <= minOf(end, b.size)) {
            val id = String(b, pos, idLen, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val size = when (version) {
                2 -> (u8(b, pos + 3) shl 16) or (u8(b, pos + 4) shl 8) or u8(b, pos + 5)
                4 -> syncsafe(b, pos + 4)
                else -> be32(b, pos + 4).toInt()
            }
            val dataStart = pos + headLen
            if (size <= 0 || dataStart + size > end) break
            if (dataStart + size > b.size) {
                // The frame goes past the bytes read.
                return Result(tagsOf(album, albumArtist, year, gain), album.isNotEmpty() || gain != null)
            }
            when (id) {
                "TALB", "TAL" -> album = id3Text(b, dataStart, size)
                "TPE2", "TP2" -> albumArtist = id3Text(b, dataStart, size)
                "TYER", "TYE", "TDRC" -> year = id3Text(b, dataStart, size).take(4).toIntOrNull() ?: year
                "TXXX" -> gain = gainOf(txxxValue(b, dataStart, size, "REPLAYGAIN_TRACK_GAIN")) ?: gain
            }
            pos = dataStart + size
        }
        return Result(tagsOf(album, albumArtist, year, gain), album.isNotEmpty() || gain != null || end <= b.size)
    }

    private fun tagsOf(album: String, albumArtist: String, year: Int, gain: Float? = null): SongTags? =
        if (album.isBlank() && gain == null) null else SongTags(album.trim(), albumArtist.trim(), year, gain)

    /** An ID3 text frame: an encoding byte, then the text. */
    private fun id3Text(b: ByteArray, start: Int, size: Int): String {
        if (size < 2) return ""
        val enc = u8(b, start)
        val from = start + 1
        val len = size - 1
        val cs: Charset = when (enc) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return String(b, from, len, cs).replace("\u0000", " ").trim()
    }

    // ---- FLAC: the VORBIS_COMMENT block ----

    private fun flac(b: ByteArray): Result {
        var pos = 4
        while (pos + 4 <= b.size) {
            val header = u8(b, pos)
            val last = header and 0x80 != 0
            val type = header and 0x7f
            val len = (u8(b, pos + 1) shl 16) or (u8(b, pos + 2) shl 8) or u8(b, pos + 3)
            val start = pos + 4
            if (type == 4) {
                if (start + len > b.size) return Result(null, false)
                return Result(vorbisComments(b, start, start + len), true)
            }
            if (last) return Result(null, true)
            pos = start + len
        }
        return Result(null, false)
    }

    /** Vorbis comments ("ALBUM=…"), as in FLAC, Ogg Vorbis and Opus. */
    private fun vorbisComments(b: ByteArray, from: Int, until: Int): SongTags? {
        var pos = from
        if (pos + 4 > until) return null
        val vendor = le32(b, pos).toInt()
        pos += 4 + vendor
        if (pos + 4 > until || vendor < 0) return null
        val count = le32(b, pos).toInt()
        pos += 4
        var album = ""
        var albumArtist = ""
        var year = 0
        var gain: Float? = null
        repeat(count.coerceAtMost(500)) {
            if (pos + 4 > until) return tagsOf(album, albumArtist, year, gain)
            val len = le32(b, pos).toInt()
            pos += 4
            if (len < 0 || pos + len > until) return tagsOf(album, albumArtist, year, gain)
            val c = String(b, pos, len, Charsets.UTF_8)
            pos += len
            val eq = c.indexOf('=')
            if (eq > 0) {
                val key = c.substring(0, eq).uppercase()
                val value = c.substring(eq + 1)
                when (key) {
                    "ALBUM" -> album = value
                    "ALBUMARTIST", "ALBUM ARTIST" -> albumArtist = value
                    "DATE", "YEAR" -> year = value.take(4).toIntOrNull() ?: year
                    "REPLAYGAIN_TRACK_GAIN" -> gain = gainOf(value) ?: gain
                }
            }
        }
        return tagsOf(album, albumArtist, year, gain)
    }

    // ---- Ogg: the comment header of Vorbis or Opus ----

    private fun ogg(b: ByteArray): Result {
        // The comment header sits in the first pages; read the packets' bytes page by page.
        val all = oggPages(b)
        val vorbis = byteArrayOf(3) + "vorbis".toByteArray(Charsets.ISO_8859_1)
        val opus = "OpusTags".toByteArray(Charsets.ISO_8859_1)
        findBytes(all, vorbis)?.let { return Result(vorbisComments(all, it + vorbis.size, all.size), true) }
        findBytes(all, opus)?.let { return Result(vorbisComments(all, it + opus.size, all.size), true) }
        return Result(null, false)
    }

    /** The bytes of the first few Ogg pages, joined, so the comment header can be found in them. */
    private fun oggPages(b: ByteArray): ByteArray {
        val data = java.io.ByteArrayOutputStream()
        var pos = 0
        var pages = 0
        while (pos + 27 <= b.size && pages < 8) {
            if (!(b[pos] == 'O'.code.toByte() && b[pos + 1] == 'g'.code.toByte() && b[pos + 2] == 'g'.code.toByte() && b[pos + 3] == 'S'.code.toByte())) break
            val segments = u8(b, pos + 26)
            if (pos + 27 + segments > b.size) break
            var body = 0
            for (i in 0 until segments) body += u8(b, pos + 27 + i)
            val start = pos + 27 + segments
            val avail = minOf(body, b.size - start)
            data.write(b, start, avail)
            pos = start + body
            pages++
        }
        return data.toByteArray()
    }

    /** Where [marker] first appears in [b], or null. */
    private fun findBytes(b: ByteArray, marker: ByteArray): Int? {
        outer@ for (i in 0..b.size - marker.size) {
            for (j in marker.indices) if (b[i + j] != marker[j]) continue@outer
            return i
        }
        return null
    }

    // ---- MP4 / M4A: moov › udta › meta › ilst › ©alb ----

    private fun mp4(b: ByteArray): Result {
        val moov = box(b, 0, b.size, "moov") ?: return Result(null, false)
        val whole = moov.second <= b.size
        val udta = box(b, moov.first, moov.second, "udta") ?: return Result(null, whole)
        val meta = box(b, udta.first, udta.second, "meta") ?: return Result(null, whole)
        // "meta" is a full box: 4 bytes of version and flags before its children.
        val ilst = box(b, meta.first + 4, meta.second, "ilst") ?: return Result(null, whole)
        fun text(name: String): String {
            val item = box(b, ilst.first, ilst.second, name) ?: return ""
            val data = box(b, item.first, item.second, "data") ?: return ""
            val from = data.first + 8
            val end = minOf(data.second, b.size)
            return if (from < end) String(b, from, end - from, Charsets.UTF_8).trim() else ""
        }
        val tags = tagsOf(text("\u00a9alb"), text("aART"), text("\u00a9day").take(4).toIntOrNull() ?: 0)
        return Result(tags, tags != null || whole)
    }

    /** Finds a child box named [name] between [from] and [until]: (content start, content end). */
    private fun box(b: ByteArray, from: Int, until: Int, name: String): Pair<Int, Int>? {
        val want = name.toByteArray(Charsets.ISO_8859_1)
        var pos = from
        while (pos + 8 <= minOf(until, b.size)) {
            var size = be32(b, pos)
            var head = 8
            if (size == 1L && pos + 16 <= b.size) {
                size = (be32(b, pos + 8) shl 32) or be32(b, pos + 12)
                head = 16
            } else if (size == 0L) {
                size = (until - pos).toLong()
            }
            if (size < head) return null
            val match = (0 until 4).all { b[pos + 4 + it] == want[it] }
            val end = pos + size
            if (match) return (pos + head) to end.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            if (end > until) return null
            pos = end.toInt()
        }
        return null
    }

    // ---- Lyrics and replay gain, for the player ----

    /**
     * The words of the song from its own tags ("" when it has none): ID3 USLT, the LYRICS field of
     * FLAC and Ogg, and MP4's ©lyr. Read from the first bytes of the file, so a tag larger than the
     * bytes given can hide them.
     */
    fun lyrics(bytes: ByteArray): String = when {
        startsWith(bytes, "ID3") -> id3Frame(bytes, "USLT", "ULT") { b, s, n -> id3Lyrics(b, s, n) }
        startsWith(bytes, "fLaC") -> flacComment(bytes, "LYRICS", "UNSYNCEDLYRICS")
        startsWith(bytes, "OggS") -> oggComment(bytes, "LYRICS", "UNSYNCEDLYRICS")
        bytes.size >= 8 && String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> mp4Text(bytes, "\u00a9lyr")
        else -> ""
    }

    /**
     * The replay gain the song asks for, in dB (negative plays it quieter), or null when its tags
     * carry none. [album] asks for the album's gain rather than the track's.
     */
    fun replayGainDb(bytes: ByteArray, album: Boolean = false): Float? {
        val key = if (album) "REPLAYGAIN_ALBUM_GAIN" else "REPLAYGAIN_TRACK_GAIN"
        val text = when {
            startsWith(bytes, "ID3") -> id3Frame(bytes, "TXXX") { b, s, n -> txxxValue(b, s, n, key) }
            startsWith(bytes, "fLaC") -> flacComment(bytes, key)
            startsWith(bytes, "OggS") -> oggComment(bytes, key)
            else -> ""
        }
        return gainOf(text)
    }

    private val gainNumber = Regex("""[-+]?\d+(?:[.,]\d+)?""")

    /** "-7.23 dB" is -7.23; "0.00 dB" is 0. */
    private fun gainOf(text: String): Float? = gainNumber.find(text)?.value?.replace(',', '.')?.toFloatOrNull()

    /** Walks the ID3v2 frames and decodes the first one whose id is in [ids] with [decode]. */
    private fun id3Frame(b: ByteArray, vararg ids: String, decode: (ByteArray, Int, Int) -> String): String {
        if (b.size < 10) return ""
        val version = u8(b, 3)
        val flags = u8(b, 5)
        val tagSize = syncsafe(b, 6)
        val end = 10 + tagSize
        var pos = 10
        if (flags and 0x40 != 0 && version >= 3 && b.size >= 14) {
            pos += if (version == 4) syncsafe(b, 10) else (be32(b, 10).toInt() + 4)
        }
        val idLen = if (version == 2) 3 else 4
        val headLen = if (version == 2) 6 else 10
        while (pos + headLen <= minOf(end, b.size)) {
            val id = String(b, pos, idLen, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val size = when (version) {
                2 -> (u8(b, pos + 3) shl 16) or (u8(b, pos + 4) shl 8) or u8(b, pos + 5)
                4 -> syncsafe(b, pos + 4)
                else -> be32(b, pos + 4).toInt()
            }
            val dataStart = pos + headLen
            if (size <= 0 || dataStart + size > end || dataStart + size > b.size) break
            if (ids.any { it == id }) {
                val out = decode(b, dataStart, size)
                if (out.isNotBlank()) return out
            }
            pos = dataStart + size
        }
        return ""
    }

    /** A USLT frame: an encoding byte, three language bytes, the name of the lyrics, then the words. */
    private fun id3Lyrics(b: ByteArray, start: Int, size: Int): String {
        if (size < 5) return ""
        val enc = u8(b, start)
        val end = start + size
        val cs = charsetOf(enc)
        var i = start + 4
        if (i >= end) return ""
        val wide = enc == 1 || enc == 2
        i = if (wide) skipWide(b, i, end) else skipNarrow(b, i, end)
        i += if (wide) 2 else 1
        if (i >= end) return ""
        return String(b, i, end - i, cs).trim()
    }

    /** A TXXX frame: an encoding byte, the field's name, then its value. */
    private fun txxxValue(b: ByteArray, start: Int, size: Int, want: String): String {
        if (size < 3) return ""
        val enc = u8(b, start)
        val end = start + size
        val cs = charsetOf(enc)
        val wide = enc == 1 || enc == 2
        var i = start + 1
        val nameStart = i
        i = if (wide) skipWide(b, i, end) else skipNarrow(b, i, end)
        val name = if (i > nameStart) String(b, nameStart, i - nameStart, cs).trim() else ""
        if (!name.equals(want, true)) return ""
        i += if (wide) 2 else 1
        if (i >= end) return ""
        return String(b, i, end - i, cs).trim()
    }

    private fun charsetOf(enc: Int): Charset = when (enc) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    /** The index just past a single-byte null terminator. */
    private fun skipNarrow(b: ByteArray, from: Int, until: Int): Int {
        var i = from
        while (i < until && b[i] != 0.toByte()) i++
        return i
    }

    /** The index just past a two-byte null terminator (UTF-16 text). */
    private fun skipWide(b: ByteArray, from: Int, until: Int): Int {
        var i = from
        while (i + 1 < until && !(b[i] == 0.toByte() && b[i + 1] == 0.toByte())) i += 2
        return i
    }

    /** The LYRICS field of a FLAC file's comment block. */
    private fun flacComment(b: ByteArray, vararg keys: String): String {
        var pos = 4
        while (pos + 4 <= b.size) {
            val header = u8(b, pos)
            val last = header and 0x80 != 0
            val type = header and 0x7f
            val len = (u8(b, pos + 1) shl 16) or (u8(b, pos + 2) shl 8) or u8(b, pos + 3)
            val start = pos + 4
            if (type == 4) {
                if (start + len > b.size) return ""
                return vorbisValue(b, start, start + len, keys)
            }
            if (last) return ""
            pos = start + len
        }
        return ""
    }

    /** The LYRICS field of an Ogg Vorbis or Opus file's comment header. */
    private fun oggComment(b: ByteArray, vararg keys: String): String {
        val all = oggPages(b)
        val vorbis = byteArrayOf(3) + "vorbis".toByteArray(Charsets.ISO_8859_1)
        val opus = "OpusTags".toByteArray(Charsets.ISO_8859_1)
        findBytes(all, vorbis)?.let { return vorbisValue(all, it + vorbis.size, all.size, keys) }
        findBytes(all, opus)?.let { return vorbisValue(all, it + opus.size, all.size, keys) }
        return ""
    }

    /** One value from a Vorbis comment block ("KEY=value"), or "" when the block has no such key. */
    private fun vorbisValue(b: ByteArray, from: Int, until: Int, keys: Array<out String>): String {
        var pos = from
        if (pos + 4 > until) return ""
        val vendor = le32(b, pos).toInt()
        pos += 4 + vendor
        if (pos + 4 > until || vendor < 0) return ""
        val count = le32(b, pos).toInt()
        pos += 4
        repeat(count.coerceAtMost(500)) {
            if (pos + 4 > until) return ""
            val len = le32(b, pos).toInt()
            pos += 4
            if (len < 0 || pos + len > until) return ""
            val c = String(b, pos, len, Charsets.UTF_8)
            pos += len
            val eq = c.indexOf('=')
            if (eq > 0 && keys.any { it.equals(c.substring(0, eq), true) }) {
                val v = c.substring(eq + 1).trim()
                if (v.isNotEmpty()) return v
            }
        }
        return ""
    }

    /** A text box of an MP4 file's tags (©lyr and the like). */
    private fun mp4Text(b: ByteArray, name: String): String {
        val moov = box(b, 0, b.size, "moov") ?: return ""
        val udta = box(b, moov.first, moov.second, "udta") ?: return ""
        val meta = box(b, udta.first, udta.second, "meta") ?: return ""
        // "meta" is a full box: 4 bytes of version and flags before its children.
        val ilst = box(b, meta.first + 4, meta.second, "ilst") ?: return ""
        val item = box(b, ilst.first, ilst.second, name) ?: return ""
        val data = box(b, item.first, item.second, "data") ?: return ""
        val from = data.first + 8
        val end = minOf(data.second, b.size)
        return if (from < end) String(b, from, end - from, Charsets.UTF_8).trim() else ""
    }
}
