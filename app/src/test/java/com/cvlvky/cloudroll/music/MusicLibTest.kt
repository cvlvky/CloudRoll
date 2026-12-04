package com.cvlvky.cloudroll.music

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Artists and albums from made-up songs, and the library database. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class MusicLibTest {
    private fun song(chat: Long, msg: Long, title: String, artist: String, group: Long = 0, caption: String = "", album: String = "", date: Int = msg.toInt()) =
        Song(chat, msg, date, title, artist, 200, group, caption, album)

    @Test
    fun splitsArtistNames() {
        assertEquals(listOf("Sample Singer", "Other Voice", "Third One"), MusicLib.artistsOf("Sample Singer, Other Voice & Third One"))
        assertEquals(listOf("Band", "Guest"), MusicLib.artistsOf("Band feat. Guest"))
        assertEquals(listOf("Band", "Guest"), MusicLib.artistsOf("Band ft Guest"))
        assertEquals(emptyList<String>(), MusicLib.artistsOf("Unknown artist"))
        assertEquals(emptyList<String>(), MusicLib.artistsOf(""))
    }

    @Test
    fun artistsCountedWithTheirCommonSpelling() {
        val songs = listOf(
            song(1, 1, "A", "Sample Singer"),
            song(1, 2, "B", "sample singer & Other Voice"),
            song(1, 3, "C", "Sample Singer"),
            song(2, 4, "D", "Other Voice"),
            song(2, 5, "E", "Solo"),
        )
        val artists = MusicLib.artists(songs)
        assertEquals("Sample Singer", artists[0].name)
        assertEquals(3, artists[0].count)
        assertEquals("Other Voice", artists[1].name)
        assertEquals(2, artists[1].count)
        assertEquals(3, MusicLib.songsOfArtist(songs, "SAMPLE SINGER").size)
    }

    @Test
    fun albumsFromTagsAndSongsPostedTogether() {
        val songs = listOf(
            song(1, 1, "Track 1", "X", album = "Blue Sky"),
            song(1, 2, "Track 2", "X", album = "Blue Sky"),
            song(2, 3, "Track 3", "Y", album = "blue sky"),
            song(3, 10, "Rain - Part 1", "Z", group = 77, caption = ""),
            song(3, 11, "Rain - Part 2", "Z", group = 77),
            song(3, 12, "Lone", "Z", group = 78),
            song(4, 20, "One", "W", group = 5, caption = "Festival Songs"),
            song(4, 21, "Two", "W", group = 5),
            song(5, 30, "Alone", "V"),
        )
        val albums = MusicLib.albums(songs) { "Chat ${it.chatId}" }
        val names = albums.map { it.name }
        assertTrue(names.contains("Blue Sky"))
        assertEquals(3, albums.first { it.name == "Blue Sky" }.count)
        assertTrue("$names", names.contains("Rain - Part"))
        assertTrue(names.contains("Festival Songs"))
        assertEquals(3, albums.size)
        assertEquals(listOf(10L, 11L), MusicLib.songsOfAlbum(songs, "Rain - Part") { "" }.map { it.msgId })
    }

    @Test
    fun sameAlbumNamesStayApart() {
        val songs = listOf(
            song(1, 1, "a", "X", album = "Hits"),
            song(1, 2, "b", "X", album = "Hits"),
            song(2, 3, "c", "Y", group = 9, caption = "Hits"),
            song(2, 4, "d", "Y", group = 9),
        )
        val names = MusicLib.albums(songs) { "" }.map { it.name }
        assertEquals(listOf("Hits", "Hits (2)"), names)
        assertEquals(2, MusicLib.songsOfAlbum(songs, "Hits (2)") { "" }.size)
    }

    @Test
    fun groupNameFallsBackToSharedTitleStart() {
        assertEquals("Movie Songs", MusicLib.groupName(listOf(song(1, 1, "Movie Songs - 01", "a"), song(1, 2, "Movie Songs - 02", "a"))))
        assertEquals(null, MusicLib.groupName(listOf(song(1, 1, "Abc", "a"), song(1, 2, "Xyz", "a"))))
    }

    @Test
    fun libraryKeepsAlbumTagsWhenSongsComeAgain() {
        MusicLib.reopen(ApplicationProvider.getApplicationContext())
        MusicLib.clear()
        assertEquals(2, MusicLib.put(listOf(song(1, 1, "A", "X"), song(1, 2, "B", "X"))))
        MusicLib.setAlbum(1, 1, "Tagged", 1)
        assertEquals(0, MusicLib.put(listOf(song(1, 1, "A again", "X"))))
        val all = MusicLib.songs(emptySet(), emptySet())
        assertEquals("Tagged", all.first { it.msgId == 1L }.album)
        assertEquals("A again", all.first { it.msgId == 1L }.title)
        assertEquals(0, MusicLib.songs(emptySet(), setOf(1L)).size)
        assertEquals(0, MusicLib.songs(setOf(2L), emptySet()).size)
        MusicLib.remove(1, longArrayOf(2))
        assertEquals(1, MusicLib.count())
    }
}
