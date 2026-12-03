package com.cvlvky.cloudroll.gallery

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneOffset

/** The index database against real SQLite, with made-up chats and messages. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class GalleryDbTest {
    private fun at(y: Int, m: Int, d: Int, h: Int = 12): Int = LocalDateTime.of(y, m, d, h, 0).toEpochSecond(ZoneOffset.UTC).toInt()

    @Before
    fun setUp() {
        GalleryDb.reopen(ApplicationProvider.getApplicationContext())
        GalleryDb.clear()
        GalleryDb.put(
            listOf(
                IndexRow(1, 10, at(2026, 11, 1), GType.PHOTO, size = 300_000, text = "sunset at the beach"),
                IndexRow(1, 11, at(2026, 11, 2), GType.VIDEO, size = 9_000_000, duration = 61),
                IndexRow(2, 20, at(2026, 11, 3), GType.IMAGE_FILE, size = 4_000_000, format = "heic", text = "img_0042.heic"),
                IndexRow(2, 21, at(2026, 10, 5), GType.VIDEO_FILE, size = 700_000_000, duration = 7200, format = "mkv", text = "sample.film.mkv"),
                IndexRow(3, 30, at(2025, 12, 2), GType.PHOTO, size = 250_000),
                IndexRow(3, 31, at(2026, 11, 4), GType.PHOTO, size = 120_000),
            ),
        )
    }

    @Test
    fun addsOnlyNewRowsAndKeepsOneCopy() {
        val added = GalleryDb.put(listOf(IndexRow(1, 10, at(2026, 11, 1), GType.PHOTO), IndexRow(4, 40, at(2026, 11, 5), GType.PHOTO)))
        assertEquals(1, added)
        assertEquals(7, GalleryDb.total())
    }

    @Test
    fun photosNewestFirstWithOriginals() {
        val r = GalleryDb.load(GalleryQuery(types = GType.PHOTOS.toList()))
        assertEquals(listOf("3:31", "2:20", "1:10", "3:30"), (0 until r.size).map { r.key(it) })
        assertEquals("heic", r.formats[1])
    }

    @Test
    fun photosWithoutOriginals() {
        val r = GalleryDb.load(GalleryQuery(types = listOf(GType.PHOTO)))
        assertEquals(3, r.size)
    }

    @Test
    fun videosLongestFirst() {
        val r = GalleryDb.load(GalleryQuery(types = GType.VIDEOS.toList(), sort = Sort.LONGEST))
        assertEquals(listOf("2:21", "1:11"), (0 until r.size).map { r.key(it) })
    }

    @Test
    fun largestFirstAndOldestFirst() {
        val big = GalleryDb.load(GalleryQuery(types = GType.ALL.toList(), sort = Sort.LARGEST))
        assertEquals("2:21", big.key(0))
        val old = GalleryDb.load(GalleryQuery(types = GType.ALL.toList(), sort = Sort.OLDEST))
        assertEquals("3:30", old.key(0))
    }

    @Test
    fun chatChoiceHiddenChatsAndSearch() {
        assertEquals(2, GalleryDb.load(GalleryQuery(types = GType.ALL.toList(), chats = setOf(1L))).size)
        assertEquals(4, GalleryDb.load(GalleryQuery(types = GType.ALL.toList(), hidden = setOf(3L))).size)
        assertEquals(0, GalleryDb.load(GalleryQuery(types = GType.ALL.toList(), chats = emptySet())).size)
        val found = GalleryDb.load(GalleryQuery(types = GType.ALL.toList(), search = "BEACH"))
        assertEquals(listOf("1:10"), (0 until found.size).map { found.key(it) })
        val byChat = GalleryDb.load(GalleryQuery(types = GType.ALL.toList(), search = "nothing like this", searchChats = setOf(3L)))
        assertEquals(2, byChat.size)
    }

    @Test
    fun firstScreenLimit() {
        assertEquals(2, GalleryDb.load(GalleryQuery(types = GType.ALL.toList()), limit = 2).size)
    }

    @Test
    fun albumsHaveCountsAndTheNewestCover() {
        val albums = GalleryDb.albums(hidden = emptySet())
        assertEquals(listOf(3L, 2L, 1L), albums.map { it.chatId })
        val chat2 = albums.first { it.chatId == 2L }
        assertEquals(1, chat2.photos)
        assertEquals(1, chat2.videos)
        assertEquals(20L, chat2.coverMsg)
        assertEquals(listOf(1L, 2L), GalleryDb.albums(hidden = setOf(3L)).map { it.chatId }.sorted())
        assertEquals(listOf(2L), GalleryDb.albums(hidden = emptySet(), only = setOf(2L)).map { it.chatId })
    }

    @Test
    fun countsAndRemoval() {
        val c = GalleryDb.counts()
        assertEquals(4, c.photos)
        assertEquals(2, c.videos)
        assertEquals(at(2025, 12, 2), c.oldest)
        GalleryDb.remove(1, longArrayOf(10, 11))
        assertEquals(4, GalleryDb.total())
        GalleryDb.removeChat(2)
        assertEquals(2, GalleryDb.total())
    }

    @Test
    fun onThisDayFindsEarlierYears() {
        val r = GalleryDb.onThisDay("12-02", before = at(2026, 1, 1), hidden = emptySet())
        assertEquals(listOf("3:30"), (0 until r.size).map { r.key(it) })
        assertEquals(0, GalleryDb.onThisDay("12-02", before = at(2026, 1, 1), hidden = setOf(3L)).size)
    }

    @Test
    fun removeSaysWhetherAnythingWentAway() {
        assertEquals(1, GalleryDb.remove(3, longArrayOf(30, 99)))
        assertEquals(0, GalleryDb.remove(3, longArrayOf(30)))
        assertEquals(0, GalleryDb.remove(3, longArrayOf()))
    }

    @Test
    fun scannedCountIsKeptForTheDataCaps() {
        GalleryDb.saveStream(IndexSync.FILES, StreamState(head = 5, tail = 1, done = false, scanned = 1_300))
        assertEquals(1_300, GalleryDb.stream(IndexSync.FILES).scanned)
    }

    @Test
    fun anOlderIndexFileIsRebuilt() {
        // A first test build kept its streams table without the "scanned" column (version 1).
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        GalleryDb.close()
        val file = ctx.getDatabasePath("gallery.db")
        ctx.deleteDatabase("gallery.db")
        file.parentFile?.mkdirs()
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            old.execSQL("CREATE TABLE media (chat_id INTEGER NOT NULL, msg_id INTEGER NOT NULL, date INTEGER NOT NULL, type INTEGER NOT NULL, PRIMARY KEY (chat_id, msg_id))")
            old.execSQL("CREATE TABLE streams (id INTEGER PRIMARY KEY, head INTEGER, tail INTEGER, done INTEGER)")
            old.execSQL("CREATE TABLE chats (chat_id INTEGER NOT NULL, stream INTEGER NOT NULL, from_id INTEGER, done INTEGER, PRIMARY KEY (chat_id, stream))")
            old.execSQL("INSERT INTO media VALUES (1, 1, 100, 0)")
            old.version = 1
        }
        GalleryDb.reopen(ctx)
        assertEquals(0, GalleryDb.total())
        GalleryDb.saveStream(IndexSync.MEDIA, StreamState(head = 9, tail = 3, done = false, scanned = 42))
        assertEquals(42, GalleryDb.stream(IndexSync.MEDIA).scanned)
    }

    @Test
    fun syncStateIsRemembered() {
        assertFalse(GalleryDb.stream(IndexSync.MEDIA).done)
        GalleryDb.saveStream(IndexSync.MEDIA, StreamState(head = 200, tail = 100, done = true))
        val s = GalleryDb.stream(IndexSync.MEDIA)
        assertEquals(200, s.head)
        assertEquals(100, s.tail)
        assertTrue(s.done)
        GalleryDb.saveChatState(5, IndexSync.FILES, 777, false)
        assertEquals(777L to false, GalleryDb.chatState(5, IndexSync.FILES))
        GalleryDb.clear()
        assertFalse(GalleryDb.stream(IndexSync.MEDIA).done)
        assertEquals(0, GalleryDb.total())
    }

    @Test
    fun photosForPeopleNewestFirstAfterTheCursor() {
        val all = GalleryDb.photosBefore(listOf(1L, 3L), Int.MAX_VALUE, Long.MAX_VALUE, 10)
        assertEquals(listOf(31L, 10L, 30L), all.map { it.second })
        val next = GalleryDb.photosBefore(listOf(1L, 3L), all[0].third, all[0].second, 10)
        assertEquals(listOf(10L, 30L), next.map { it.second })
        assertEquals(3, GalleryDb.photoCount(listOf(1L, 3L)))
        // Image files are not looked at for faces; no chats means nothing.
        assertEquals(0, GalleryDb.photoCount(listOf(2L)))
        assertEquals(0, GalleryDb.photoCount(emptyList()))
        assertTrue(GalleryDb.photosBefore(emptyList(), Int.MAX_VALUE, Long.MAX_VALUE, 10).isEmpty())
    }

    @Test
    fun longVideosForMovies() {
        val rows = GalleryDb.longVideos(hidden = emptySet())
        assertEquals(listOf(21L), rows.map { it.msgId })
        assertEquals("sample.film.mkv", rows[0].text)
        assertEquals(7200, rows[0].duration)
        assertTrue(GalleryDb.longVideos(hidden = setOf(2L)).isEmpty())
    }

    @Test
    fun songAndVideoCountsPerChat() {
        GalleryDb.saveKindCount("audio", 5, KindCount(12, 1_000))
        GalleryDb.saveKindCount("video", 5, KindCount(3, 1_000))
        GalleryDb.saveKindCount("audio", 6, KindCount(-1, 2_000))
        GalleryDb.saveKindCount("audio", 6, KindCount(4, 3_000))
        assertEquals(mapOf(5L to KindCount(12, 1_000), 6L to KindCount(4, 3_000)), GalleryDb.kindCounts("audio"))
        assertEquals(mapOf(5L to KindCount(3, 1_000)), GalleryDb.kindCounts("video"))
        GalleryDb.clear()
        assertTrue(GalleryDb.kindCounts("audio").isEmpty())
    }
}
