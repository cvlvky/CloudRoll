package com.cvlvky.cloudroll.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** Plain logic of the gallery, with made-up rows only. */
class GalleryLogicTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val today: LocalDate = LocalDate.of(2026, 12, 2)

    private fun at(y: Int, m: Int, d: Int, h: Int = 12): Int = LocalDateTime.of(y, m, d, h, 0).toEpochSecond(ZoneOffset.UTC).toInt()

    private fun rows(vararg dates: Int, type: Int = GType.PHOTO): RowSet =
        RowSet.of(dates.mapIndexed { i, d -> IndexRow(chatId = 100L + i % 3, msgId = 1000L + i, date = d, type = type) })

    @Test
    fun filesSentAsDocumentsAreSortedIntoPhotosAndVideos() {
        assertEquals(GType.IMAGE_FILE, Formats.fileType("image/heic", "IMG_0001.HEIC"))
        assertEquals(GType.IMAGE_FILE, Formats.fileType("application/octet-stream", "beach.dng"))
        assertEquals(GType.IMAGE_FILE, Formats.fileType("", "logo.svg"))
        assertEquals(GType.IMAGE_FILE, Formats.fileType("image/jxl", "photo"))
        assertEquals(GType.IMAGE_FILE, Formats.fileType("image/avif", "x.avif"))
        assertEquals(GType.IMAGE_FILE, Formats.fileType("image/x-sony-arw", ""))
        assertEquals(GType.VIDEO_FILE, Formats.fileType("video/x-matroska", "Sample.Film.2024.1080p.mkv"))
        assertEquals(GType.VIDEO_FILE, Formats.fileType("application/octet-stream", "clip.MOV"))
        assertEquals(GType.VIDEO_FILE, Formats.fileType("video/mp4", ""))
        assertNull(Formats.fileType("application/pdf", "notes.pdf"))
        assertNull(Formats.fileType("application/zip", "pack.zip"))
        assertNull(Formats.fileType("audio/mpeg", "song.mp3"))
    }

    @Test
    fun formatsAndBadges() {
        assertEquals("jpg", Formats.formatOf("image/jpeg", "a.JPEG"))
        assertEquals("heic", Formats.formatOf("image/heic", "no-extension"))
        assertEquals("png", Formats.formatOf("application/octet-stream", "screen.png"))
        assertEquals("mkv", Formats.formatOf("video/x-matroska", "film"))
        assertEquals("", Formats.extOf("archive."))
        assertEquals("", Formats.extOf("name.with space"))
        assertEquals("RAW", Formats.badge("nef"))
        assertEquals("HEIC", Formats.badge("heic"))
        assertEquals("JPG", Formats.badge("jpg"))
        assertEquals("", Formats.badge(""))
        assertTrue(Formats.isDecodable("avif"))
        assertTrue(Formats.isDecodable("jxl"))
        assertTrue(Formats.isDecodable("svg"))
        assertTrue(Formats.isDecodable(""))
        assertFalse(Formats.isDecodable("tiff"))
        assertFalse(Formats.isDecodable("psd"))
    }

    @Test
    fun sqlForAView() {
        val q = GalleryQuery(types = listOf(0, 2), chats = setOf(5L), hidden = setOf(9L), search = "beach 50%", sort = Sort.OLDEST)
        val sql = GallerySql.build(q)
        assertTrue(sql.where, sql.where.contains("type IN (0,2)"))
        assertTrue(sql.where, sql.where.contains("chat_id IN (5)"))
        assertTrue(sql.where, sql.where.contains("chat_id NOT IN (9)"))
        assertEquals(listOf("%beach%", "%50\\%%"), sql.args.toList())
        assertEquals("date ASC, msg_id ASC", sql.orderBy)
    }

    @Test
    fun searchAlsoMatchesChatNames() {
        val sql = GallerySql.build(GalleryQuery(types = listOf(0), search = "trip", searchChats = setOf(7L, 8L)))
        assertTrue(sql.where, sql.where.contains("OR chat_id IN (7,8)"))
    }

    @Test
    fun anEmptyChatChoiceShowsNothingAndNoChoiceShowsAll() {
        assertTrue(GallerySql.build(GalleryQuery(types = listOf(0), chats = emptySet())).where.endsWith("AND 0"))
        assertEquals("type IN (0)", GallerySql.build(GalleryQuery(types = listOf(0))).where)
    }

    @Test
    fun sortsBySizeAndLength() {
        assertEquals("size DESC, date DESC", GallerySql.build(GalleryQuery(listOf(1), sort = Sort.LARGEST)).orderBy)
        val longest = GallerySql.build(GalleryQuery(listOf(1), sort = Sort.LONGEST))
        assertEquals("duration DESC, date DESC", longest.orderBy)
        assertTrue(longest.where.contains("duration > 0"))
        assertFalse(Sort.LARGEST.byDate)
        assertTrue(Sort.OLDEST.byDate)
    }

    @Test
    fun likeEscapesWildcards() {
        assertEquals("%a\\_b%", GallerySql.likeArg("A_b"))
        assertEquals("%c\\\\d%", GallerySql.likeArg("c\\d"))
    }

    @Test
    fun groupsByDayNewestFirst() {
        val r = rows(at(2026, 12, 2, 10), at(2026, 12, 2, 9), at(2026, 12, 1, 20), at(2026, 11, 15))
        val g = GridLayout.build(r, Group.DAY, utc, today, Locale.UK)
        assertEquals(listOf("Today", "Yesterday", "Sun, 15 Nov"), g.headers.map { it.label })
        assertEquals(7, g.size)
        assertTrue(g.isHeader(0))
        assertEquals(0, g.rowAt(1))
        assertEquals(1, g.rowAt(2))
        assertTrue(g.isHeader(3))
        assertEquals(3, g.rowAt(6))
        assertEquals(0, g.headers[0].firstRow)
        assertEquals(1, g.headers[0].lastRow)
        assertEquals(2, g.headers[1].firstRow)
        assertEquals(2, g.headers[1].lastRow)
        assertEquals("Today", g.headerFor(2)?.label)
        assertEquals("Yesterday", g.headerFor(4)?.label)
        assertEquals("Sun, 15 Nov", g.headerFor(6)?.label)
        assertEquals(6, g.entryOfRow(3))
        assertEquals(4, g.entryOfRow(2))
        assertEquals(1, g.entryOfRow(0))
    }

    @Test
    fun groupsByMonthAndYear() {
        val r = rows(at(2026, 11, 30), at(2026, 11, 2), at(2025, 12, 31), at(2025, 1, 1), at(2024, 3, 10))
        val months = GridLayout.build(r, Group.MONTH, utc, today, Locale.UK)
        assertEquals(listOf("November", "December 2025", "January 2025", "March 2024"), months.headers.map { it.label })
        assertEquals(9, months.size)
        val years = GridLayout.build(r, Group.YEAR, utc, today, Locale.UK)
        assertEquals(listOf("2026", "2025", "2024"), years.headers.map { it.label })
        assertEquals("Nov 2026", years.headers[0].shortLabel)
        assertEquals(1, years.headers[1].firstRow.let { it - 1 })
        assertEquals(3, years.headers[1].lastRow)
    }

    @Test
    fun groupsOldestFirstToo() {
        val r = rows(at(2024, 3, 10), at(2025, 1, 1), at(2025, 1, 1, 18), at(2026, 12, 2))
        val g = GridLayout.build(r, Group.DAY, utc, today, Locale.UK)
        assertEquals(listOf("10 Mar 2024", "1 Jan 2025", "Today"), g.headers.map { it.label })
        assertEquals(1, g.headers[1].firstRow)
        assertEquals(2, g.headers[1].lastRow)
    }

    @Test
    fun noHeadersWhenNotSortedByDate() {
        val r = rows(at(2026, 1, 1), at(2025, 1, 1), at(2024, 1, 1))
        val g = GridLayout.build(r, null, utc, today, Locale.UK)
        assertEquals(3, g.size)
        assertTrue(g.headers.isEmpty())
        assertNull(g.headerFor(1))
        assertEquals(2, g.entryOfRow(2))
    }

    @Test
    fun emptyViews() {
        val g = GridLayout.build(RowSet.EMPTY, Group.DAY, utc, today, Locale.UK)
        assertEquals(0, g.size)
        assertEquals(0, RowSet.EMPTY.size)
        assertEquals(-1, RowSet.EMPTY.indexOf("1:1"))
    }

    @Test
    fun weekdayNamesForThisWeek() {
        val r = rows(at(2026, 11, 28))
        val g = GridLayout.build(r, Group.DAY, utc, today, Locale.UK)
        assertEquals("Saturday, 28 Nov", g.headers.single().label)
    }

    @Test
    fun rowKeysAndLookups() {
        val r = RowSet.of(listOf(IndexRow(5, 100, at(2026, 1, 1), GType.VIDEO, size = 2048, duration = 75, format = "mkv")))
        assertEquals("5:100", r.key(0))
        assertEquals(0, r.indexOf("5:100"))
        assertEquals(75, r.durations[0])
        assertEquals("mkv", r.formats[0])
    }

    @Test
    fun plainWords() {
        assertEquals("1,240 photos · 85 videos", GalleryWords.albumCounts(1240, 85))
        assertEquals("1 photo", GalleryWords.albumCounts(1, 0))
        assertEquals("2 videos", GalleryWords.albumCounts(0, 2))
        assertEquals("0 photos", GalleryWords.albumCounts(0, 0))
        assertEquals("3 years ago", GalleryWords.yearsAgo(LocalDate.of(2023, 12, 2), today))
        assertEquals("1 year ago", GalleryWords.yearsAgo(LocalDate.of(2025, 12, 2), today))
        assertEquals("This year", GalleryWords.yearsAgo(LocalDate.of(2026, 1, 2), today))
    }

    @Test
    fun telegramWaits() {
        assertEquals(34, GalleryWords.floodWaitSeconds("Too Many Requests: retry after 34"))
        assertEquals(7, GalleryWords.floodWaitSeconds("FLOOD_WAIT_7"))
        assertNull(GalleryWords.floodWaitSeconds("CHAT_NOT_FOUND"))
    }

    @Test
    fun codeFilesAreNotVideos() {
        assertNull(Formats.fileType("video/mp2t", "index.ts", size = 4_000))
        assertNull(Formats.fileType("text/plain", "module.mts", size = 9_000_000))
        assertNull(Formats.fileType("application/typescript", "app.ts"))
        assertEquals(GType.VIDEO_FILE, Formats.fileType("video/mp2t", "Recording.ts", size = 80_000_000))
        assertEquals(GType.VIDEO_FILE, Formats.fileType("", "camcorder.mts", size = 2_000_000))
        assertEquals(GType.IMAGE_FILE, Formats.fileType("image/svg+xml", "icon.svg", size = 1_000))
    }

    @Test
    fun avifNeedsAndroid12() {
        assertFalse(Formats.isDecodable("avif", sdk = 30))
        assertTrue(Formats.isDecodable("avif", sdk = 31))
        assertTrue(Formats.isDecodable("heic", sdk = 29))
        assertFalse(Formats.isDecodable("tiff", sdk = 35))
    }

    @Test
    fun photosNeverSortByLength() {
        assertEquals(Sort.NEWEST, Sort.LONGEST.forPhotos())
        assertEquals(Sort.OLDEST, Sort.OLDEST.forPhotos())
        assertEquals(Sort.LARGEST, Sort.LARGEST.forPhotos())
    }

    @Test
    fun daysFollowThePhonesTimeZone() {
        // 22:30 UTC on 1 December is already 01:30 on 2 December in Qatar (UTC+3).
        val late = LocalDateTime.of(2026, 12, 1, 22, 30).toEpochSecond(ZoneOffset.UTC).toInt()
        val r = rows(late, at(2026, 12, 1, 8))
        val qatar = GridLayout.build(r, Group.DAY, ZoneId.of("Asia/Qatar"), today, Locale.UK)
        assertEquals(listOf("Today", "Yesterday"), qatar.headers.map { it.label })
        val utcDays = GridLayout.build(r, Group.DAY, utc, today, Locale.UK)
        assertEquals(listOf("Yesterday"), utcDays.headers.map { it.label })
    }

    @Test
    fun theIndexBelongsToOneAccount() {
        assertEquals(OwnerAction.KEEP, IndexOwner.action(owner = 11, me = 11, rows = 500))
        assertEquals(OwnerAction.CLAIM, IndexOwner.action(owner = 0, me = 11, rows = 0))
        assertEquals(OwnerAction.CLEAR, IndexOwner.action(owner = 0, me = 11, rows = 3))
        assertEquals(OwnerAction.CLEAR, IndexOwner.action(owner = 22, me = 11, rows = 0))
        assertTrue(IndexOwner.mayUse(owner = 11, me = 11))
        assertFalse(IndexOwner.mayUse(owner = 22, me = 11))
        assertFalse(IndexOwner.mayUse(owner = 0, me = 11))
        assertFalse(IndexOwner.mayUse(owner = 11, me = null))
    }

    @Test
    fun fastScrollerTargets() {
        assertEquals(0, GalleryWords.scrollTarget(0f, 100))
        assertEquals(99, GalleryWords.scrollTarget(1f, 100))
        assertEquals(50, GalleryWords.scrollTarget(0.5f, 101))
        assertEquals(9, GalleryWords.scrollTarget(2f, 10))
        assertEquals(0, GalleryWords.scrollTarget(-1f, 10))
        assertEquals(0, GalleryWords.scrollTarget(0.5f, 0))
    }
}
