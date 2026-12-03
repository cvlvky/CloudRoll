package com.cvlvky.cloudroll.ui

import com.cvlvky.cloudroll.saved.Category
import com.cvlvky.cloudroll.saved.Folder
import com.cvlvky.cloudroll.saved.Folders
import com.cvlvky.cloudroll.saved.SavedData
import com.cvlvky.cloudroll.saved.SavedItem
import com.cvlvky.cloudroll.saved.SavedOrder
import com.cvlvky.cloudroll.saved.SavedSort
import com.cvlvky.cloudroll.saved.Tags
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * How long the Saved tab's first page and a sort take for 20,000 made-up files. Both run off the
 * main thread in the app; this guards against them getting slow. The times go to timing.txt.
 */
class SavedHomeTimingTest {
    private fun fake(n: Int): SavedData {
        val kinds = listOf("photo", "video", "file", "audio", "voice", "link")
        val items = (1..n).map { i ->
            val k = kinds[i % kinds.size]
            val name = if (k == "file") "file_${i % 3000}.pdf" else ""
            SavedItem(
                msgId = i.toLong() shl 20,
                date = 1_700_000_000 + i,
                kind = k,
                category = Category.of(k, "", name),
                mime = "",
                name = name,
                size = (i % 5000).toLong() * 1000 + 1,
                origin = if (i % 7 == 0) "Sample channel ${i % 40}" else "",
                originId = if (i % 7 == 0) -(i % 40).toLong() - 1 else 0,
                text = if (i % 11 == 0) "#tag${i % 30} note" else "",
                url = if (k == "link") "https://example.com/$i" else "",
            )
        }
        val placed = items.filterIndexed { i, _ -> i % 5 == 0 }.associate { it.msgId to (it.msgId % 4 + 1) } +
            items.filterIndexed { i, _ -> i % 97 == 0 }.associate { it.msgId to Folders.TRASH }
        val folders = (1L..4L).map { Folder(it, "Folder $it", 0, 0) }
        return SavedData(items, placed, folders, items.associate { it.msgId to Tags.of(it.text) }.filterValues { it.isNotEmpty() })
    }

    private fun timed(block: () -> Unit): Long {
        block()
        val t0 = System.nanoTime()
        block()
        return (System.nanoTime() - t0) / 1_000_000
    }

    @Test
    fun twentyThousandFiles() {
        val d = fake(20_000)
        var dupes = 0
        val home = timed { dupes = savedHomeOf(d).duplicateSets }
        val sort = timed { SavedOrder.sort(d.items, SavedSort.NAME) }
        val search = timed { SavedOrder.search(d.items, "file_12 pdf") }
        runCatching {
            File("build/outputs/roborazzi").mkdirs()
            File("build/outputs/roborazzi/timing.txt").writeText(
                "Saved tab, 20,000 files on the JVM: first page $home ms, sort by name $sort ms, search $search ms\n",
            )
        }
        assertTrue(dupes > 0)
        assertTrue("first page took $home ms", home < 1_500)
        assertTrue("sort took $sort ms", sort < 1_500)
        assertTrue("search took $search ms", search < 1_500)
    }
}
