package com.cvlvky.cloudroll.ui

import com.cvlvky.cloudroll.gallery.AlbumRow
import com.cvlvky.cloudroll.gallery.BestCount
import com.cvlvky.cloudroll.gallery.ChatCount
import com.cvlvky.cloudroll.gallery.ChatCounts
import com.cvlvky.cloudroll.gallery.GalleryWords
import com.cvlvky.cloudroll.tg.ChatInfo
import com.cvlvky.cloudroll.tg.ChatKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every chat in the chooser and in Albums, with made-up chats and counts. */
class ChatChooserTest {
    private val me = 777L

    private fun chat(id: Long, title: String, order: Long = 0, archive: Long = 0, kind: ChatKind = ChatKind.GROUP, userId: Long = 0) =
        ChatInfo(id, title, kind, userId, null, null, order, false, 0, archive)

    private val listed = listOf(
        chat(10, "Zeta group", order = 50),
        chat(me, "", kind = ChatKind.PRIVATE, userId = me),
        chat(11, "Alpha channel", order = 90),
        chat(12, "Old archive", archive = 30),
        chat(13, "Newer archive", archive = 60),
        chat(14, "Hidden one", order = 70),
    )

    private fun title(id: Long) = if (id == me) "Saved Messages" else listed.firstOrNull { it.id == id }?.title ?: "Chat"

    private val indexed = listOf(AlbumRow(11, 5, 1, 100, 11, 1L shl 20), AlbumRow(99, 3, 0, 50, 99, 2L shl 20))

    @Test
    fun everyChatInTelegramsOrder() {
        val counts = mapOf(10L to ChatCount(0, 0, 1), 11L to ChatCount(8, 0, 1), 12L to ChatCount(-1, -1, 1))
        val picks = chooserPicks(listed, me, indexed, counts, hidden = setOf(14L), titleOf = ::title, infoOf = { null })
        assertEquals(listOf(me, 11L, 10L, 13L, 12L, 99L), picks.map { it.chatId })
        val alpha = picks.first { it.chatId == 11L }
        assertEquals(8 to 1, alpha.photos to alpha.videos)
        assertTrue(alpha.known)
        val zeta = picks.first { it.chatId == 10L }
        assertEquals(0, zeta.photos + zeta.videos)
        assertTrue(zeta.known)
        assertFalse(picks.first { it.chatId == 12L }.known)
        assertTrue(picks.first { it.chatId == 12L }.failed)
        assertTrue(picks.first { it.chatId == 12L }.archived)
        assertFalse(picks.first { it.chatId == 13L }.failed)
        assertFalse(picks.first { it.chatId == 13L }.known)
        assertFalse(picks.first { it.chatId == me }.archived)
        assertEquals("Saved Messages", picks.first().title)
        assertEquals(3, picks.last().photos)
    }

    @Test
    fun albumsIncludeCountedChatsNotIndexedYet() {
        val counts = mapOf(10L to ChatCount(0, 0, 1), 11L to ChatCount(8, 0, 1), 12L to ChatCount(-1, -1, 1), 13L to ChatCount(2, 3, 1))
        val albums = allAlbums(indexed, listed, counts, hidden = setOf(14L, 99L), titleOf = ::title, infoOf = { null })
        assertEquals(listOf(11L, 13L), albums.map { it.chatId })
        assertEquals(1L shl 20, albums[0].coverMsg)
        assertEquals(0L, albums[1].coverMsg)
        assertEquals(2 to 3, albums[1].photos to albums[1].videos)
    }

    @Test
    fun wordsAndCounts() {
        assertEquals("3 photos · 2 videos", GalleryWords.pickLine(3, 2, known = true, archived = false))
        assertEquals("Counting…", GalleryWords.pickLine(0, 0, known = false, archived = false))
        assertEquals("Archived · No photos or videos", GalleryWords.pickLine(0, 0, known = true, archived = true))
        assertEquals("Not counted", GalleryWords.pickLine(0, 0, known = false, archived = false, failed = true))
        assertEquals(5 to 4, BestCount.of(AlbumRow(1, 5, 1, 0, 1, 1), ChatCount(2, 4, 0)))
        assertTrue(BestCount.unknown(null, null))
        assertTrue(BestCount.unknown(null, ChatCount(-1, -1, 0)))
        assertFalse(BestCount.unknown(null, ChatCount(0, 0, 0)))
        // One of the two counts came back: what is known shows, and it is asked again later.
        assertFalse(BestCount.unknown(null, ChatCount(-1, 3, 0)))
        assertFalse(BestCount.failed(null, ChatCount(-1, 3, 0)))
        assertEquals(0 to 3, BestCount.of(null, ChatCount(-1, 3, 0)))
        assertFalse(BestCount.hasMedia(null, ChatCount(0, 0, 0)))
        val now = 1_800_000_000_000L
        assertTrue(ChatCounts.stale(null, now))
        assertFalse(ChatCounts.stale(ChatCount(1, 1, now - 1_000), now))
        assertTrue(ChatCounts.stale(ChatCount(1, 1, now - ChatCounts.FRESH_MS - 1), now))
        assertTrue(ChatCounts.stale(ChatCount(1, 1, now + 60_000), now))
    }
}
