package com.cvlvky.cloudroll.gallery

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/*
 * The gallery's plain logic, kept free of Android and Telegram classes so it can be tested on the JVM:
 * what counts as a photo or a video, the format badge, the SQL behind each view, and how rows are
 * grouped under date headers.
 */

/** What an index row is. Photos and videos sent normally, and originals sent as files. */
object GType {
    const val PHOTO = 0
    const val VIDEO = 1
    const val IMAGE_FILE = 2
    const val VIDEO_FILE = 3

    val PHOTOS = intArrayOf(PHOTO, IMAGE_FILE)
    val VIDEOS = intArrayOf(VIDEO, VIDEO_FILE)
    val ALL = intArrayOf(PHOTO, VIDEO, IMAGE_FILE, VIDEO_FILE)

    fun isPhoto(t: Int) = t == PHOTO || t == IMAGE_FILE
    fun isVideo(t: Int) = t == VIDEO || t == VIDEO_FILE
    fun isFile(t: Int) = t == IMAGE_FILE || t == VIDEO_FILE
}

/** Image and video formats by file extension. */
object Formats {
    /** Pictures this app can show: Android's own decoders, plus SVG and JPEG XL. */
    val IMAGE_EXTS = setOf(
        "jpg", "jpeg", "jpe", "jfif", "png", "webp", "gif", "bmp", "dib", "ico", "wbmp",
        "heic", "heif", "heics", "hif", "avif", "avifs", "jxl", "svg",
        "dng", "cr2", "cr3", "nef", "nrw", "arw", "srw", "orf", "rw2", "raf", "pef",
        "tif", "tiff", "psd",
    )

    /** Of those, the ones Android, coil-svg or jxl-coder can actually decode (not TIFF or PSD). */
    val DECODABLE_EXTS = IMAGE_EXTS - setOf("tif", "tiff", "psd", "cr3")

    val RAW_EXTS = setOf("dng", "cr2", "cr3", "nef", "nrw", "arw", "srw", "orf", "rw2", "raf", "pef")

    val VIDEO_EXTS = setOf(
        "mp4", "m4v", "mkv", "mov", "webm", "avi", "3gp", "3g2", "ts", "m2ts", "mts", "wmv", "flv", "mpg", "mpeg", "ogv",
    )

    private val MIME_EXT = mapOf(
        "image/jpeg" to "jpg", "image/jpg" to "jpg", "image/pjpeg" to "jpg", "image/png" to "png", "image/apng" to "png",
        "image/webp" to "webp", "image/gif" to "gif", "image/bmp" to "bmp", "image/x-ms-bmp" to "bmp",
        "image/x-icon" to "ico", "image/vnd.microsoft.icon" to "ico", "image/vnd.wap.wbmp" to "wbmp",
        "image/heic" to "heic", "image/heif" to "heif", "image/heic-sequence" to "heics", "image/heif-sequence" to "heics",
        "image/avif" to "avif", "image/avif-sequence" to "avifs", "image/jxl" to "jxl", "image/svg+xml" to "svg",
        "image/x-adobe-dng" to "dng", "image/dng" to "dng", "image/x-canon-cr2" to "cr2", "image/x-canon-cr3" to "cr3",
        "image/x-nikon-nef" to "nef", "image/x-nikon-nrw" to "nrw", "image/x-sony-arw" to "arw", "image/x-samsung-srw" to "srw",
        "image/x-olympus-orf" to "orf", "image/x-panasonic-rw2" to "rw2", "image/x-fuji-raf" to "raf", "image/x-pentax-pef" to "pef",
        "image/tiff" to "tiff", "image/vnd.adobe.photoshop" to "psd",
        "video/mp4" to "mp4", "video/x-m4v" to "m4v", "video/x-matroska" to "mkv", "video/quicktime" to "mov",
        "video/webm" to "webm", "video/x-msvideo" to "avi", "video/avi" to "avi", "video/3gpp" to "3gp", "video/3gpp2" to "3g2",
        "video/mp2t" to "ts", "video/x-ms-wmv" to "wmv", "video/x-flv" to "flv", "video/mpeg" to "mpg", "video/ogg" to "ogv",
    )

    fun extOf(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot < 0 || dot == fileName.length - 1) return ""
        val e = fileName.substring(dot + 1).lowercase(Locale.ROOT)
        return if (e.length in 1..5 && e.all { it.isLetterOrDigit() }) e else ""
    }

    /** The format of a file, from its name first and its MIME type second ("" when unknown). */
    fun formatOf(mime: String, fileName: String): String {
        val byName = extOf(fileName)
        if (byName.isNotEmpty() && (byName in IMAGE_EXTS || byName in VIDEO_EXTS)) return normalize(byName)
        val m = mime.lowercase(Locale.ROOT).substringBefore(';').trim()
        MIME_EXT[m]?.let { return it }
        return normalize(byName)
    }

    private fun normalize(e: String) = when (e) {
        "jpeg", "jpe", "jfif" -> "jpg"
        "hif" -> "heif"
        "dib" -> "bmp"
        "mpeg" -> "mpg"
        else -> e
    }

    /** Extensions also used by code files (TypeScript): only big files count as video. */
    private val AMBIGUOUS_VIDEO = setOf("ts", "mts")

    /**
     * The gallery type of a file sent as a document, or null when it isn't a picture or a video.
     * [size] tells a real MPEG-TS video (megabytes) from a TypeScript file with the same extension.
     */
    fun fileType(mime: String, fileName: String, size: Long = Long.MAX_VALUE): Int? {
        val m = mime.lowercase(Locale.ROOT)
        if (m.startsWith("text/") || m.contains("javascript") || m.contains("typescript") || m.contains("json")) return null
        val f = formatOf(mime, fileName)
        if (f in AMBIGUOUS_VIDEO && size < 512 * 1024) return null
        return when {
            f in IMAGE_EXTS || (m.startsWith("image/") && f != "") -> GType.IMAGE_FILE
            f in VIDEO_EXTS || m.startsWith("video/") -> GType.VIDEO_FILE
            m.startsWith("image/") -> GType.IMAGE_FILE
            else -> null
        }
    }

    fun isDecodable(format: String) = format.isEmpty() || format in DECODABLE_EXTS

    /** Whether this phone can draw the format: AVIF needs Android 12 (SDK 31). */
    fun isDecodable(format: String, sdk: Int) = isDecodable(format) && (sdk >= 31 || (format != "avif" && format != "avifs"))

    /** The badge on a tile: "RAW" for camera raw files, else the format in capitals. */
    fun badge(format: String): String = when {
        format.isEmpty() -> ""
        format in RAW_EXTS -> "RAW"
        format == "jpg" -> "JPG"
        else -> format.uppercase(Locale.ROOT)
    }
}

enum class Sort(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    LARGEST("Largest first"),
    LONGEST("Longest first"),
    ;

    val byDate get() = this == NEWEST || this == OLDEST

    /** Photos have no length: "Longest first", chosen on the Videos tab, falls back to newest. */
    fun forPhotos(): Sort = if (this == LONGEST) NEWEST else this
}

enum class Group(val label: String) { DAY("Day"), MONTH("Month"), YEAR("Year") }

/** One gallery view: which items, from which chats, in which order. */
data class GalleryQuery(
    val types: List<Int>,
    /** Only these chats; null for every chat. */
    val chats: Set<Long>? = null,
    val hidden: Set<Long> = emptySet(),
    /** Words to find in file names and captions. */
    val search: String = "",
    /** Chats whose name matches [search]: all their items count as found. */
    val searchChats: Set<Long> = emptySet(),
    val sort: Sort = Sort.NEWEST,
    /** Photos found by the words or things in them ("chat:message" keys), shown with the search. */
    val searchKeys: Set<String> = emptySet(),
    /** Each photo or video once, however many chats it was sent to. */
    val once: Boolean = false,
)

/** A WHERE clause and its arguments. */
data class Sql(val where: String, val args: Array<String>, val orderBy: String) {
    override fun equals(other: Any?) = other is Sql && where == other.where && args.contentEquals(other.args) && orderBy == other.orderBy
    override fun hashCode() = where.hashCode() * 31 + args.contentHashCode()
}

object GallerySql {
    /** Escapes % and _ for LIKE ... ESCAPE '\'. */
    fun likeArg(text: String): String {
        val sb = StringBuilder("%")
        for (ch in text.lowercase(Locale.ROOT)) {
            if (ch == '%' || ch == '_' || ch == '\\') sb.append('\\')
            sb.append(ch)
        }
        return sb.append('%').toString()
    }

    private fun idList(ids: Collection<Long>) = ids.joinToString(",")

    /** "(1, 2), (1, 5)" for "chat:message" keys (at most 3,000), or null when there are none. */
    fun keyValues(keys: Collection<String>): String? {
        val pairs = keys.asSequence().mapNotNull { k ->
            val c = k.substringBefore(':').toLongOrNull()
            val m = k.substringAfter(':', "").toLongOrNull()
            if (c == null || m == null) null else "($c, $m)"
        }.take(3_000).toList()
        return if (pairs.isEmpty()) null else pairs.joinToString(", ")
    }

    fun build(q: GalleryQuery): Sql {
        val parts = ArrayList<String>()
        val args = ArrayList<String>()
        parts += "type IN (${q.types.joinToString(",")})"
        q.chats?.let { parts += if (it.isEmpty()) "0" else "chat_id IN (${idList(it)})" }
        if (q.hidden.isNotEmpty()) parts += "chat_id NOT IN (${idList(q.hidden)})"
        val words = q.search.trim()
        if (words.isNotEmpty()) {
            val text = words.split(Regex("\\s+")).filter { it.isNotBlank() }.take(5).joinToString(" AND ") {
                args += likeArg(it)
                "text LIKE ? ESCAPE '\\'"
            }
            val extra = buildList {
                if (q.searchChats.isNotEmpty()) add("chat_id IN (${idList(q.searchChats)})")
                keyValues(q.searchKeys)?.let { add("(chat_id, msg_id) IN (VALUES $it)") }
            }
            parts += if (extra.isEmpty()) "($text)" else "(($text) OR ${extra.joinToString(" OR ")})"
        }
        if (q.sort == Sort.LONGEST) parts += "duration > 0"
        val order = when (q.sort) {
            Sort.NEWEST -> "date DESC, msg_id DESC"
            Sort.OLDEST -> "date ASC, msg_id ASC"
            Sort.LARGEST -> "size DESC, date DESC"
            Sort.LONGEST -> "duration DESC, date DESC"
        }
        return Sql(parts.joinToString(" AND "), args.toTypedArray(), order)
    }
}

/**
 * The rows of one view in plain arrays: a hundred thousand items take a few megabytes and load in a
 * moment. Only what a tile needs before Telegram's own message arrives is kept here.
 */
class RowSet(
    val chatIds: LongArray,
    val msgIds: LongArray,
    val dates: IntArray,
    val types: ByteArray,
    val sizes: LongArray,
    val durations: IntArray,
    val formats: Array<String>,
) {
    val size: Int get() = msgIds.size

    fun key(i: Int): String = "${chatIds[i]}:${msgIds[i]}"

    fun indexOf(key: String): Int {
        for (i in 0 until size) if (key(i) == key) return i
        return -1
    }

    companion object {
        val EMPTY = RowSet(LongArray(0), LongArray(0), IntArray(0), ByteArray(0), LongArray(0), IntArray(0), emptyArray())

        /** Builds a set from simple values (tests and previews). */
        fun of(rows: List<IndexRow>): RowSet = RowSet(
            LongArray(rows.size) { rows[it].chatId },
            LongArray(rows.size) { rows[it].msgId },
            IntArray(rows.size) { rows[it].date },
            ByteArray(rows.size) { rows[it].type.toByte() },
            LongArray(rows.size) { rows[it].size },
            IntArray(rows.size) { rows[it].duration },
            Array(rows.size) { rows[it].format },
        )
    }
}

/** One photo or video as the index keeps it. [text] is the file name and caption, for search. */
data class IndexRow(
    val chatId: Long,
    val msgId: Long,
    val date: Int,
    val type: Int,
    val size: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val duration: Int = 0,
    val format: String = "",
    val text: String = "",
    /** Telegram's id for the file itself ("" when unknown). */
    val uid: String = "",
) {
    val key get() = "$chatId:$msgId"
}

/** A date header in the grid: rows [firstRow, lastRow] sit under it, at grid position [entry]. */
data class Header(val label: String, val shortLabel: String, val firstRow: Int, val lastRow: Int, val entry: Int)

/**
 * The grid: entry i is a header when [rowAt] gives a negative value (-(header + 1)), else a row index.
 */
class GridLayout(private val entries: IntArray, val headers: List<Header>) {
    val size: Int get() = entries.size

    fun rowAt(entry: Int): Int = entries[entry]

    fun isHeader(entry: Int): Boolean = entries[entry] < 0

    fun headerAt(entry: Int): Header = headers[-entries[entry] - 1]

    /** The header a grid position falls under, for the fast-scroll bubble. */
    fun headerFor(entry: Int): Header? {
        if (headers.isEmpty()) return null
        var lo = 0
        var hi = headers.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (headers[mid].entry <= entry) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (found >= 0) headers[found] else headers.first()
    }

    /** Where a row sits in the grid. */
    fun entryOfRow(row: Int): Int {
        if (headers.isEmpty()) return row
        // Each header before the row shifts it by one.
        var lo = 0
        var hi = headers.size - 1
        var count = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (headers[mid].firstRow <= row) {
                count = mid + 1
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return row + count
    }

    companion object {
        val EMPTY = GridLayout(IntArray(0), emptyList())

        /** Puts the rows under date headers. Rows must already be in date order; null [group] means no headers. */
        fun build(rows: RowSet, group: Group?, zone: ZoneId, today: LocalDate, locale: Locale = Locale.getDefault()): GridLayout {
            if (group == null || rows.size == 0) return GridLayout(IntArray(rows.size) { it }, emptyList())
            val entries = IntArray(rows.size + countGroups(rows, group, zone))
            val headers = ArrayList<Header>()
            var e = 0
            var currentKey = Long.MIN_VALUE
            var start = Long.MAX_VALUE
            var end = Long.MIN_VALUE
            for (i in 0 until rows.size) {
                val t = rows.dates[i].toLong()
                if (t < start || t >= end) {
                    val date = Instant.ofEpochSecond(t).atZone(zone).toLocalDate()
                    val key = groupKey(date, group)
                    if (key != currentKey) {
                        if (headers.isNotEmpty()) {
                            val last = headers.last()
                            headers[headers.size - 1] = last.copy(lastRow = i - 1)
                        }
                        headers += Header(label(date, group, today, locale), shortLabel(date, locale), i, i, e)
                        entries[e++] = -headers.size
                        currentKey = key
                    }
                    val first = groupStart(date, group)
                    val next = groupNext(first, group)
                    start = first.atStartOfDay(zone).toEpochSecond()
                    end = next.atStartOfDay(zone).toEpochSecond()
                    // Rows in oldest-first order walk forwards; in newest-first order, backwards. Either way
                    // the bounds of the current group are what matter.
                }
                entries[e++] = i
            }
            if (headers.isNotEmpty()) headers[headers.size - 1] = headers.last().copy(lastRow = rows.size - 1)
            return GridLayout(if (e == entries.size) entries else entries.copyOf(e), headers)
        }

        private fun countGroups(rows: RowSet, group: Group, zone: ZoneId): Int {
            var n = 0
            var currentKey = Long.MIN_VALUE
            var start = Long.MAX_VALUE
            var end = Long.MIN_VALUE
            for (i in 0 until rows.size) {
                val t = rows.dates[i].toLong()
                if (t < start || t >= end) {
                    val date = Instant.ofEpochSecond(t).atZone(zone).toLocalDate()
                    val key = groupKey(date, group)
                    if (key != currentKey) {
                        n++
                        currentKey = key
                    }
                    val first = groupStart(date, group)
                    start = first.atStartOfDay(zone).toEpochSecond()
                    end = groupNext(first, group).atStartOfDay(zone).toEpochSecond()
                }
            }
            return n
        }

        private fun groupKey(d: LocalDate, g: Group): Long = when (g) {
            Group.DAY -> d.toEpochDay()
            Group.MONTH -> d.year * 12L + d.monthValue
            Group.YEAR -> d.year.toLong()
        }

        private fun groupStart(d: LocalDate, g: Group): LocalDate = when (g) {
            Group.DAY -> d
            Group.MONTH -> d.withDayOfMonth(1)
            Group.YEAR -> d.withDayOfYear(1)
        }

        private fun groupNext(first: LocalDate, g: Group): LocalDate = when (g) {
            Group.DAY -> first.plusDays(1)
            Group.MONTH -> first.plusMonths(1)
            Group.YEAR -> first.plusYears(1)
        }

        fun label(d: LocalDate, g: Group, today: LocalDate, locale: Locale): String = when (g) {
            Group.DAY -> when {
                d == today -> "Today"
                d == today.minusDays(1) -> "Yesterday"
                d.isAfter(today.minusDays(7)) && !d.isAfter(today) -> d.format(DateTimeFormatter.ofPattern("EEEE, d MMM", locale))
                d.year == today.year -> d.format(DateTimeFormatter.ofPattern("EEE, d MMM", locale))
                else -> d.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))
            }
            Group.MONTH -> if (d.year == today.year) {
                d.month.getDisplayName(TextStyle.FULL, locale)
            } else {
                d.month.getDisplayName(TextStyle.FULL, locale) + " " + d.year
            }
            Group.YEAR -> d.year.toString()
        }

        fun shortLabel(d: LocalDate, locale: Locale): String = d.format(DateTimeFormatter.ofPattern("MMM yyyy", locale))
    }
}

/** Plain words for counts and times. */
object GalleryWords {
    fun count(n: Int, one: String, many: String): String = "%,d %s".format(Locale.US, n, if (n == 1) one else many)

    fun albumCounts(photos: Int, videos: Int): String = when {
        photos > 0 && videos > 0 -> count(photos, "photo", "photos") + " · " + count(videos, "video", "videos")
        videos > 0 -> count(videos, "video", "videos")
        else -> count(photos, "photo", "photos")
    }

    /** A chooser line for one kind: "12 songs", "Counting…", "Not counted" or "No songs". */
    fun kindLine(n: Int, one: String, many: String, known: Boolean, archived: Boolean, failed: Boolean = false): String {
        val text = when {
            n > 0 -> count(n, one, many)
            failed -> "Not counted"
            !known -> "Counting…"
            else -> "No $many"
        }
        return if (archived) "Archived · $text" else text
    }

    /** The chooser's line under a chat: its counts, "Counting…", "Not counted" or "No photos or videos". */
    fun pickLine(photos: Int, videos: Int, known: Boolean, archived: Boolean, failed: Boolean = false): String {
        val counts = when {
            photos + videos > 0 -> albumCounts(photos, videos)
            failed -> "Not counted"
            !known -> "Counting…"
            else -> "No photos or videos"
        }
        return if (archived) "Archived · $counts" else counts
    }

    fun yearsAgo(then: LocalDate, today: LocalDate): String {
        val years = today.year - then.year
        return when {
            years <= 0 -> "This year"
            years == 1 -> "1 year ago"
            else -> "$years years ago"
        }
    }

    /** "Telegram asks to wait 30 seconds" → 30. Null when the error is not about waiting. */
    fun floodWaitSeconds(message: String): Int? {
        val m = message.uppercase(Locale.ROOT)
        return Regex("(?:FLOOD_WAIT_|RETRY AFTER )(\\d+)").find(m)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** The grid position for a finger at [fraction] (0 at the top, 1 at the bottom) of the fast scroller. */
    fun scrollTarget(fraction: Float, entries: Int): Int {
        if (entries <= 0) return 0
        return (fraction.coerceIn(0f, 1f) * (entries - 1)).toInt()
    }
}

/** What to do with the index when someone signs in. */
enum class OwnerAction { KEEP, CLAIM, CLEAR }

object IndexOwner {
    /**
     * [owner] is the account the index was built for (0 when unknown), [me] who signed in, [rows] how
     * many rows it holds. Another account's index, or rows nobody claimed, are emptied first.
     */
    fun action(owner: Long, me: Long, rows: Int): OwnerAction = when {
        owner == me -> OwnerAction.KEEP
        owner == 0L && rows == 0 -> OwnerAction.CLAIM
        else -> OwnerAction.CLEAR
    }

    /** The index may be shown and extended only for the account it belongs to. */
    fun mayUse(owner: Long, me: Long?): Boolean = me != null && owner != 0L && owner == me
}
