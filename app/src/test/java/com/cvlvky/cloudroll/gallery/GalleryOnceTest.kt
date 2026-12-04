package com.cvlvky.cloudroll.gallery

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** "Show each photo once" and finding photos by their words, against real SQLite with made-up rows. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class GalleryOnceTest {
    @Before
    fun setUp() {
        GalleryDb.reopen(ApplicationProvider.getApplicationContext())
        GalleryDb.clear()
        GalleryDb.put(
            listOf(
                // One photo forwarded to three chats (same file id), sent first in chat 1.
                IndexRow(1, 10, 1_000, GType.PHOTO, size = 300_000, uid = "same"),
                IndexRow(2, 20, 2_000, GType.PHOTO, size = 300_000, uid = "same"),
                IndexRow(3, 30, 3_000, GType.PHOTO, size = 300_000, uid = "same"),
                // Different photos, and one indexed before file ids were kept.
                IndexRow(1, 11, 1_500, GType.PHOTO, size = 100_000, uid = "other"),
                IndexRow(2, 21, 2_500, GType.PHOTO, size = 120_000),
                IndexRow(3, 31, 3_500, GType.VIDEO, size = 9_000_000, uid = "same"),
            ),
        )
    }

    private fun keys(q: GalleryQuery): List<String> = GalleryDb.load(q).let { r -> (0 until r.size).map { r.key(it) } }

    @Test
    fun everyCopyWhenOff() {
        assertEquals(5, keys(GalleryQuery(types = listOf(GType.PHOTO))).size)
    }

    @Test
    fun firstCopyOnlyWhenOn() {
        assertEquals(listOf("2:21", "1:11", "1:10"), keys(GalleryQuery(types = listOf(GType.PHOTO), once = true)))
    }

    @Test
    fun aHiddenChatsCopyDoesNotHideTheOthers() {
        // Chat 1 is hidden, so its first copy is too; chat 2's copy is the first one left.
        assertEquals(listOf("2:21", "2:20"), keys(GalleryQuery(types = listOf(GType.PHOTO), hidden = setOf(1L), once = true)))
    }

    @Test
    fun onlyTheChosenChatsCount() {
        assertEquals(listOf("3:30"), keys(GalleryQuery(types = listOf(GType.PHOTO), chats = setOf(3L), once = true)))
    }

    @Test
    fun videosAndPhotosDontHideEachOther() {
        assertEquals(listOf("3:31"), keys(GalleryQuery(types = listOf(GType.VIDEO), once = true)))
    }

    @Test
    fun fillsMissingFileIds() {
        assertEquals(1, GalleryDb.countWithoutUid())
        assertEquals(listOf(2L to 21L), GalleryDb.withoutUid(10))
        GalleryDb.setUids(2, mapOf(21L to "same"))
        assertEquals(0, GalleryDb.countWithoutUid())
        // Now an older copy (chat 1) exists, so 2:21 is hidden too.
        assertEquals(listOf("1:11", "1:10"), keys(GalleryQuery(types = listOf(GType.PHOTO), once = true)))
    }

    @Test
    fun wordsFoundInPhotosCountAsFound() {
        val q = GalleryQuery(types = listOf(GType.PHOTO), search = "receipt", searchKeys = setOf("3:30", "1:11"))
        assertEquals(listOf("3:30", "1:11"), keys(q))
        assertEquals(null, GallerySql.keyValues(emptyList()))
        assertEquals("(1, 2), (3, 4)", GallerySql.keyValues(listOf("1:2", "bad", "3:4")))
    }

    @Test
    fun showOnceStaysQuickWithManyPhotos() {
        GalleryDb.clear()
        val rows = (1..60_000L).map { i -> IndexRow(i % 400, i, (i * 7).toInt(), GType.PHOTO, size = 200_000, uid = if (i % 5 == 0L) "dup${i % 1_000}" else "u$i") }
        rows.chunked(5_000).forEach { GalleryDb.put(it) }
        val q = GalleryQuery(types = listOf(GType.PHOTO), once = true)
        GalleryDb.load(q)
        val t0 = System.nanoTime()
        val r = GalleryDb.load(q)
        val ms = (System.nanoTime() - t0) / 1_000_000
        runCatching {
            File("build/outputs/roborazzi").mkdirs()
            File("build/outputs/roborazzi/gallery-once-timing.txt").writeText("Show each photo once, 60,000 photos (12,000 forwarded copies): $ms ms on the test machine, ${r.size} shown.\n")
        }
        // 48,000 photos sent once, and one of each of the 200 forwarded ones.
        assertEquals(48_000 + 200, r.size)
        assertTrue("took $ms ms", ms < 3_000)
    }
}
