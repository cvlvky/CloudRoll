package com.cvlvky.cloudroll.saved

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Saved tab's database against real SQLite, with made-up files. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class SavedDbTest {
    private fun item(id: Long, name: String, size: Long, kind: String = "file", text: String = "") =
        SavedItem(id, 1_760_000_000 + id.toInt(), kind, Category.of(kind, "", name), "", name, size, 0, "", 0, text, "")

    @Before
    fun setUp() {
        SavedDb.reopen(ApplicationProvider.getApplicationContext())
        SavedDb.clearAll()
        SavedDb.putItems(
            listOf(
                item(1L shl 20, "plan.pdf", 1_000, text = "#site drawings"),
                item(2L shl 20, "IMG_1.jpg", 2_000, kind = "photo"),
                item(3L shl 20, "clip.mp4", 50_000, kind = "video", text = "#site #clip"),
                item(4L shl 20, "old.zip", 7_000),
            ),
        )
    }

    @Test
    fun keepsItemsAndTheirTags() {
        assertEquals(4, SavedDb.count())
        assertEquals(4L shl 20, SavedDb.newestId())
        val tags = SavedDb.tags()
        assertEquals(listOf("site"), tags[1L shl 20])
        assertEquals(setOf("site", "clip"), tags[3L shl 20]!!.toSet())
        // An edited caption replaces the old tags.
        SavedDb.putItems(listOf(item(3L shl 20, "clip.mp4", 50_000, kind = "video", text = "#holiday")))
        assertEquals(listOf("holiday"), SavedDb.tags()[3L shl 20])
        assertEquals(Category.VIDEOS, SavedDb.items().first { it.msgId == 3L shl 20 }.category)
    }

    @Test
    fun foldersCountTheirFiles() {
        val work = SavedDb.createFolder("Work")
        assertEquals(work, SavedDb.createFolder("work"))
        val home = SavedDb.createFolder("Home")
        SavedDb.place(listOf(1L shl 20, 2L shl 20), work)
        SavedDb.place(listOf(4L shl 20), home)
        val folders = SavedDb.folders()
        assertEquals(listOf("Home", "Work"), folders.map { it.name })
        assertEquals(2, folders.first { it.id == work }.count)
        assertEquals(3_000L, folders.first { it.id == work }.size)
        SavedDb.renameFolder(home, "Old stuff")
        assertEquals(listOf("Old stuff", "Work"), SavedDb.folders().map { it.name })
        SavedDb.deleteFolder(work)
        assertEquals(mapOf((4L shl 20) to home), SavedDb.placements())
        SavedDb.place(listOf(4L shl 20), null)
        assertTrue(SavedDb.placements().isEmpty())
    }

    @Test
    fun trashRemembersTheFolder() {
        val work = SavedDb.createFolder("Work")
        SavedDb.place(listOf(1L shl 20), work)
        SavedDb.trash(listOf(1L shl 20, 4L shl 20))
        assertEquals(Folders.TRASH, SavedDb.placements()[1L shl 20])
        SavedDb.restore(listOf(1L shl 20, 4L shl 20))
        assertEquals(work, SavedDb.placements()[1L shl 20])
        assertNull(SavedDb.placements()[4L shl 20])
        // The folder is gone by the time it is restored: back to Unsorted.
        SavedDb.trash(listOf(1L shl 20))
        SavedDb.deleteFolder(work)
        assertEquals(Folders.TRASH, SavedDb.placements()[1L shl 20])
        SavedDb.restore(listOf(1L shl 20))
        assertNull(SavedDb.placements()[1L shl 20])
    }

    @Test
    fun theSameEventTwiceChangesNothing() {
        SavedDb.putItems(listOf(item(1L shl 20, "plan.pdf", 1_000, text = "#site drawings")))
        assertEquals(4, SavedDb.count())
        assertEquals(listOf("site"), SavedDb.tags()[1L shl 20])
        val work = SavedDb.createFolder("Work")
        SavedDb.place(listOf(1L shl 20), work)
        SavedDb.trash(listOf(1L shl 20))
        SavedDb.trash(listOf(1L shl 20))
        SavedDb.restore(listOf(1L shl 20))
        assertEquals(work, SavedDb.placements()[1L shl 20])
        SavedDb.restore(listOf(1L shl 20))
        assertEquals(work, SavedDb.placements()[1L shl 20])
        assertEquals(0, SavedDb.removeItems(listOf(99L shl 20)))
    }

    @Test
    fun deletedMessagesLeaveEverywhere() {
        val work = SavedDb.createFolder("Work")
        SavedDb.place(listOf(1L shl 20), work)
        assertEquals(1, SavedDb.removeItems(listOf(1L shl 20, 99L)))
        assertTrue(SavedDb.placements().isEmpty())
        assertNull(SavedDb.tags()[1L shl 20])
        assertEquals(3, SavedDb.count())
    }

    @Test
    fun rebuildKeepsFoldersAndSignOutKeepsNothing() {
        val work = SavedDb.createFolder("Work")
        SavedDb.place(listOf(2L shl 20), work)
        SavedDb.setMeta("loaded", "1")
        SavedDb.clearCopy()
        assertEquals(0, SavedDb.count())
        assertNull(SavedDb.meta("loaded"))
        assertEquals(1, SavedDb.folders().size)
        SavedDb.setMeta("owner", "12345")
        SavedDb.clearAll()
        assertTrue(SavedDb.folders().isEmpty())
        assertTrue(SavedDb.placements().isEmpty())
        assertNull(SavedDb.meta("owner"))
    }

    @Test
    fun foldersComeBackFromTheBackupFile() {
        val work = SavedDb.createFolder("Work")
        val bills = SavedDb.createFolder("Bills")
        SavedDb.place(listOf(1L shl 20, 2L shl 20), work)
        SavedDb.place(listOf(4L shl 20), bills)
        SavedDb.trash(listOf(3L shl 20))
        val json = SavedDb.exportJson(now = 1_700_000_000_000)
        val root = JSONObject(json)
        assertEquals("CloudRoll", root.getString("app"))
        assertEquals(2, root.getJSONArray("folders").length())

        // A new phone: the same messages (minus one deleted since), and one file already placed there.
        SavedDb.clearAll()
        SavedDb.putItems(
            listOf(
                item(1L shl 20, "plan.pdf", 1_000),
                item(3L shl 20, "clip.mp4", 50_000, kind = "video"),
                item(4L shl 20, "old.zip", 7_000),
            ),
        )
        val mine = SavedDb.createFolder("Mine")
        SavedDb.place(listOf(4L shl 20), mine)
        val present = SavedDb.items().mapTo(HashSet()) { it.msgId }
        val placed = SavedDb.importJson(json, present)
        assertEquals(1, placed)
        val p = SavedDb.placements()
        val workNow = SavedDb.folders().first { it.name == "Work" }.id
        assertEquals(workNow, p[1L shl 20])
        // The trash is not brought back: that file waits in Unsorted.
        assertNull(p[3L shl 20])
        assertEquals(mine, p[4L shl 20])
        assertEquals(setOf("Bills", "Mine", "Work"), SavedDb.folders().map { it.name }.toSet())
        assertEquals(0, SavedDb.importJson("""{"app":"Other","folders":[{"name":"X","items":[1048576]}]}""", present))
    }

    @Test
    fun aFolderThatIsGoneMeansUnsorted() {
        val work = SavedDb.createFolder("Work")
        SavedDb.deleteFolder(work)
        SavedDb.place(listOf(1L shl 20), work)
        assertNull(SavedDb.placements()[1L shl 20])
        val json = """{"app":"CloudRoll","folders":[{"name":"Trash","items":[1048576]},{"name":"  ","items":[2097152]}]}"""
        assertEquals(0, SavedDb.importJson(json, setOf(1L shl 20, 2L shl 20)))
        assertTrue(SavedDb.folders().isEmpty())
    }

    @Test
    fun smallSettings() {
        assertNull(SavedDb.meta("backup_msg"))
        SavedDb.setMeta("backup_msg", "77")
        assertEquals("77", SavedDb.meta("backup_msg"))
        SavedDb.setMeta("backup_msg", null)
        assertNull(SavedDb.meta("backup_msg"))
    }
}
