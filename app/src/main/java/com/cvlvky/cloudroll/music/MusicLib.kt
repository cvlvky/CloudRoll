package com.cvlvky.cloudroll.music

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.ConnectivityManager
import android.util.Log
import com.cvlvky.cloudroll.tg.Tg
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.MessageAudio
import dev.g000sha256.tdl.dto.SearchMessagesFilterAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/** A song from your chats, as the music library keeps it. */
data class Song(
    val chatId: Long,
    val msgId: Long,
    val date: Int,
    val title: String,
    val artist: String,
    val duration: Int,
    /** Telegram's group id for songs posted together (0 for songs posted alone). */
    val group: Long = 0,
    /** The first line of the caption. */
    val caption: String = "",
    /** The album from the file's own tags ("" when unknown or not read yet). */
    val album: String = "",
    /** The gain the file asks for, in dB (0 when it asks for none or its tags haven't been read). */
    val gainDb: Float = 0f,
) {
    val key: String get() = "$chatId:$msgId"
}

/** An artist or an album: its name, how many songs, and a song to take the picture from. */
data class SongGroupRow(val name: String, val count: Int, val cover: Song)

/**
 * The music library: every song in your chats, kept on the phone so Music can show Artists and
 * Albums. Telegram tells each song's artist; the album comes from the song file's own tags (read
 * from its first bytes on Wi-Fi), or else from songs posted together. It can be rebuilt any time.
 */
object MusicLib {
    private const val TAG = "MusicLib"
    private const val PREFIX = 128L * 1024

    /** Songs read for album names each time Albums is opened (about 0.1 to 0.5 MB each). */
    private const val PER_VISIT = 300

    data class Status(val syncing: Boolean = false, val songs: Int = 0, val readingTags: Boolean = false, val tagsLeft: Int = 0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var helper: SQLiteOpenHelper
    private var syncJob: Job? = null
    private var tagJob: Job? = null

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    /** Changes whenever songs or albums change. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    val ready: Boolean get() = ::helper.isInitialized

    fun init(context: Context) {
        if (::helper.isInitialized) return
        open(context)
    }

    /** Tests only. */
    fun reopen(context: Context) {
        if (::helper.isInitialized) runCatching { helper.close() }
        open(context)
    }

    private fun open(context: Context) {
        helper = object : SQLiteOpenHelper(context.applicationContext, "music.db", null, 2) {
            override fun onConfigure(db: SQLiteDatabase) {
                runCatching { db.enableWriteAheadLogging() }
            }

            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE songs (chat_id INTEGER NOT NULL, msg_id INTEGER NOT NULL, date INTEGER NOT NULL, " +
                        "title TEXT NOT NULL DEFAULT '', artist TEXT NOT NULL DEFAULT '', duration INTEGER NOT NULL DEFAULT 0, " +
                        "grp INTEGER NOT NULL DEFAULT 0, caption TEXT NOT NULL DEFAULT '', album TEXT NOT NULL DEFAULT '', " +
                        "gain REAL NOT NULL DEFAULT 0, tags INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (chat_id, msg_id)) WITHOUT ROWID",
                )
                db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)")
            }

            // Only a copy of what Telegram has: rebuilt on any other version.
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
                db.execSQL("DROP TABLE IF EXISTS songs")
                db.execSQL("DROP TABLE IF EXISTS meta")
                onCreate(db)
            }
        }
    }

    private val db: SQLiteDatabase get() = helper.writableDatabase

    // ---- Writing ----

    /** Adds or refreshes songs (keeping album tags already read). Returns how many were new. */
    fun put(songs: List<Song>): Int {
        if (songs.isEmpty()) return 0
        var added = 0
        val d = db
        d.beginTransaction()
        try {
            for (s in songs) {
                val v = ContentValues().apply {
                    put("date", s.date)
                    put("title", s.title)
                    put("artist", s.artist)
                    put("duration", s.duration)
                    put("grp", s.group)
                    put("caption", s.caption)
                }
                val n = d.update("songs", v, "chat_id = ${s.chatId} AND msg_id = ${s.msgId}", null)
                if (n == 0) {
                    v.put("chat_id", s.chatId)
                    v.put("msg_id", s.msgId)
                    v.put("album", s.album)
                    d.insert("songs", null, v)
                    added++
                }
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
        if (added > 0) _version.value++
        return added
    }

    fun setAlbum(chatId: Long, msgId: Long, album: String, state: Int, gainDb: Float = 0f) {
        db.execSQL(
            "UPDATE songs SET album = ?, gain = ?, tags = $state WHERE chat_id = $chatId AND msg_id = $msgId",
            arrayOf<Any>(album, gainDb),
        )
    }

    /** The gain the song's own file asks for, in dB (0 when it asks for none). */
    fun gainOf(key: String): Float {
        if (!ready) return 0f
        val chat = key.substringBefore(':').toLongOrNull() ?: return 0f
        val msg = key.substringAfter(':', "").toLongOrNull() ?: return 0f
        return db.rawQuery("SELECT gain FROM songs WHERE chat_id = ? AND msg_id = ?", arrayOf(chat.toString(), msg.toString())).use { c ->
            if (c.moveToFirst()) c.getFloat(0) else 0f
        }
    }

    fun remove(chatId: Long, msgIds: LongArray) {
        if (msgIds.isEmpty() || !ready) return
        db.execSQL("DELETE FROM songs WHERE chat_id = $chatId AND msg_id IN (${msgIds.joinToString(",")})")
        _version.value++
    }

    fun clear() {
        if (!ready) return
        syncJob?.cancel()
        tagJob?.cancel()
        runCatching {
            db.execSQL("DELETE FROM songs")
            db.execSQL("DELETE FROM meta")
        }
        _status.value = Status()
        _version.value++
    }

    private fun meta(key: String): String? = db.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun setMeta(key: String, value: String) {
        db.execSQL("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)", arrayOf<Any>(key, value))
    }

    // ---- Reading ----

    fun count(): Int = if (!ready) 0 else db.rawQuery("SELECT COUNT(*) FROM songs", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Songs in [chats] (all when empty), leaving out [hidden] chats, newest first. */
    fun songs(chats: Set<Long>, hidden: Set<Long>): List<Song> {
        if (!ready) return emptyList()
        val where = buildList {
            if (chats.isNotEmpty()) add("chat_id IN (${chats.joinToString(",")})")
            if (hidden.isNotEmpty()) add("chat_id NOT IN (${hidden.joinToString(",")})")
        }.joinToString(" AND ").let { if (it.isEmpty()) "" else "WHERE $it" }
        val out = ArrayList<Song>()
        db.rawQuery("SELECT chat_id, msg_id, date, title, artist, duration, grp, caption, album, gain FROM songs $where ORDER BY date DESC, msg_id DESC", null).use { c ->
            while (c.moveToNext()) {
                out += Song(c.getLong(0), c.getLong(1), c.getInt(2), c.getString(3), c.getString(4), c.getInt(5), c.getLong(6), c.getString(7), c.getString(8), c.getFloat(9))
            }
        }
        return out
    }

    /** "AND chat_id …" for the chats Music shows (all when [chats] is empty), without hidden ones. */
    private fun scopeSql(chats: Set<Long>, hidden: Set<Long>): String = buildString {
        if (chats.isNotEmpty()) append(" AND chat_id IN (${chats.joinToString(",")})")
        if (hidden.isNotEmpty()) append(" AND chat_id NOT IN (${hidden.joinToString(",")})")
    }

    /** Songs in scope whose album tags haven't been read, newest first, as (chat, message). */
    private fun untagged(limit: Int, chats: Set<Long>, hidden: Set<Long>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        db.rawQuery("SELECT chat_id, msg_id FROM songs WHERE tags = 0${scopeSql(chats, hidden)} ORDER BY date DESC LIMIT $limit", null).use { c ->
            while (c.moveToNext()) out += c.getLong(0) to c.getLong(1)
        }
        return out
    }

    private fun untaggedCount(chats: Set<Long>, hidden: Set<Long>): Int =
        db.rawQuery("SELECT COUNT(*) FROM songs WHERE tags = 0${scopeSql(chats, hidden)}", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    // ---- Grouping (pure, tested) ----

    private val splitter = Regex("\\s*(?:,|&|/|;|\\+|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\bx\\b|\\bwith\\b)\\s*", RegexOption.IGNORE_CASE)
    private val spaces = Regex("\\s+")

    /** The artists named in a performer field: "A, B & C feat. D" is four artists. */
    fun artistsOf(performer: String): List<String> =
        performer.split(splitter)
            .map { it.trim().trim('-', '–', '.', '(', ')').replace(spaces, " ") }
            .filter { it.length >= 2 && !it.equals("unknown", true) && !it.equals("unknown artist", true) && !it.equals("<unknown>", true) }
            .distinctBy { it.lowercase(Locale.ROOT) }

    /** Artists, with most songs first; one spelling per artist (the most common one). */
    fun artists(songs: List<Song>): List<SongGroupRow> {
        val byKey = LinkedHashMap<String, MutableList<Pair<String, Song>>>()
        for (s in songs) for (a in artistsOf(s.artist)) byKey.getOrPut(a.lowercase(Locale.ROOT)) { ArrayList() } += a to s
        return byKey.values.map { list ->
            val name = list.groupingBy { it.first }.eachCount().maxByOrNull { it.value }!!.key
            SongGroupRow(name, list.size, list.first().second)
        }.sortedWith(compareByDescending<SongGroupRow> { it.count }.thenBy { it.name.lowercase(Locale.ROOT) })
    }

    fun songsOfArtist(songs: List<Song>, name: String): List<Song> {
        val key = name.lowercase(Locale.ROOT)
        return songs.filter { s -> artistsOf(s.artist).any { it.lowercase(Locale.ROOT) == key } }
    }

    /** What album a song belongs to: its album tag, or the group of songs posted with it. */
    fun albumKey(s: Song): String? = when {
        s.album.isNotBlank() -> "a:" + s.album.trim().lowercase(Locale.ROOT).replace(spaces, " ")
        s.group != 0L -> "g:${s.chatId}:${s.group}"
        else -> null
    }

    /**
     * Albums of at least two songs, newest first, each with its songs in the order they were posted.
     * Songs posted together take their name from the caption, else from what their titles share,
     * else [fallback] (for example the chat and date). Names are made unique with " (2)".
     */
    fun albumGroups(songs: List<Song>, fallback: (Song) -> String): List<Pair<SongGroupRow, List<Song>>> {
        val groups = LinkedHashMap<String, MutableList<Song>>()
        for (s in songs) albumKey(s)?.let { groups.getOrPut(it) { ArrayList() } += s }
        val used = HashMap<String, Int>()
        return groups.filterValues { it.size >= 2 }.map { (key, list) ->
            val base = if (key.startsWith("a:")) {
                list.groupingBy { it.album.trim() }.eachCount().maxByOrNull { it.value }!!.key
            } else {
                groupName(list) ?: fallback(list.first())
            }
            val n = (used[base.lowercase(Locale.ROOT)] ?: 0) + 1
            used[base.lowercase(Locale.ROOT)] = n
            val name = if (n == 1) base else "$base ($n)"
            SongGroupRow(name, list.size, list.first()) to list.sortedWith(compareBy({ it.date }, { it.msgId }))
        }
    }

    fun albums(songs: List<Song>, fallback: (Song) -> String): List<SongGroupRow> = albumGroups(songs, fallback).map { it.first }

    /** The songs of the album shown as [name] (as [albums] names it), in the order they were posted. */
    fun songsOfAlbum(songs: List<Song>, name: String, fallback: (Song) -> String): List<Song> =
        albumGroups(songs, fallback).firstOrNull { it.first.name == name }?.second.orEmpty()

    /** A name for songs posted together: the caption, or the words their titles start with. */
    fun groupName(list: List<Song>): String? {
        list.firstNotNullOfOrNull { it.caption.trim().takeIf { c -> c.length in 2..80 } }?.let { return it }
        val titles = list.map { it.title.trim() }.filter { it.isNotEmpty() }
        if (titles.size < 2) return null
        var prefix = titles.first()
        for (t in titles.drop(1)) {
            var i = 0
            while (i < prefix.length && i < t.length && prefix[i].lowercaseChar() == t[i].lowercaseChar()) i++
            prefix = prefix.substring(0, i)
        }
        // Not a half word or a track number: "Movie Songs - 0" is "Movie Songs".
        val clean = prefix.trimEnd { it.isDigit() || it.isWhitespace() || it in "-–(:[|._#" }
        return clean.takeIf { it.length >= 3 }
    }

    // ---- Keeping it up to date ----

    /** Reads the songs in your chats from Telegram (in the background), at most every six hours. */
    fun refresh(force: Boolean = false) {
        if (!ready || syncJob?.isActive == true) return
        val last = runCatching { meta("synced")?.toLongOrNull() }.getOrNull() ?: 0L
        if (!force && System.currentTimeMillis() - last < 6 * 3600_000L && count() > 0) return
        syncJob = scope.launch {
            _status.update { it.copy(syncing = true, songs = count()) }
            try {
                sync()
                setMeta("synced", System.currentTimeMillis().toString())
            } catch (e: Exception) {
                Log.w(TAG, "Music library sync failed", e)
            } finally {
                _status.update { it.copy(syncing = false, songs = count()) }
                _version.value++
            }
        }
    }

    private suspend fun sync() {
        val c = Tg.client ?: return
        // Once the whole library has been read, a refresh stops at songs it already has.
        val complete = meta("complete") == "1"
        var offset = ""
        var pages = 0
        while (currentCoroutineContext().isActive && pages < 400) {
            val r = c.searchMessages(
                chatList = null,
                query = "",
                offset = offset,
                limit = 100,
                filter = SearchMessagesFilterAudio(),
                chatTypeFilter = null,
                minDate = 0,
                maxDate = 0,
            )
            val found = (r as? TdlResult.Success)?.result ?: break
            val songs = found.messages.mapNotNull { m ->
                val a = (m.content as? MessageAudio)?.audio ?: return@mapNotNull null
                val caption = (m.content as MessageAudio).caption.text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim().take(120)
                Song(
                    chatId = m.chatId,
                    msgId = m.id,
                    date = m.date,
                    title = a.title.ifBlank { a.fileName.substringBeforeLast('.', a.fileName) }.trim(),
                    artist = a.performer.trim(),
                    duration = a.duration,
                    group = m.mediaAlbumId,
                    caption = caption,
                )
            }
            val added = put(songs)
            _status.update { it.copy(songs = count()) }
            pages++
            offset = found.nextOffset
            if (offset.isEmpty()) {
                setMeta("complete", "1")
                break
            }
            if (complete && added == 0 && songs.isNotEmpty()) break
            delay(150)
        }
    }

    // ---- Album names from the songs' own tags ----

    private fun onWifi(ctx: Context): Boolean = try {
        ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false
    } catch (e: Exception) {
        false
    }

    /**
     * Reads album names from the first bytes of songs not read yet, in the chats Music shows (Wi-Fi
     * only, while Albums is on screen, at most [PER_VISIT] songs each time). Songs already on the
     * phone are read without downloading.
     */
    fun readTags(ctx: Context, chats: Set<Long>, hidden: Set<Long>) {
        if (!ready || tagJob?.isActive == true) return
        tagJob = scope.launch {
            _status.update { it.copy(readingTags = true, tagsLeft = untaggedCount(chats, hidden)) }
            var done = 0
            try {
                while (currentCoroutineContext().isActive && done < PER_VISIT) {
                    if (!onWifi(ctx)) break
                    val batch = untagged(50, chats, hidden)
                    if (batch.isEmpty()) break
                    done += batch.size
                    var changed = false
                    for ((chat, groupIds) in batch.groupBy({ it.first }, { it.second })) {
                        val c = Tg.client ?: return@launch
                        val messages = (c.getMessages(chatId = chat, messageIds = groupIds.toLongArray()) as? TdlResult.Success)?.result?.messages
                        for ((i, id) in groupIds.withIndex()) {
                            if (!currentCoroutineContext().isActive) return@launch
                            val audio = (messages?.getOrNull(i)?.content as? MessageAudio)?.audio?.audio
                            if (audio == null) {
                                setAlbum(chat, id, "", 2)
                                continue
                            }
                            val tags = withContext(Dispatchers.IO) { readPrefix(audio.id, audio.local.isDownloadingCompleted, audio.local.path) }
                            when {
                                tags == null -> setAlbum(chat, id, "", 2)
                                tags.tags != null -> {
                                    setAlbum(chat, id, tags.tags.album, 1, tags.tags.gainDb ?: 0f)
                                    changed = true
                                }
                                else -> setAlbum(chat, id, "", if (tags.complete) 1 else 2)
                            }
                        }
                    }
                    _status.update { it.copy(tagsLeft = untaggedCount(chats, hidden)) }
                    if (changed) _version.value++
                }
            } catch (e: Exception) {
                Log.w(TAG, "Reading album names failed", e)
            } finally {
                _status.update { it.copy(readingTags = false, tagsLeft = runCatching { untaggedCount(chats, hidden) }.getOrDefault(0)) }
            }
        }
    }

    fun stopTags() {
        tagJob?.cancel()
    }

    /** The first bytes of a song, from the phone if it is there, else downloaded (and removed again). */
    private suspend fun readPrefix(fileId: Int, complete: Boolean, path: String): TagReader.Result? {
        if (complete && path.isNotEmpty() && File(path).exists()) return readFile(path)
        val c = Tg.client ?: return null
        val f = (c.downloadFile(fileId = fileId, priority = 1, offset = 0L, limit = PREFIX, synchronous = true) as? TdlResult.Success)?.result ?: return null
        return try {
            if (f.local.path.isEmpty()) null else readFile(f.local.path)
        } finally {
            if (!f.local.isDownloadingCompleted) c.deleteFile(fileId = fileId)
        }
    }

    private fun readFile(path: String): TagReader.Result? = try {
        RandomAccessFile(path, "r").use { r ->
            val n = minOf(r.length(), PREFIX).toInt()
            val buf = ByteArray(n)
            r.readFully(buf)
            TagReader.read(buf)
        }
    } catch (e: Exception) {
        null
    }
}
