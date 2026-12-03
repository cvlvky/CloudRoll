package com.cvlvky.cloudroll.transfer

import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.TgMedia
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Link downloads: which files are joined, with made-up messages. */
class LinkArrangeTest {
    private fun file(id: Int, size: Long) =
        File(id, size, size, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r$id", "u$id", false, true, size))

    private fun media(msg: Long, name: String, size: Long = 1_000, chat: Long = -1001) =
        TgMedia(chat, msg, 0, Kind.FILE, file(msg.toInt(), size), null, null, 0, 0, 0, "", "", name, "application/octet-stream", size, true, "")

    @Test
    fun completeSplitSetsAreJoined() {
        val a = media(1, "Film.mkv.002")
        val b = media(2, "Film.mkv.001")
        val c = media(3, "notes.pdf")
        val d = media(4, "Show.avi.001")
        val (singles, joined) = LinkDownloads.arrange(listOf(a, b, c, d, b), join = true)
        assertEquals(listOf(3L, 4L), singles.map { it.messageId })
        assertEquals(listOf("Film.mkv"), joined.keys.toList())
        assertEquals(listOf(2L, 1L), joined.getValue("Film.mkv").map { it.messageId })
        val found = LinkDownloads.Found(singles, joined)
        assertEquals(3, found.files)
        assertEquals(4_000L, found.bytes)
    }

    @Test
    fun joiningCanBeTurnedOff() {
        val (singles, joined) = LinkDownloads.arrange(listOf(media(1, "Film.mkv.002"), media(2, "Film.mkv.001")), join = false)
        assertEquals(2, singles.size)
        assertTrue(joined.isEmpty())
    }
}
