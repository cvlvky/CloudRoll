package com.cvlvky.cloudroll.tg

import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Several chats read as one list, newest first, with made-up messages. */
class MultiChatLoaderTest {
    private fun media(chat: Long, msg: Long, date: Int, kind: Kind = Kind.VIDEO, name: String = "") =
        TgMedia(
            chat, msg, date, kind,
            File(msg.toInt(), 1, 1, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r$msg", "u$msg", false, true, 1)),
            null, null, 0, 0, 60, "", "", name, "video/mp4", 1_000, true, "",
        )

    /** Each chat's messages, newest first, served three at a time. */
    private fun fake(data: Map<Pair<Long, MediaFilter>, List<TgMedia>>, calls: MutableList<String>): suspend (Long, MediaFilter, String) -> Page =
        { chat, filter, cursor ->
            calls += "$chat/$filter/$cursor"
            val all = data[chat to filter].orEmpty()
            val from = cursor.toIntOrNull() ?: 0
            val page = all.drop(from).take(3)
            Page(page, if (from + 3 < all.size) (from + 3).toString() else null)
        }

    @Test
    fun mergesNewestFirstAcrossChats() = runBlocking {
        val a = listOf(media(1, 10, 900), media(1, 9, 700), media(1, 8, 500), media(1, 7, 300), media(1, 6, 100))
        val b = listOf(media(2, 20, 800), media(2, 19, 600), media(2, 18, 200))
        val calls = ArrayList<String>()
        val loader = MultiChatLoader(listOf(1, 2), listOf(MediaFilter.VIDEOS), fetch = fake(mapOf((1L to MediaFilter.VIDEOS) to a, (2L to MediaFilter.VIDEOS) to b), calls))
        val first = loader.page("", size = 4)
        assertEquals(listOf(900, 800, 700, 600), first.items.map { it.date })
        assertEquals("more", first.next)
        val second = loader.page("more", size = 10)
        assertEquals(listOf(500, 300, 200, 100), second.items.map { it.date })
        assertNull(second.next)
        // Each chat is read only when its next item is needed.
        assertEquals(listOf("1/VIDEOS/", "2/VIDEOS/", "1/VIDEOS/3"), calls)
        // Starting again reads from the newest.
        assertEquals(900, loader.page("", size = 1).items.single().date)
    }

    @Test
    fun keepsOnlyWhatBelongsAndEachMessageOnce() = runBlocking {
        val videos = listOf(media(1, 5, 500), media(1, 3, 300))
        val files = listOf(media(1, 5, 500, Kind.FILE, "clip.mp4"), media(1, 4, 400, Kind.FILE, "notes.pdf"), media(1, 2, 200, Kind.FILE, "song.mkv"))
        val loader = MultiChatLoader(
            listOf(1),
            listOf(MediaFilter.VIDEOS, MediaFilter.FILES),
            keep = { it.kind == Kind.VIDEO || it.fileName.endsWith(".mp4") || it.fileName.endsWith(".mkv") },
            fetch = fake(mapOf((1L to MediaFilter.VIDEOS) to videos, (1L to MediaFilter.FILES) to files), ArrayList()),
        )
        val all = loader.page("", size = 20)
        assertEquals(listOf(5L, 3L, 2L), all.items.map { it.messageId })
        assertNull(all.next)
    }

    @Test
    fun noChatsMeansNothing() = runBlocking {
        val p = MultiChatLoader(emptyList(), listOf(MediaFilter.MUSIC), fetch = fake(emptyMap(), ArrayList())).page("")
        assertEquals(0, p.items.size)
        assertNull(p.next)
    }
}
