package com.cvlvky.cloudroll.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Playlists, play history and watched marks against real SQLite, with made-up songs. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class DbExtrasTest {
    @Before
    fun setUp() {
        Db.reopen(ApplicationProvider.getApplicationContext())
        Db.clearAccountExtras()
    }

    private fun item(k: String) = PlaylistItem(k, "Song $k", "Sample Band", 0)

    @Test
    fun playlistsKeepOrderAndSkipDoubles() {
        val id = Db.createPlaylist("  Road trip  ")
        assertEquals(3, Db.addToPlaylist(id, listOf(item("1:1"), item("1:2"), item("2:5"))))
        assertEquals(0, Db.addToPlaylist(id, listOf(item("1:2"))))
        assertEquals(listOf("1:1", "1:2", "2:5"), Db.playlistItems(id).map { it.key })
        Db.movePlaylistItem(id, 2, 0)
        assertEquals(listOf("2:5", "1:1", "1:2"), Db.playlistItems(id).map { it.key })
        Db.removeFromPlaylist(id, "1:1")
        assertEquals(listOf(0, 1), Db.playlistItems(id).map { it.pos })
        val p = Db.playlist(id)!!
        assertEquals("Road trip", p.name)
        assertEquals(2, p.count)
        Db.renamePlaylist(id, "Evening")
        assertEquals("Evening", Db.playlist(id)!!.name)
        Db.deletePlaylist(id)
        assertTrue(Db.playlists().isEmpty())
        assertTrue(Db.playlistItems(id).isEmpty())
    }

    @Test
    fun playsCountUp() {
        Db.recordPlay("1:1")
        Db.recordPlay("1:2")
        Db.recordPlay("1:1")
        Db.recordPlay("1:1")
        assertEquals(listOf("1:1", "1:2"), Db.recentPlays().sorted())
        assertEquals(listOf("1:1" to 3), Db.mostPlayed())
    }

    @Test
    fun watchedMarks() {
        Db.markWatched("5:10")
        Db.markWatched("5:11")
        assertEquals(setOf("5:10"), Db.watchedOf(listOf("5:10", "5:12")))
        assertEquals(2, Db.watchedSince(0).size)
        Db.unmarkWatched("5:10")
        assertTrue(Db.watchedOf(listOf("5:10")).isEmpty())
        Db.savePosition("5:12", 5, 12, 60_000, 3_600_000, "Sample")
        assertEquals(60_000L, Db.positionsOf(listOf("5:12", "5:13"))["5:12"]?.position)
    }
}
