package com.cvlvky.cloudroll.saved

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** The Saved tab's plain logic, with made-up files, names and links. */
class SavedLogicTest {
    private fun at(y: Int, m: Int, d: Int, h: Int = 12): Int = LocalDateTime.of(y, m, d, h, 0).toEpochSecond(ZoneOffset.UTC).toInt()

    private fun item(
        id: Long,
        name: String = "",
        size: Long = 0,
        kind: String = "file",
        date: Int = at(2026, 11, 1),
        mime: String = "",
        text: String = "",
        origin: String = "",
        originId: Long = 0,
        url: String = "",
        duration: Int = 0,
    ) = SavedItem(id, date, kind, Category.of(kind, mime, name), mime, name, size, duration, origin, originId, text, url)

    @Test
    fun categoriesFromKindNameAndType() {
        assertEquals(Category.PHOTOS, Category.of("photo", "", ""))
        assertEquals(Category.VIDEOS, Category.of("gif", "", ""))
        assertEquals(Category.DOCUMENTS, Category.of("file", "application/pdf", "site report.pdf"))
        assertEquals(Category.VIDEOS, Category.of("file", "application/octet-stream", "Sample.Film.mkv.001"))
        assertEquals(Category.APPS, Category.of("file", "", "tool.apk"))
        assertEquals(Category.ARCHIVES, Category.of("file", "", "drawings.zip"))
        assertEquals(Category.MUSIC, Category.of("file", "audio/flac", "track.flac"))
        assertEquals(Category.PHOTOS, Category.of("file", "", "IMG_0001.HEIC"))
        assertEquals(Category.VOICE, Category.of("voice", "audio/ogg", ""))
        assertEquals(Category.LINKS, Category.of("link", "", ""))
        assertEquals(Category.OTHER, Category.of("file", "application/octet-stream", "data.bin"))
        assertEquals(Category.DOCUMENTS, Category.of("file", "text/plain", "notes"))
        assertEquals(Category.DOCUMENTS, Category.of("file", "application/epub+zip", "novel.epub"))
        assertEquals(Category.ARCHIVES, Category.of("file", "application/zip", "download"))
        assertEquals(Category.APPS, Category.of("file", "application/vnd.android.package-archive", "installer"))
    }

    @Test
    fun hashtagsAreUniqueAndNeedTwoLetters() {
        assertEquals(listOf("Goa2026", "family"), Tags.of("Trip #Goa2026 with #family and #goa2026 again, not#this, #a"))
        assertEquals(listOf("बिल", "invoice_12"), Tags.of("#बिल #invoice_12"))
        assertTrue(Tags.of("no tags here").isEmpty())
    }

    @Test
    fun folderNamesAreCheckedInPlainWords() {
        assertEquals("Work files" to null, Folders.check("  Work   files ", emptyList()))
        assertEquals("Give the folder a name", Folders.check("   ", emptyList()).second)
        assertEquals("Keep it under 40 letters", Folders.check("x".repeat(41), emptyList()).second)
        assertEquals("That name is used by CloudRoll", Folders.check("trash", emptyList()).second)
        assertEquals("You already have a folder with this name", Folders.check("work FILES", listOf("Work files")).second)
    }

    @Test
    fun splitFilesJoinOnlyWhenComplete() {
        assertEquals("mkv", SplitFiles.innerExt("Film.mkv.001"))
        assertEquals("pdf", SplitFiles.innerExt("notes.PDF"))
        assertEquals("" , SplitFiles.innerExt("README"))
        assertEquals("Film.mkv" to 2, SplitFiles.partOf("Film.mkv.002"))
        assertNull(SplitFiles.partOf("notes.pdf"))
        val names = listOf("Film.mkv.002", "Film.mkv.001", "Film.mkv.003", "other.zip", "Show.avi.001", "Show.avi.003", "Pic.jpg.001")
        assertEquals(mapOf("Film.mkv" to listOf(1, 0, 2)), SplitFiles.groups(names))
        assertEquals(mapOf("a.bin" to listOf(0, 1)), SplitFiles.groups(listOf("a.bin.000", "a.bin.001")))
        assertTrue(SplitFiles.groups(listOf("b.bin.002", "b.bin.003")).isEmpty())
    }

    @Test
    fun telegramLinksAreRead() {
        assertEquals(TgLink("samplechannel", null, 123), TgLink.parse("https://t.me/samplechannel/123"))
        assertEquals(TgLink(null, 1234567890, 45), TgLink.parse("t.me/c/1234567890/45"))
        assertEquals(TgLink(null, 1234567890, 45, 7), TgLink.parse("https://t.me/c/1234567890/7/45?single"))
        assertEquals(TgLink("samplechannel", null, 9), TgLink.parse("https://telegram.me/samplechannel/9/"))
        assertNull(TgLink.parse("https://t.me/joinchat/abcdef"))
        assertNull(TgLink.parse("https://t.me/abc/12"))
        assertNull(TgLink.parse("https://example.com/samplechannel/1"))
        assertEquals("https://t.me/c/1234567890/45", TgLink.parse("t.me/c/1234567890/7/45")!!.url())
        val all = TgLink.all("see t.me/samplechannel/1, t.me/samplechannel/1\nhttps://t.me/otherchannel/9 and junk")
        assertEquals(listOf(TgLink("samplechannel", null, 1), TgLink("otherchannel", null, 9)), all)
    }

    @Test
    fun rangesStayInOneChatAndAreCapped() {
        val a = TgLink("samplechannel", null, 14)
        val b = TgLink("SampleChannel", null, 10)
        assertEquals(listOf(10L, 11L, 12L, 13L, 14L), TgLink.range(a, b))
        val far = TgLink.range(TgLink("samplechannel", null, 1), TgLink("samplechannel", null, 5_000), max = 500)
        assertEquals(500, far.size)
        assertEquals(1L, far.first())
        val failed = runCatching { TgLink.range(a, TgLink("otherchannel", null, 3)) }
        assertTrue(failed.exceptionOrNull() is IllegalArgumentException)
        assertEquals(5L shl 20, TgLink.tdlibId(5))
    }

    @Test
    fun sortingDuplicatesAndSearch() {
        val items = listOf(
            item(1, "beta.pdf", 300, date = at(2026, 11, 1), text = "Monthly report"),
            item(2, "Alpha.mkv", 9_000, date = at(2026, 11, 3), origin = "Sample Movies"),
            item(3, "alpha.MKV", 9_000, date = at(2026, 11, 5)),
            item(4, "", 0, kind = "link", date = at(2026, 11, 2), text = "Useful page", url = "https://example.com/guide"),
            item(5, "song.mp3", 4_000, kind = "audio", date = at(2026, 11, 4)),
        )
        assertEquals(listOf(3L, 5L, 2L, 4L, 1L), SavedOrder.sort(items, SavedSort.NEWEST).map { it.msgId })
        assertEquals(listOf(1L, 4L, 2L, 5L, 3L), SavedOrder.sort(items, SavedSort.OLDEST).map { it.msgId })
        assertEquals(listOf(2L, 3L, 1L, 5L, 4L), SavedOrder.sort(items, SavedSort.NAME).map { it.msgId })
        assertEquals(listOf(3L, 2L, 5L, 1L, 4L), SavedOrder.sort(items, SavedSort.SIZE).map { it.msgId })
        assertEquals(Category.VIDEOS, SavedOrder.sort(items, SavedSort.TYPE).first().category)
        val dupes = SavedOrder.duplicates(items)
        assertEquals(listOf(listOf(3L, 2L)), dupes.map { g -> g.map { it.msgId } })
        assertEquals(9_000L, SavedViews.duplicateWaste(dupes))
        assertEquals(listOf(1L), SavedOrder.search(items, "monthly REPORT").map { it.msgId })
        assertEquals(listOf(4L), SavedOrder.search(items, "example guide").map { it.msgId })
        assertEquals(listOf(2L), SavedOrder.search(items, "sample movies").map { it.msgId })
        assertEquals(5, SavedOrder.search(items, "   ").size)
    }

    @Test
    fun keepOneOfEachPrefersTheCopyInAFolder() {
        val newest = item(3, "Alpha.mkv", 9_000, date = at(2026, 11, 5))
        val inFolder = item(2, "Alpha.mkv", 9_000, date = at(2026, 11, 3))
        val inTrash = item(1, "Alpha.mkv", 9_000, date = at(2026, 11, 1))
        val group = listOf(newest, inFolder, inTrash)
        val placed = mapOf(2L to 10L, 1L to Folders.TRASH)
        assertEquals(2L, SavedOrder.keepOne(group, placed).msgId)
        assertEquals(3L, SavedOrder.keepOne(group, emptyMap()).msgId)
        assertEquals(listOf(3L, 1L), SavedOrder.extraCopies(listOf(group), placed))
    }

    @Test
    fun onlyFilesInTheTrashCanBeDeletedForGood() {
        val placed = mapOf(1L to Folders.TRASH, 2L to 10L, 4L to Folders.TRASH)
        assertEquals(listOf(1L, 4L), SavedViews.onlyTrash(listOf(1L, 2L, 3L, 4L), placed))
        assertTrue(SavedViews.onlyTrash(listOf(2L, 3L), placed).isEmpty())
        assertEquals(10L, SavedViews.commonPlace(listOf(2L), placed))
        assertNull(SavedViews.commonPlace(listOf(3L, 5L), placed))
        assertEquals(SavedViews.MIXED, SavedViews.commonPlace(listOf(2L, 3L), placed))
        assertEquals("https://example.com/x", SavedViews.openable("example.com/x"))
        assertEquals("http://example.com", SavedViews.openable(" http://example.com "))
    }

    private fun fixture(): SavedData {
        val items = listOf(
            item(1, "plan.pdf", 1_000, text = "#site #Plan"),
            item(2, "IMG_1.jpg", 2_000, kind = "photo", text = "#site", origin = "Sample Channel", originId = -100),
            item(3, "clip.mp4", 50_000, kind = "video", origin = "Sample Channel", originId = -100),
            item(4, "old.zip", 7_000, origin = "A friend"),
            item(5, "trash.txt", 10, text = "#site"),
        )
        val placed = mapOf(1L to 10L, 2L to 10L, 5L to Folders.TRASH)
        val folders = listOf(Folder(10, "Work", 2, 3_000))
        val tags = items.associate { it.msgId to Tags.of(it.text) }.filterValues { it.isNotEmpty() }
        return SavedData(items, placed, folders, tags)
    }

    @Test
    fun placesShowTheRightFiles() {
        val d = fixture()
        assertEquals(listOf(1L, 2L), SavedViews.of(d, SavedPlace(SavedPlace.Kind.FOLDER, 10)).map { it.msgId })
        assertEquals(listOf(3L, 4L), SavedViews.of(d, SavedPlace(SavedPlace.Kind.UNSORTED)).map { it.msgId })
        assertEquals(listOf(5L), SavedViews.of(d, SavedPlace(SavedPlace.Kind.TRASH)).map { it.msgId })
        assertEquals(listOf(1L, 2L, 3L, 4L), SavedViews.of(d, SavedPlace(SavedPlace.Kind.ALL)).map { it.msgId })
        assertEquals(listOf(2L, 3L), SavedViews.of(d, SavedPlace(SavedPlace.Kind.ORIGIN, -100, title = "Sample Channel")).map { it.msgId })
        assertEquals(listOf(4L), SavedViews.of(d, SavedPlace(SavedPlace.Kind.ORIGIN, 0, title = "a FRIEND")).map { it.msgId })
        assertEquals(listOf(1L, 2L), SavedViews.of(d, SavedPlace(SavedPlace.Kind.TAG, tag = "SITE")).map { it.msgId })
        assertEquals(listOf(3L), SavedViews.of(d, SavedPlace.category(Category.VIDEOS)).map { it.msgId })
        assertEquals(1, SavedViews.trashCount(d))
        assertEquals(listOf(3L, 4L), SavedViews.unsorted(d).map { it.msgId })
    }

    @Test
    fun totalsOriginsAndTagsLeaveTheTrashOut() {
        val d = fixture()
        val totals = SavedViews.totals(d)
        assertEquals(listOf(Category.VIDEOS, Category.ARCHIVES, Category.PHOTOS, Category.DOCUMENTS), totals.map { it.category })
        assertEquals(60_000L, totals.sumOf { it.size })
        assertEquals(listOf("Sample Channel" to 2, "A friend" to 1), SavedViews.origins(d.items).map { it.name to it.count })
        assertEquals(listOf("site" to 2, "Plan" to 1), SavedViews.tags(d))
    }

    @Test
    fun emptySavedMessages() {
        val d = SavedData()
        assertTrue(SavedViews.totals(d).isEmpty())
        assertEquals(0, SavedViews.trashCount(d))
        assertTrue(SavedViews.of(d, SavedPlace(SavedPlace.Kind.ALL)).isEmpty())
        assertTrue(SavedViews.of(d, SavedPlace(SavedPlace.Kind.DUPLICATES)).isEmpty())
        assertTrue(SavedViews.tags(d).isEmpty())
        assertTrue(SavedViews.origins(d.items).isEmpty())
        assertTrue(SplitFiles.groups(emptyList()).isEmpty())
        assertTrue(TgLink.all("").isEmpty())
        assertEquals(0L, SavedViews.duplicateWaste(emptyList()))
    }

    @Test
    fun placesSurviveRotation() {
        val p = SavedPlace(SavedPlace.Kind.FOLDER, 42, "", "Bills | 2026 ✓")
        assertEquals(p, SavedPlace.decode(p.encode()))
        assertEquals(SavedPlace.category(Category.MUSIC), SavedPlace.decode(SavedPlace.category(Category.MUSIC).encode()))
        assertNull(SavedPlace.decode("nonsense"))
        assertNull(SavedPlace.decode(""))
    }

    @Test
    fun wordsForTheList() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 12, 3)
        assertEquals("Today", SavedWords.date(at(2026, 12, 3, 8), zone, today, Locale.UK))
        assertEquals("Yesterday", SavedWords.date(at(2026, 12, 2), zone, today, Locale.UK))
        assertEquals("16 Nov", SavedWords.date(at(2026, 11, 16), zone, today, Locale.UK))
        assertEquals("16 Nov 2025", SavedWords.date(at(2025, 11, 16), zone, today, Locale.UK))
        assertEquals("MKV part", SavedWords.kind(item(1, "Film.mkv.001")))
        assertEquals("Photo", SavedWords.kind(item(2, kind = "photo")))
        assertEquals("Video · 2:05", SavedWords.kind(item(3, kind = "video", duration = 125)))
        assertEquals("example.com", SavedWords.kind(item(4, kind = "link", url = "https://www.example.com/a")))
        assertEquals(
            "PDF · 1.5 MB · 16 Nov · from Sample Channel",
            SavedWords.line(item(5, "plan.pdf", 1_572_864, date = at(2026, 11, 16), origin = "Sample Channel"), zone, today, Locale.UK),
        )
        assertEquals("1 file", SavedWords.count(1, "file", "files"))
        assertEquals("12,345 files", SavedWords.count(12_345, "file", "files"))
    }
}
