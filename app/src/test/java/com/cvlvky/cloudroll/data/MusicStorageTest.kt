package com.cvlvky.cloudroll.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The music tables, against a real SQLite database: the queue comes back exactly as it was left,
 * play counts and the artist and album lists follow the plays, and lyrics round-trip.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MusicStorageTest {

    @Before
    fun setUp() {
        Db.init(ApplicationProvider.getApplicationContext())
        Db.clearQueue()
    }

    private fun row(id: Int, title: String = "Song $id", artist: String = "Artist A", album: String = "Album A") = QueueRow(
        key = "10:$id",
        chatId = 10L,
        messageId = id.toLong(),
        fileId = 1000 + id,
        title = title,
        artist = artist,
        album = album,
        duration = 200,
        mime = "audio/mpeg",
    )

    @Test
    fun `the queue comes back in order, with the place in it`() {
        val rows = listOf(row(1), row(2), row(3))
        Db.saveQueue(rows, current = 1, position = 42_000L, shuffle = true, repeat = 2)

        val saved = Db.loadQueue()
        assertNotNull(saved)
        saved!!
        assertEquals(3, saved.rows.size)
        assertEquals(listOf("10:1", "10:2", "10:3"), saved.rows.map { it.key })
        assertEquals("Song 2", saved.rows[1].title)
        assertEquals(1002, saved.rows[1].fileId)
        assertEquals(1, saved.current)
        assertEquals(42_000L, saved.position)
        assertTrue(saved.shuffle)
        assertEquals(2, saved.repeat)
    }

    @Test
    fun `reordering is what is stored`() {
        Db.saveQueue(listOf(row(1), row(2), row(3)), 0, 0L, false, 0)
        Db.saveQueue(listOf(row(3), row(1), row(2)), 0, 0L, false, 0)
        assertEquals(listOf("10:3", "10:1", "10:2"), Db.loadQueue()!!.rows.map { it.key })
    }

    @Test
    fun `clearing leaves nothing behind`() {
        Db.saveQueue(listOf(row(1)), 0, 0L, false, 0)
        Db.clearQueue()
        assertNull(Db.loadQueue())
    }

    @Test
    fun `a play is counted, and shows in recent, artists and albums`() {
        val r = row(77, "Counting Song", "Counting Artist", "Counting Album")
        Db.bumpPlay(r)
        Db.bumpPlay(r)
        assertEquals(2, Db.playsOf(r.key))
        assertTrue(Db.recentTracks().any { it.key == r.key })
        assertTrue(Db.mostPlayed().any { it.key == r.key })
        assertTrue(Db.artists().any { it.first == "Counting Artist" })
        assertTrue(Db.albums().any { it.first == "Counting Album" })
        assertTrue(Db.byArtist("Counting Artist").any { it.key == r.key })
        assertTrue(Db.byAlbum("Counting Album").any { it.key == r.key })
    }

    @Test
    fun `lyrics are saved, read and removed`() {
        val key = "10:555"
        Db.saveLyrics(key, "[00:01.00] Hello", "typed")
        val saved = Db.lyrics(key)
        assertNotNull(saved)
        assertEquals("[00:01.00] Hello", saved!!.first)
        assertEquals("typed", saved.second)
        Db.deleteLyrics(key)
        assertNull(Db.lyrics(key))
    }

    @Test
    fun `saving lyrics again replaces them`() {
        val key = "10:556"
        Db.saveLyrics(key, "first", "typed")
        Db.saveLyrics(key, "second", "lrclib")
        assertEquals("second", Db.lyrics(key)!!.first)
        assertEquals("lrclib", Db.lyrics(key)!!.second)
    }
}
