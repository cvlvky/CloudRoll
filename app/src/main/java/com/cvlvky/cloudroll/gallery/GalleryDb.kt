package com.cvlvky.cloudroll.gallery

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Where a background pass over one kind of Telegram search has got to: the newest and oldest dates
 * reached, whether it reached the end, and how many messages it has looked at (for the data caps).
 */
data class StreamState(val head: Int, val tail: Int, val done: Boolean, val scanned: Int = 0)

/** A chat that has photos or videos, for the Albums tab and the chat chooser. */
data class AlbumRow(val chatId: Long, val photos: Int, val videos: Int, val lastDate: Int, val coverChat: Long, val coverMsg: Long) {
    val total get() = photos + videos
}

data class IndexCounts(val photos: Int, val videos: Int, val oldest: Int)

/** Photos and videos a chat has on Telegram, and when that was asked (milliseconds). */
data class ChatCount(val photos: Int, val videos: Int, val checked: Long) {
    val total get() = photos + videos
}

/**
 * The media index: one small row per photo and video in your chats, so the gallery opens at once,
 * sorts and filters on the phone, and only asks Telegram for what is new.
 * It lives in its own database file and can be rebuilt any time; nothing in it is needed elsewhere.
 */
object GalleryDb {
    private lateinit var helper: SQLiteOpenHelper

    fun init(context: Context) {
        if (::helper.isInitialized) return
        open(context)
    }

    /** Tests only: opens the database again in a fresh app sandbox. */
    fun reopen(context: Context) {
        if (::helper.isInitialized) runCatching { helper.close() }
        open(context)
    }

    private fun open(context: Context) {
        helper = object : SQLiteOpenHelper(context.applicationContext, "gallery.db", null, VERSION) {
            override fun onConfigure(db: SQLiteDatabase) {
                // Lets the gallery read while the index is being written.
                runCatching { db.enableWriteAheadLogging() }
            }

            override fun onCreate(db: SQLiteDatabase) = create(db)

            // Added after version 2 without a version change, so the index is not dropped for it.
            override fun onOpen(db: SQLiteDatabase) {
                if (!db.isReadOnly) {
                    db.execSQL(COUNTS_TABLE)
                    db.execSQL(KIND_COUNTS_TABLE)
                    addUidColumn(db)
                }
            }

            // The index is only a copy of what Telegram has: any other version is dropped and rebuilt.
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = recreate(db)

            override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = recreate(db)
        }
    }

    private const val VERSION = 2

    private const val KIND_COUNTS_TABLE =
        "CREATE TABLE IF NOT EXISTS chat_kind_counts (chat_id INTEGER NOT NULL, kind TEXT NOT NULL, count INTEGER NOT NULL, checked INTEGER NOT NULL, PRIMARY KEY (chat_id, kind))"

    private const val COUNTS_TABLE =
        "CREATE TABLE IF NOT EXISTS chat_counts (chat_id INTEGER PRIMARY KEY, photos INTEGER NOT NULL, videos INTEGER NOT NULL, checked INTEGER NOT NULL)"

    /**
     * Telegram's id for the file itself ("" while unknown): a photo forwarded to five chats has the
     * same one everywhere, so "Show each photo once" can hide the copies. Added without dropping the
     * index; rows indexed before get theirs filled in by [IndexSync] when it is turned on.
     */
    private fun addUidColumn(db: SQLiteDatabase) {
        val has = db.rawQuery("PRAGMA table_info(media)", null).use { c ->
            var found = false
            while (c.moveToNext()) if (c.getString(1) == "uid") found = true
            found
        }
        if (!has) db.execSQL("ALTER TABLE media ADD COLUMN uid TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE INDEX IF NOT EXISTS media_uid ON media (uid) WHERE uid != ''")
    }

    private fun recreate(db: SQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS media")
        db.execSQL("DROP TABLE IF EXISTS streams")
        db.execSQL("DROP TABLE IF EXISTS chats")
        db.execSQL("DROP TABLE IF EXISTS chat_counts")
        db.execSQL("DROP TABLE IF EXISTS chat_kind_counts")
        create(db)
    }

    private fun create(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE media (chat_id INTEGER NOT NULL, msg_id INTEGER NOT NULL, date INTEGER NOT NULL, " +
                "type INTEGER NOT NULL, size INTEGER NOT NULL DEFAULT 0, width INTEGER NOT NULL DEFAULT 0, " +
                "height INTEGER NOT NULL DEFAULT 0, duration INTEGER NOT NULL DEFAULT 0, format TEXT NOT NULL DEFAULT '', " +
                "text TEXT NOT NULL DEFAULT '', PRIMARY KEY (chat_id, msg_id)) WITHOUT ROWID",
        )
        db.execSQL("CREATE INDEX media_type_date ON media (type, date)")
        db.execSQL("CREATE INDEX media_chat_date ON media (chat_id, date)")
        db.execSQL("CREATE TABLE streams (id INTEGER PRIMARY KEY, head INTEGER, tail INTEGER, done INTEGER, scanned INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE chats (chat_id INTEGER NOT NULL, stream INTEGER NOT NULL, from_id INTEGER, done INTEGER, PRIMARY KEY (chat_id, stream))")
        addUidColumn(db)
    }

    /** Tests only: closes the database file. */
    fun close() {
        if (::helper.isInitialized) runCatching { helper.close() }
    }

    val ready: Boolean get() = ::helper.isInitialized

    private val db: SQLiteDatabase get() = helper.writableDatabase

    // ---- Writing ----

    /** Adds or refreshes rows. Returns how many were new. */
    fun put(rows: List<IndexRow>): Int {
        if (rows.isEmpty()) return 0
        var added = 0
        val d = db
        val stmt = d.compileStatement(
            "INSERT OR REPLACE INTO media (chat_id, msg_id, date, type, size, width, height, duration, format, text, uid) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        val exists = d.compileStatement("SELECT COUNT(*) FROM media WHERE chat_id = ? AND msg_id = ?")
        d.beginTransaction()
        try {
            for (r in rows) {
                exists.bindLong(1, r.chatId)
                exists.bindLong(2, r.msgId)
                if (exists.simpleQueryForLong() == 0L) added++
                stmt.bindLong(1, r.chatId)
                stmt.bindLong(2, r.msgId)
                stmt.bindLong(3, r.date.toLong())
                stmt.bindLong(4, r.type.toLong())
                stmt.bindLong(5, r.size)
                stmt.bindLong(6, r.width.toLong())
                stmt.bindLong(7, r.height.toLong())
                stmt.bindLong(8, r.duration.toLong())
                stmt.bindString(9, r.format)
                stmt.bindString(10, r.text)
                stmt.bindString(11, r.uid)
                stmt.executeInsert()
            }
            d.setTransactionSuccessful()
        } finally {
            stmt.close()
            exists.close()
            d.endTransaction()
        }
        return added
    }

    /** Removes these messages of a chat; returns how many rows were there. */
    fun remove(chatId: Long, msgIds: LongArray): Int {
        if (msgIds.isEmpty()) return 0
        return db.delete("media", "chat_id = $chatId AND msg_id IN (${msgIds.joinToString(",")})", null)
    }

    fun removeChat(chatId: Long) {
        db.execSQL("DELETE FROM media WHERE chat_id = $chatId")
        db.execSQL("DELETE FROM chats WHERE chat_id = $chatId")
    }

    /** Empties the index. VACUUM rewrites the file, so nothing of the old rows stays in free pages. */
    fun clear() {
        db.execSQL("DELETE FROM media")
        db.execSQL("DELETE FROM streams")
        db.execSQL("DELETE FROM chats")
        db.execSQL("DELETE FROM chat_counts")
        db.execSQL("DELETE FROM chat_kind_counts")
        runCatching { db.execSQL("VACUUM") }
    }

    // ---- How many photos and videos each chat has on Telegram (for chats not indexed yet) ----

    fun chatCounts(): Map<Long, ChatCount> {
        val out = HashMap<Long, ChatCount>()
        db.rawQuery("SELECT chat_id, photos, videos, checked FROM chat_counts", null).use { c ->
            while (c.moveToNext()) out[c.getLong(0)] = ChatCount(c.getInt(1), c.getInt(2), c.getLong(3))
        }
        return out
    }

    fun kindCounts(kind: String): Map<Long, KindCount> {
        val out = HashMap<Long, KindCount>()
        db.rawQuery("SELECT chat_id, count, checked FROM chat_kind_counts WHERE kind = ?", arrayOf(kind)).use { c ->
            while (c.moveToNext()) out[c.getLong(0)] = KindCount(c.getInt(1), c.getLong(2))
        }
        return out
    }

    fun saveKindCount(kind: String, chatId: Long, count: KindCount) {
        db.execSQL(
            "INSERT OR REPLACE INTO chat_kind_counts (chat_id, kind, count, checked) VALUES (?, ?, ?, ?)",
            arrayOf<Any>(chatId, kind, count.count, count.checked),
        )
    }

    fun saveChatCount(chatId: Long, count: ChatCount) {
        db.execSQL(
            "INSERT OR REPLACE INTO chat_counts (chat_id, photos, videos, checked) VALUES (?, ?, ?, ?)",
            arrayOf<Any>(chatId, count.photos, count.videos, count.checked),
        )
    }

    // ---- Reading ----

    /** The rows of a view; [limit] > 0 reads only the first ones (for the first screen). */
    fun load(q: GalleryQuery, limit: Int = 0): RowSet {
        val sql = GallerySql.build(q)
        val lim = if (limit > 0) " LIMIT $limit" else ""
        // "Show each photo once": of the copies of one file, only the first one sent stays.
        val from = if (q.once) {
            "(SELECT * FROM media m WHERE NOT (m.uid != '' AND EXISTS (SELECT 1 FROM media o WHERE o.uid = m.uid AND o.uid != '' AND " +
                "(o.date < m.date OR (o.date = m.date AND (o.chat_id < m.chat_id OR (o.chat_id = m.chat_id AND o.msg_id < m.msg_id))))" +
                (if (q.hidden.isNotEmpty()) " AND o.chat_id NOT IN (${q.hidden.joinToString(",")})" else "") +
                (q.chats?.let { if (it.isEmpty()) " AND 0" else " AND o.chat_id IN (${it.joinToString(",")})" } ?: "") +
                " AND o.type IN (${q.types.joinToString(",")}))))"
        } else {
            "media"
        }
        db.rawQuery(
            "SELECT chat_id, msg_id, date, type, size, duration, format FROM $from WHERE ${sql.where} ORDER BY ${sql.orderBy}$lim",
            sql.args,
        ).use { c ->
            val n = c.count
            val chats = LongArray(n)
            val msgs = LongArray(n)
            val dates = IntArray(n)
            val types = ByteArray(n)
            val sizes = LongArray(n)
            val durs = IntArray(n)
            val formats = arrayOfNulls<String>(n)
            val pool = HashMap<String, String>()
            var i = 0
            while (c.moveToNext() && i < n) {
                chats[i] = c.getLong(0)
                msgs[i] = c.getLong(1)
                dates[i] = c.getInt(2)
                types[i] = c.getInt(3).toByte()
                sizes[i] = c.getLong(4)
                durs[i] = c.getInt(5)
                val f = c.getString(6) ?: ""
                formats[i] = pool.getOrPut(f) { f }
                i++
            }
            @Suppress("UNCHECKED_CAST")
            val fs = (if (i == n) formats else formats.copyOf(i)) as Array<String>
            return if (i == n) {
                RowSet(chats, msgs, dates, types, sizes, durs, fs)
            } else {
                RowSet(chats.copyOf(i), msgs.copyOf(i), dates.copyOf(i), types.copyOf(i), sizes.copyOf(i), durs.copyOf(i), fs)
            }
        }
    }

    /** Chats with photos or videos, most recent first, with a cover for each. */
    fun albums(hidden: Set<Long>, only: Set<Long>? = null): List<AlbumRow> {
        val where = buildList {
            if (hidden.isNotEmpty()) add("chat_id NOT IN (${hidden.joinToString(",")})")
            if (only != null) add(if (only.isEmpty()) "0" else "chat_id IN (${only.joinToString(",")})")
        }.joinToString(" AND ").let { if (it.isEmpty()) "" else "WHERE $it" }
        val out = ArrayList<AlbumRow>()
        // With a single MAX(), SQLite takes msg_id from the newest row: that item is the album cover.
        db.rawQuery(
            "SELECT chat_id, SUM(type IN (0, 2)), SUM(type IN (1, 3)), MAX(date), msg_id FROM media $where " +
                "GROUP BY chat_id ORDER BY MAX(date) DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) out += AlbumRow(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getLong(0), c.getLong(4))
        }
        return out
    }

    fun counts(hidden: Set<Long> = emptySet()): IndexCounts {
        val where = if (hidden.isEmpty()) "" else "WHERE chat_id NOT IN (${hidden.joinToString(",")})"
        db.rawQuery("SELECT SUM(type IN (0, 2)), SUM(type IN (1, 3)), MIN(date) FROM media $where", null).use { c ->
            return if (c.moveToFirst()) IndexCounts(c.getInt(0), c.getInt(1), c.getInt(2)) else IndexCounts(0, 0, 0)
        }
    }

    fun total(): Int = db.rawQuery("SELECT COUNT(*) FROM media", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Photos taken on today's date in earlier years. */
    fun onThisDay(monthDay: String, before: Int, hidden: Set<Long>, limit: Int = 40): RowSet {
        val hide = if (hidden.isEmpty()) "" else "AND chat_id NOT IN (${hidden.joinToString(",")})"
        val q = "SELECT chat_id, msg_id, date, type, size, duration, format FROM media WHERE type IN (0, 2) AND date < ? " +
            "AND strftime('%m-%d', date, 'unixepoch', 'localtime') = ? $hide ORDER BY date DESC LIMIT $limit"
        db.rawQuery(q, arrayOf(before.toString(), monthDay)).use { c ->
            val rows = ArrayList<IndexRow>()
            while (c.moveToNext()) {
                rows += IndexRow(c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), c.getLong(4), duration = c.getInt(5), format = c.getString(6) ?: "")
            }
            return RowSet.of(rows)
        }
    }

    // ---- Photos for People ----

    /**
     * Photos (not image files) in [chats], newest first, older than the cursor (date, message), as
     * (chat, message, date).
     */
    fun photosBefore(chats: Collection<Long>, beforeDate: Int, beforeMsg: Long, limit: Int): List<Triple<Long, Long, Int>> {
        if (chats.isEmpty()) return emptyList()
        val out = ArrayList<Triple<Long, Long, Int>>()
        val ids = chats.joinToString(",")
        db.rawQuery(
            "SELECT chat_id, msg_id, date FROM media WHERE type = ${GType.PHOTO} AND chat_id IN ($ids) " +
                "AND (date < ? OR (date = ? AND msg_id < ?)) ORDER BY date DESC, msg_id DESC LIMIT $limit",
            arrayOf(beforeDate.toString(), beforeDate.toString(), beforeMsg.toString()),
        ).use { c ->
            while (c.moveToNext()) out += Triple(c.getLong(0), c.getLong(1), c.getInt(2))
        }
        return out
    }

    fun photoCount(chats: Collection<Long>): Int = photoStamp(chats).first

    /**
     * How many photos these chats have, and the newest one's date: when either changes, People has
     * new photos to look at (a count alone stays the same when one photo comes and another goes).
     */
    fun photoStamp(chats: Collection<Long>): Pair<Int, Int> {
        if (chats.isEmpty()) return 0 to 0
        return db.rawQuery("SELECT COUNT(*), MAX(date) FROM media WHERE type = ${GType.PHOTO} AND chat_id IN (${chats.joinToString(",")})", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) to (if (c.isNull(1)) 0 else c.getInt(1)) else 0 to 0 }
    }

    // ---- Films and series (the Movies tab) ----

    /**
     * Videos long or big enough to be a film or an episode (15 minutes, or 120 MB when the length is
     * unknown), newest first, leaving out [hidden] chats.
     */
    fun longVideos(hidden: Set<Long>, limit: Int = 20_000): List<com.cvlvky.cloudroll.movies.FilmRow> {
        val out = ArrayList<com.cvlvky.cloudroll.movies.FilmRow>()
        db.rawQuery(
            "SELECT chat_id, msg_id, date, size, duration, text FROM media WHERE type IN (${GType.VIDEO}, ${GType.VIDEO_FILE}) " +
                "AND (duration >= 900 OR (duration = 0 AND size >= ${120L shl 20})) ORDER BY date DESC LIMIT $limit",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val chat = c.getLong(0)
                if (chat in hidden) continue
                out += com.cvlvky.cloudroll.movies.FilmRow(chat, c.getLong(1), c.getInt(2), c.getLong(3), c.getInt(4), c.getString(5) ?: "")
            }
        }
        return out
    }

    // ---- File ids for "Show each photo once" ----

    /** Photos and videos indexed before file ids were kept, newest first, as (chat, message). */
    fun withoutUid(limit: Int): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        db.rawQuery("SELECT chat_id, msg_id FROM media WHERE uid = '' ORDER BY date DESC LIMIT $limit", null).use { c ->
            while (c.moveToNext()) out += c.getLong(0) to c.getLong(1)
        }
        return out
    }

    fun countWithoutUid(): Int = db.rawQuery("SELECT COUNT(*) FROM media WHERE uid = ''", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Saves file ids; a message that is gone gets a mark of its own so it isn't asked for again. */
    fun setUids(chatId: Long, uids: Map<Long, String>) {
        if (uids.isEmpty()) return
        val d = db
        val stmt = d.compileStatement("UPDATE media SET uid = ? WHERE chat_id = ? AND msg_id = ?")
        d.beginTransaction()
        try {
            for ((msg, uid) in uids) {
                stmt.bindString(1, uid)
                stmt.bindLong(2, chatId)
                stmt.bindLong(3, msg)
                stmt.executeUpdateDelete()
            }
            d.setTransactionSuccessful()
        } finally {
            stmt.close()
            d.endTransaction()
        }
    }

    // ---- Sync state ----

    /** Forgets how far each pass got (not what it found), so the next pass starts from the newest. */
    fun resetStreams() {
        db.execSQL("DELETE FROM streams")
    }

    fun stream(id: Int): StreamState =
        db.rawQuery("SELECT head, tail, done, scanned FROM streams WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) StreamState(c.getInt(0), c.getInt(1), c.getInt(2) != 0, c.getInt(3)) else StreamState(0, 0, false)
        }

    fun saveStream(id: Int, s: StreamState) {
        val v = ContentValues().apply {
            put("id", id)
            put("head", s.head)
            put("tail", s.tail)
            put("done", if (s.done) 1 else 0)
            put("scanned", s.scanned)
        }
        db.insertWithOnConflict("streams", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** For one chat: the oldest message reached so far (0 = start from the newest) and whether it is all in. */
    fun chatState(chatId: Long, stream: Int): Pair<Long, Boolean> =
        db.rawQuery("SELECT from_id, done FROM chats WHERE chat_id = ? AND stream = ?", arrayOf(chatId.toString(), stream.toString())).use { c ->
            if (c.moveToFirst()) c.getLong(0) to (c.getInt(1) != 0) else 0L to false
        }

    fun saveChatState(chatId: Long, stream: Int, fromId: Long, done: Boolean) {
        val v = ContentValues().apply {
            put("chat_id", chatId)
            put("stream", stream)
            put("from_id", fromId)
            put("done", if (done) 1 else 0)
        }
        db.insertWithOnConflict("chats", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }
}
