package com.cvlvky.cloudroll.saved

import com.cvlvky.cloudroll.util.Fmt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Plain logic of the Saved tab and of link downloads, free of Android and Telegram classes so it is
 * tested on the JVM: what category a file is, hashtags, folder names, split files, Telegram links,
 * duplicates and sorting.
 */

/** What kind of thing a saved message holds. */
enum class Category(val label: String) {
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    DOCUMENTS("Documents"),
    MUSIC("Music"),
    VOICE("Voice"),
    ARCHIVES("Archives"),
    APPS("Apps"),
    LINKS("Links"),
    OTHER("Other"),
    ;

    companion object {
        private val DOC_EXTS = setOf(
            "pdf", "doc", "docx", "xls", "xlsx", "csv", "ppt", "pptx", "txt", "rtf", "odt", "ods", "odp",
            "md", "epub", "mobi", "pages", "numbers", "key", "dwg", "dxf", "json", "xml", "html", "htm",
        )
        private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")
        private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "jxl", "svg", "dng", "tif", "tiff")
        private val VIDEO_EXTS = setOf("mp4", "mkv", "mov", "webm", "avi", "m4v", "3gp", "wmv", "flv", "ts", "mts")
        private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "alac")

        /**
         * The category of a file. [kind] is the Telegram kind name: "photo", "video", "gif", "audio",
         * "voice", "file" or "link".
         */
        fun of(kind: String, mime: String, fileName: String): Category {
            val m = mime.lowercase(Locale.ROOT)
            val ext = SplitFiles.innerExt(fileName)
            return when (kind) {
                "photo" -> PHOTOS
                "video", "gif" -> VIDEOS
                "audio" -> MUSIC
                "voice" -> VOICE
                "link" -> LINKS
                // The file's extension decides first (an .epub is a book though its type says zip), then its type.
                else -> when {
                    ext == "apk" || ext == "apks" || ext == "xapk" -> APPS
                    ext in ARCHIVE_EXTS -> ARCHIVES
                    ext in IMAGE_EXTS -> PHOTOS
                    ext in VIDEO_EXTS -> VIDEOS
                    ext in AUDIO_EXTS -> MUSIC
                    ext in DOC_EXTS -> DOCUMENTS
                    m == "application/vnd.android.package-archive" -> APPS
                    m.startsWith("image/") -> PHOTOS
                    m.startsWith("video/") -> VIDEOS
                    m.startsWith("audio/") -> MUSIC
                    m.startsWith("text/") || m.contains("pdf") || m.contains("document") || m.contains("epub") ||
                        m.contains("sheet") || m.contains("presentation") || m.contains("msword") -> DOCUMENTS
                    m.contains("zip") || m.contains("rar") || m.contains("7z") || m.contains("compressed") -> ARCHIVES
                    else -> OTHER
                }
            }
        }
    }
}

object Tags {
    // Letters, marks (the vowel signs of Indian scripts), digits and _, as Telegram reads tags.
    private val HASHTAG = Regex("(?<![\\p{L}\\p{M}\\p{N}_])#([\\p{L}\\p{M}\\p{N}_]{2,64})")

    /** Hashtags in a caption, in order, without repeats (case kept from the first time). */
    fun of(text: String): List<String> {
        val seen = HashSet<String>()
        return HASHTAG.findAll(text).map { it.groupValues[1] }.filter { seen.add(it.lowercase(Locale.ROOT)) }.toList()
    }
}

object Folders {
    const val MAX_NAME = 40
    const val TRASH = -1L

    /** A cleaned folder name, or null with the reason it can't be used. */
    fun check(name: String, existing: Collection<String>): Pair<String?, String?> {
        val n = name.trim().replace(Regex("\\s+"), " ")
        return when {
            n.isEmpty() -> null to "Give the folder a name"
            n.length > MAX_NAME -> null to "Keep it under $MAX_NAME letters"
            n.equals("Trash", ignoreCase = true) || n.equals("Unsorted", ignoreCase = true) -> null to "That name is used by CloudRoll"
            existing.any { it.equals(n, ignoreCase = true) } -> null to "You already have a folder with this name"
            else -> n to null
        }
    }
}

/** Big files on Telegram are often split into numbered parts: Film.mkv.001, Film.mkv.002 … */
object SplitFiles {
    private val PART = Regex("^(.+)\\.(\\d{3})$")

    /** The extension that matters: "mkv" for "Film.mkv.001", "pdf" for "notes.pdf". */
    fun innerExt(fileName: String): String {
        val name = PART.matchEntire(fileName)?.groupValues?.get(1) ?: fileName
        val dot = name.lastIndexOf('.')
        return if (dot < 0 || dot == name.length - 1) "" else name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    /** ("Film.mkv", 1) for "Film.mkv.001"; null for a normal file. */
    fun partOf(fileName: String): Pair<String, Int>? {
        val m = PART.matchEntire(fileName) ?: return null
        val index = m.groupValues[2].toIntOrNull() ?: return null
        return m.groupValues[1] to index
    }

    /**
     * Groups names into complete sets: every part from 001 (or 000) up, none missing, at least two.
     * Returns joined name to the indexes of [names] in part order. Names not in a complete set are left out.
     */
    fun groups(names: List<String>): Map<String, List<Int>> {
        val byBase = LinkedHashMap<String, MutableList<Pair<Int, Int>>>()
        names.forEachIndexed { i, n ->
            val p = partOf(n) ?: return@forEachIndexed
            byBase.getOrPut(p.first) { ArrayList() } += p.second to i
        }
        val out = LinkedHashMap<String, List<Int>>()
        for ((base, parts) in byBase) {
            val sorted = parts.distinctBy { it.first }.sortedBy { it.first }
            if (sorted.size < 2) continue
            val first = sorted.first().first
            if (first > 1) continue
            val contiguous = sorted.withIndex().all { (k, p) -> p.first == first + k }
            if (contiguous) out[base] = sorted.map { it.second }
        }
        return out
    }
}

/** A Telegram message link: a public username or a private channel number, and the message number. */
data class TgLink(val username: String?, val channel: Long?, val message: Long, val thread: Long? = null) {
    /** Same chat as another link (for a range). */
    fun sameChat(o: TgLink) = username?.lowercase() == o.username?.lowercase() && channel == o.channel

    fun url(): String = when {
        username != null -> "https://t.me/$username/$message"
        else -> "https://t.me/c/$channel/$message"
    }

    companion object {
        private val PRIVATE = Regex("^(?:https?://)?(?:t|telegram)\\.me/c/(\\d+)/(?:(\\d+)/)?(\\d+)/?(?:\\?.*)?$", RegexOption.IGNORE_CASE)
        private val PUBLIC = Regex("^(?:https?://)?(?:t|telegram)\\.me/([A-Za-z][A-Za-z0-9_]{3,31})/(?:(\\d+)/)?(\\d+)/?(?:\\?.*)?$", RegexOption.IGNORE_CASE)

        fun parse(text: String): TgLink? {
            val t = text.trim()
            PRIVATE.matchEntire(t)?.let { m ->
                return TgLink(null, m.groupValues[1].toLong(), m.groupValues[3].toLong(), m.groupValues[2].toLongOrNull())
            }
            PUBLIC.matchEntire(t)?.let { m ->
                val name = m.groupValues[1]
                if (name.lowercase() in setOf("joinchat", "addstickers", "addemoji", "share", "proxy", "socks", "c", "s", "iv")) return null
                return TgLink(name, null, m.groupValues[3].toLong(), m.groupValues[2].toLongOrNull())
            }
            return null
        }

        /** Every link found in pasted text, in order, without repeats. */
        fun all(text: String): List<TgLink> =
            text.split(Regex("[\\s,;]+")).mapNotNull { parse(it) }.distinct()

        /** Message numbers from one link to another (either order), at most [max]. */
        fun range(a: TgLink, b: TgLink, max: Int = 500): List<Long> {
            require(a.sameChat(b)) { "Both links must be from the same chat" }
            val lo = minOf(a.message, b.message)
            val hi = maxOf(a.message, b.message)
            return (lo..minOf(hi, lo + max - 1)).toList()
        }

        /** TDLib's id for a server message number. */
        fun tdlibId(serverId: Long): Long = serverId shl 20
    }
}

/** A saved item as the Saved tab lists it. */
data class SavedItem(
    val msgId: Long,
    val date: Int,
    val kind: String,
    val category: Category,
    val mime: String,
    val name: String,
    val size: Long,
    val duration: Int = 0,
    /** Where it was forwarded from ("" for your own). */
    val origin: String = "",
    val originId: Long = 0,
    /** Caption or message text, for search and as a title when there is no file name. */
    val text: String = "",
    val url: String = "",
) {
    /** What the list shows as the title. */
    val title: String
        get() = name.ifBlank { text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(80) ?: url.ifBlank { category.label } }
}

enum class SavedSort(val label: String) { NEWEST("Newest first"), OLDEST("Oldest first"), NAME("Name"), SIZE("Largest first"), TYPE("Type") }

object SavedOrder {
    fun sort(items: List<SavedItem>, by: SavedSort): List<SavedItem> = when (by) {
        SavedSort.NEWEST -> items.sortedWith(compareByDescending<SavedItem> { it.date }.thenByDescending { it.msgId })
        SavedSort.OLDEST -> items.sortedWith(compareBy<SavedItem> { it.date }.thenBy { it.msgId })
        SavedSort.NAME -> items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        SavedSort.SIZE -> items.sortedWith(compareByDescending<SavedItem> { it.size }.thenByDescending { it.date })
        SavedSort.TYPE -> items.sortedWith(compareBy<SavedItem> { it.category.ordinal }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    }

    /** Copies of the same file: same name and size, saved more than once. The newest copy is kept first. */
    fun duplicates(items: List<SavedItem>): List<List<SavedItem>> =
        items.filter { it.name.isNotBlank() && it.size > 0 }
            .groupBy { it.name.lowercase(Locale.ROOT) to it.size }
            .values
            .filter { it.size > 1 }
            .map { g -> g.sortedByDescending { it.date } }
            .sortedByDescending { g -> g.first().size }

    /**
     * Which copy of a duplicate set to keep: one you put in a folder first, then the newest.
     * [placed] is message id to folder ([Folders.TRASH] for the trash).
     */
    fun keepOne(group: List<SavedItem>, placed: Map<Long, Long>): SavedItem =
        group.firstOrNull { placed[it.msgId].let { f -> f != null && f != Folders.TRASH } } ?: group.first()

    /** All but the copy to keep, from every set: what "Keep one of each" moves to the trash. */
    fun extraCopies(groups: List<List<SavedItem>>, placed: Map<Long, Long>): List<Long> =
        groups.flatMap { g ->
            val keep = keepOne(g, placed)
            g.filter { it.msgId != keep.msgId }.map { it.msgId }
        }

    /** Matches all words against the title, file name, caption, origin and link. */
    fun search(items: List<SavedItem>, query: String): List<SavedItem> {
        val words = query.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return items
        return items.filter { i ->
            val hay = (i.name + " " + i.text + " " + i.origin + " " + i.url).lowercase(Locale.ROOT)
            words.all { hay.contains(it) }
        }
    }
}

/** One of your folders, with how many files and bytes are in it. */
data class Folder(val id: Long, val name: String, val count: Int, val size: Long)

/** Everything the Saved tab shows, read at once from the phone. */
data class SavedData(
    val items: List<SavedItem> = emptyList(),
    /** Message id to folder id ([Folders.TRASH] for the trash). */
    val placed: Map<Long, Long> = emptyMap(),
    val folders: List<Folder> = emptyList(),
    val tags: Map<Long, List<String>> = emptyMap(),
)

/** A place in the Saved tab: a folder, Unsorted, the trash, a "saved from" source or a hashtag. */
data class SavedPlace(val kind: Kind, val id: Long = 0, val tag: String = "", val title: String = "") {
    enum class Kind { ALL, FOLDER, UNSORTED, TRASH, ORIGIN, TAG, DUPLICATES, CATEGORY }

    /** One line, to keep the open place across screen rotation. */
    fun encode(): String = listOf(kind.name, id.toString(), tag, title).joinToString("\u0001")

    companion object {
        fun decode(s: String?): SavedPlace? {
            if (s.isNullOrEmpty()) return null
            val p = s.split('\u0001')
            if (p.size != 4) return null
            val kind = Kind.entries.firstOrNull { it.name == p[0] } ?: return null
            return SavedPlace(kind, p[1].toLongOrNull() ?: 0L, p[2], p[3])
        }

        fun category(c: Category) = SavedPlace(Kind.CATEGORY, c.ordinal.toLong(), title = c.label)
    }
}

/** How much of one kind is saved. */
data class CategoryTotal(val category: Category, val count: Int, val size: Long)

data class OriginCount(val name: String, val id: Long, val count: Int)

object SavedViews {
    /** Items of a place; the trash only shows in [SavedPlace.Kind.TRASH]. */
    fun of(d: SavedData, p: SavedPlace): List<SavedItem> {
        val notTrash = d.items.filter { d.placed[it.msgId] != Folders.TRASH }
        return when (p.kind) {
            SavedPlace.Kind.ALL -> notTrash
            SavedPlace.Kind.FOLDER -> d.items.filter { d.placed[it.msgId] == p.id }
            SavedPlace.Kind.UNSORTED -> d.items.filter { it.msgId !in d.placed }
            SavedPlace.Kind.TRASH -> d.items.filter { d.placed[it.msgId] == Folders.TRASH }
            SavedPlace.Kind.ORIGIN -> notTrash.filter { originKey(it) == originKey(p.id, p.title) }
            SavedPlace.Kind.TAG -> notTrash.filter { i -> d.tags[i.msgId].orEmpty().any { it.equals(p.tag, ignoreCase = true) } }
            SavedPlace.Kind.DUPLICATES -> SavedOrder.duplicates(notTrash).flatten()
            SavedPlace.Kind.CATEGORY -> notTrash.filter { it.category.ordinal.toLong() == p.id }
        }
    }

    /** Files outside the trash, by kind, biggest first. */
    fun totals(d: SavedData): List<CategoryTotal> =
        d.items.filter { d.placed[it.msgId] != Folders.TRASH }
            .groupBy { it.category }
            .map { (c, list) -> CategoryTotal(c, list.size, list.sumOf { it.size }) }
            .sortedWith(compareByDescending<CategoryTotal> { it.size }.thenByDescending { it.count })

    /** How many files are in the trash and in Unsorted. */
    fun trashCount(d: SavedData): Int {
        val ids = d.items.mapTo(HashSet()) { it.msgId }
        return d.placed.count { (id, f) -> f == Folders.TRASH && id in ids }
    }

    fun unsorted(d: SavedData): List<SavedItem> = d.items.filter { it.msgId !in d.placed }

    /** Bytes that copies take beyond the first of each. */
    fun duplicateWaste(groups: List<List<SavedItem>>): Long = groups.sumOf { g -> g.drop(1).sumOf { it.size } }

    private fun originKey(i: SavedItem) = originKey(i.originId, i.origin)

    private fun originKey(id: Long, name: String) = if (id != 0L) "id:$id" else "name:${name.lowercase(Locale.ROOT)}"

    fun categoryCounts(items: List<SavedItem>): Map<Category, Int> = items.groupingBy { it.category }.eachCount()

    /** Where files were forwarded from, most first. */
    fun origins(items: List<SavedItem>, max: Int = 30): List<OriginCount> =
        items.filter { it.origin.isNotBlank() }
            .groupBy { originKey(it) }
            .map { (_, list) -> OriginCount(list.first().origin, list.first().originId, list.size) }
            .sortedWith(compareByDescending<OriginCount> { it.count }.thenBy { it.name.lowercase(Locale.ROOT) })
            .take(max)

    /** Hashtags with how many files carry them, most first. */
    fun tags(d: SavedData, max: Int = 40): List<Pair<String, Int>> {
        val inTrash = d.placed.filterValues { it == Folders.TRASH }.keys
        val counts = LinkedHashMap<String, Pair<String, Int>>()
        for ((id, list) in d.tags) {
            if (id in inTrash) continue
            for (t in list) {
                val k = t.lowercase(Locale.ROOT)
                val prev = counts[k]
                counts[k] = (prev?.first ?: t) to ((prev?.second ?: 0) + 1)
            }
        }
        return counts.values.sortedByDescending { it.second }.take(max)
    }

    fun size(items: List<SavedItem>): Long = items.sumOf { it.size }

    /** Of [ids], only those in the trash: the only files that may be deleted for good. */
    fun onlyTrash(ids: Collection<Long>, placed: Map<Long, Long>): List<Long> = ids.filter { placed[it] == Folders.TRASH }

    /** Where a move starts from: the one place all [ids] share (null = Unsorted), or [MIXED]. */
    fun commonPlace(ids: Collection<Long>, placed: Map<Long, Long>): Long? {
        val places = ids.map { placed[it] }.toSet()
        return if (places.size == 1) places.first() else MIXED
    }

    const val MIXED = Long.MIN_VALUE

    /** A link as the phone can open it: "example.com/x" becomes "https://example.com/x". */
    fun openable(url: String): String {
        val u = url.trim()
        return if (u.contains("://") || u.startsWith("mailto:") || u.startsWith("tel:")) u else "https://$u"
    }
}

/** Words for the Saved tab's lists. */
object SavedWords {
    fun count(n: Int, one: String, many: String): String = String.format(Locale.US, "%,d %s", n, if (n == 1) one else many)

    /** "Today", "Yesterday", "3 Dec" this year, "16 Nov 2025" before. */
    fun date(unixSeconds: Int, zone: ZoneId, today: LocalDate, locale: Locale = Locale.getDefault()): String {
        val d = Instant.ofEpochSecond(unixSeconds.toLong()).atZone(zone).toLocalDate()
        return when {
            d == today -> "Today"
            d == today.minusDays(1) -> "Yesterday"
            d.year == today.year -> d.format(DateTimeFormatter.ofPattern("d MMM", locale))
            else -> d.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))
        }
    }

    /** What the file is, in a word or two: "PDF", "MKV · 1:52:10", "Photo", "Voice · 0:42". */
    fun kind(i: SavedItem): String {
        val ext = SplitFiles.innerExt(i.name).uppercase(Locale.ROOT)
        val base = when {
            i.kind == "photo" -> "Photo"
            i.kind == "video" -> "Video"
            i.kind == "gif" -> "GIF"
            i.kind == "voice" -> "Voice"
            i.kind == "link" -> runCatching { java.net.URI(i.url).host?.removePrefix("www.") }.getOrNull().orEmpty().ifBlank { "Link" }
            ext.isNotEmpty() -> if (SplitFiles.partOf(i.name) != null) "$ext part" else ext
            i.kind == "audio" -> "Song"
            else -> "File"
        }
        return if (i.duration > 0) "$base · ${Fmt.duration(i.duration)}" else base
    }

    /** The grey line under a file: kind, size, date and where it came from. */
    fun line(i: SavedItem, zone: ZoneId, today: LocalDate, locale: Locale = Locale.getDefault()): String =
        listOfNotNull(
            kind(i),
            i.size.takeIf { it > 0 }?.let { Fmt.size(it) },
            date(i.date, zone, today, locale),
            i.origin.takeIf { it.isNotBlank() }?.let { "from $it" },
        ).joinToString(" · ")
}