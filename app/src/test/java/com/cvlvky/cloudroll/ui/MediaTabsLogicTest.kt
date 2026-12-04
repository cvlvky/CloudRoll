package com.cvlvky.cloudroll.ui

import com.cvlvky.cloudroll.gallery.GalleryWords
import com.cvlvky.cloudroll.gallery.KindCount
import com.cvlvky.cloudroll.movies.Film
import com.cvlvky.cloudroll.movies.FilmCopy
import com.cvlvky.cloudroll.movies.Show
import com.cvlvky.cloudroll.tg.ChatInfo
import com.cvlvky.cloudroll.tg.ChatKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Words and choices for Music, Video songs and Movies, with made-up chats and files. */
class MediaTabsLogicTest {
    @Test
    fun videoSongNamesComeFromCaptionsOrFiles() {
        assertEquals("Moonlit Harbor (Live)", VideoSongWords.title("Moonlit Harbor (Live) https://t.me/samplechannel/5 #melody @samplechannel\nMore songs daily", ""))
        assertEquals("Rain Song HD", VideoSongWords.title("", "Rain_Song.HD.mp4"))
        assertEquals("VID 0042", VideoSongWords.title("#tag @someone", "VID_0042.mp4"))
        assertEquals("Video", VideoSongWords.title("#tag @someone", "1.mp4"))
        assertEquals("Second line", VideoSongWords.title("🎵\nSecond line", ""))
        assertEquals("Sample Channel · 3 Dec · 4:05", VideoSongWords.line("Sample Channel", "3 Dec", 245))
        val list = listOf("a", "b", "c", "d", "e")
        val shuffled = VideoSongWords.shuffledFrom(list, 3, seed = 42)
        assertEquals("d", shuffled.first())
        assertEquals(list.toSet(), shuffled.toSet())
        assertEquals(emptyList<String>(), VideoSongWords.shuffledFrom(emptyList<String>(), 0))
    }

    @Test
    fun choosersShowSongsAndVideos() {
        val me = 7L
        fun chat(id: Long, order: Long = 0, archive: Long = 0) = ChatInfo(id, "Chat $id", ChatKind.CHANNEL, 0, null, null, order, false, 0, archive)
        val listed = listOf(chat(11, order = 50), chat(me, order = 0).copy(kind = ChatKind.PRIVATE, userId = me), chat(12, archive = 9), chat(13, order = 80))
        val counts = mapOf(11L to KindCount(12, 1), 12L to KindCount(-1, 1), 13L to KindCount(0, 1))
        val picks = kindPicks(listed, me, counts, hidden = setOf(13L)) { if (it == me) "Saved Messages" else "Chat $it" }
        assertEquals(listOf(me, 11L, 12L), picks.map { it.chatId })
        assertEquals("12 songs", ChooserWords.Music.line(picks[1]))
        assertEquals("Archived · Not counted", ChooserWords.Music.line(picks[2]))
        assertEquals("Counting…", ChooserWords.VideoSongs.line(picks[0]))
        assertEquals("No videos", GalleryWords.kindLine(0, "video", "videos", known = true, archived = false))
        assertTrue(picks[2].archived)
        assertFalse(picks[0].known)
    }

    @Test
    fun libraryWords() {
        val copy = FilmCopy(-1, 1, 100, 1L shl 30, 7_200, "1080p")
        val film = Film("orbit city|2023", "Orbit City", 2023, listOf(copy, copy.copy(msgId = 2, quality = "720p")), 100)
        assertEquals("1080p · 2 copies", filmBadge(film))
        assertEquals(null, filmBadge(film.copy(copies = listOf(copy.copy(quality = null)))))
        val show = Show("river town", "River Town", listOf(copy.copy(season = 1, episode = 2), copy.copy(msgId = 3, season = 2, episode = 1)), 100)
        assertEquals("2 episodes · 2 seasons", showLine(show))
        // The same episode from another chat counts once.
        assertEquals("2 episodes · 2 seasons", showLine(show.copy(episodes = show.episodes + copy.copy(chatId = -9, season = 1, episode = 2))))
        assertEquals("S1 E2 · 1080p", copyLabel(copy.copy(season = 1, episode = 2), 0))
        assertEquals("Copy 3", copyLabel(copy.copy(quality = null), 2))
        assertEquals("Episode 4", copyLabel(copy.copy(quality = null, episode = 4), 0))
    }
}
