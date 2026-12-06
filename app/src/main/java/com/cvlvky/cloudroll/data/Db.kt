package com.cvlvky.cloudroll.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** A record of one phone photo or video already in the backup channel. */
data class BackedUp(val key: String, val mediaId: Long, val uri: String, val size: Long, val messageId: Long)

/** Where a Telegram video was stopped, for Continue watching. */
data class Position(val key: String, val chatId: Long, val messageId: Long, val position: Long, val duration: Long, val updated: Long, val title: String)

/** A file name's movie on TMDB, or no movie (id 0), remembered so it is looked up once. */
data class Match(val nameKey: String, val tmdbId: Int, val title: String, val year: Int, val poster: String, val checkedAt: Long)

/** One row of the music queue: enough to restore the queue without waiting for Telegram. */
data class QueueRow(
    val key: String,
    val chatId: Long,
    val messageId: Long,
    val fileId: Int,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Int,
    val mime: String,
)

/** The queue as it was left, with where the listener was in it. */
data class SavedQueue(val rows: List<QueueRow>, val current: Int, val position: Long, val shuffle: Boolean, val repeat: Int)

/** Small local database: what is backed up, and what was saved to the phone. */
object Db {
    private lateinit var helper: SQLiteOpenHelper

    fun init(context: Context) {
        if (::helper.isInitialized) return
        helper = object : SQLiteOpenHelper(context.applicationContext, "cloudroll.db", null, 3) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE backup (key TEXT PRIMARY KEY, media_id INTEGER, uri TEXT, size INTEGER, " +
                        "message_id INTEGER, chat_id INTEGER, at INTEGER)",
                )
                db.execSQL("CREATE TABLE saved (key TEXT PRIMARY KEY, at INTEGER)")
                createV2(db)
                createV3(db)
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
                // Only tables are added: existing rows (backup, saved, positions, matches) are never touched.
                if (oldVersion < 2) createV2(db)
                if (oldVersion < 3) createV3(db)
            }

            /** The music player: the queue, where it was, what has been played, and saved lyrics. */
            private fun createV3(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS music_queue (pos INTEGER PRIMARY KEY, key TEXT, chat_id INTEGER, " +
                        "message_id INTEGER, file_id INTEGER, title TEXT, artist TEXT, album TEXT, duration INTEGER, mime TEXT)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS music_state (id INTEGER PRIMARY KEY CHECK (id = 1), current INTEGER, " +
                        "position INTEGER, shuffle INTEGER, repeat INTEGER, updated INTEGER)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS music_stats (key TEXT PRIMARY KEY, chat_id INTEGER, message_id INTEGER, " +
                        "file_id INTEGER, title TEXT, artist TEXT, album TEXT, duration INTEGER, mime TEXT, plays INTEGER, " +
                        "last_played INTEGER, first_seen INTEGER)",
                )
                db.execSQL("CREATE TABLE IF NOT EXISTS lyrics (key TEXT PRIMARY KEY, text TEXT, source TEXT, updated INTEGER)")
            }

            private fun createV2(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS positions (key TEXT PRIMARY KEY, chat_id INTEGER, message_id INTEGER, " +
                        "position INTEGER, duration INTEGER, updated INTEGER, title TEXT)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS matches (name_key TEXT PRIMARY KEY, tmdb_id INTEGER, title TEXT, " +
                        "year INTEGER, poster TEXT, checked_at INTEGER)",
                )
            }
        }
    }

    private val db: SQLiteDatabase get() = helper.writableDatabase

    fun backedUpKeys(chatId: Long): Set<String> {
        val out = HashSet<String>()
        db.rawQuery("SELECT key FROM backup WHERE chat_id = ?", arrayOf(chatId.toString())).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    fun backedUpCount(chatId: Long): Int =
        db.rawQuery("SELECT COUNT(*) FROM backup WHERE chat_id = ?", arrayOf(chatId.toString())).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    fun backedUp(chatId: Long): List<BackedUp> {
        val out = ArrayList<BackedUp>()
        db.rawQuery(
            "SELECT key, media_id, uri, size, message_id FROM backup WHERE chat_id = ?",
            arrayOf(chatId.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(BackedUp(c.getString(0), c.getLong(1), c.getString(2), c.getLong(3), c.getLong(4)))
            }
        }
        return out
    }

    fun markBackedUp(key: String, mediaId: Long, uri: String, size: Long, chatId: Long, messageId: Long) {
        val v = ContentValues().apply {
            put("key", key)
            put("media_id", mediaId)
            put("uri", uri)
            put("size", size)
            put("chat_id", chatId)
            put("message_id", messageId)
            put("at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("backup", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clearBackups() {
        db.delete("backup", null, null)
    }

    fun isSaved(key: String): Boolean =
        db.rawQuery("SELECT 1 FROM saved WHERE key = ?", arrayOf(key)).use { it.moveToFirst() }

    fun markSaved(key: String) {
        val v = ContentValues().apply {
            put("key", key)
            put("at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("saved", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clearSaved() {
        db.delete("saved", null, null)
    }

    // ---- Resume positions ----

    fun savePosition(key: String, chatId: Long, messageId: Long, position: Long, duration: Long, title: String) {
        val v = ContentValues().apply {
            put("key", key)
            put("chat_id", chatId)
            put("message_id", messageId)
            put("position", position)
            put("duration", duration)
            put("updated", System.currentTimeMillis())
            put("title", title)
        }
        db.insertWithOnConflict("positions", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun position(key: String): Position? =
        db.rawQuery(
            "SELECT key, chat_id, message_id, position, duration, updated, title FROM positions WHERE key = ?",
            arrayOf(key),
        ).use { c -> if (c.moveToFirst()) readPosition(c) else null }

    /** Videos stopped part way, newest first. */
    fun continueWatching(limit: Int = 30): List<Position> {
        val out = ArrayList<Position>()
        db.rawQuery(
            "SELECT key, chat_id, message_id, position, duration, updated, title FROM positions " +
                "WHERE position > 30000 AND (duration <= 0 OR position < duration * 0.94) AND (duration <= 0 OR duration >= 600000) " +
                "ORDER BY updated DESC LIMIT $limit",
            null,
        ).use { c -> while (c.moveToNext()) out.add(readPosition(c)) }
        return out
    }

    fun removePosition(key: String) {
        db.delete("positions", "key = ?", arrayOf(key))
    }

    private fun readPosition(c: android.database.Cursor) =
        Position(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getLong(5), c.getString(6) ?: "")

    // ---- Movie matches ----

    fun match(nameKey: String): Match? =
        db.rawQuery(
            "SELECT name_key, tmdb_id, title, year, poster, checked_at FROM matches WHERE name_key = ?",
            arrayOf(nameKey),
        ).use { c -> if (c.moveToFirst()) Match(c.getString(0), c.getInt(1), c.getString(2) ?: "", c.getInt(3), c.getString(4) ?: "", c.getLong(5)) else null }

    fun saveMatch(m: Match) {
        val v = ContentValues().apply {
            put("name_key", m.nameKey)
            put("tmdb_id", m.tmdbId)
            put("title", m.title)
            put("year", m.year)
            put("poster", m.poster)
            put("checked_at", m.checkedAt)
        }
        db.insertWithOnConflict("matches", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clearMatches() {
        db.delete("matches", null, null)
    }

    // ---- Music queue, play counts and lyrics ----

    fun saveQueue(rows: List<QueueRow>, current: Int, position: Long, shuffle: Boolean, repeat: Int) {
        db.beginTransaction()
        try {
            db.delete("music_queue", null, null)
            rows.forEachIndexed { index, r ->
                val v = ContentValues().apply {
                    put("pos", index)
                    put("key", r.key)
                    put("chat_id", r.chatId)
                    put("message_id", r.messageId)
                    put("file_id", r.fileId)
                    put("title", r.title)
                    put("artist", r.artist)
                    put("album", r.album)
                    put("duration", r.duration)
                    put("mime", r.mime)
                }
                db.insertWithOnConflict("music_queue", null, v, SQLiteDatabase.CONFLICT_REPLACE)
            }
            val s = ContentValues().apply {
                put("id", 1)
                put("current", current)
                put("position", position)
                put("shuffle", if (shuffle) 1 else 0)
                put("repeat", repeat)
                put("updated", System.currentTimeMillis())
            }
            db.insertWithOnConflict("music_state", null, s, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun loadQueue(): SavedQueue? {
        val rows = ArrayList<QueueRow>()
        db.rawQuery(
            "SELECT key, chat_id, message_id, file_id, title, artist, album, duration, mime FROM music_queue ORDER BY pos",
            null,
        ).use { c ->
            while (c.moveToNext()) rows.add(readQueueRow(c))
        }
        if (rows.isEmpty()) return null
        db.rawQuery("SELECT current, position, shuffle, repeat FROM music_state WHERE id = 1", null).use { c ->
            if (!c.moveToFirst()) return SavedQueue(rows, 0, 0L, false, 0)
            return SavedQueue(rows, c.getInt(0), c.getLong(1), c.getInt(2) == 1, c.getInt(3))
        }
        return null
    }

    fun clearQueue() {
        db.delete("music_queue", null, null)
        db.delete("music_state", null, null)
    }

    /** One play of a track: remembered for Recently played, play counts, artists and albums. */
    fun bumpPlay(r: QueueRow) {
        val now = System.currentTimeMillis()
        // An UPDATE first, then an INSERT: no UPSERT syntax, which old SQLite builds lack.
        val updated = db.update(
            "music_stats",
            ContentValues().apply {
                put("plays", playsOf(r.key) + 1)
                put("last_played", now)
                put("title", r.title)
                put("artist", r.artist)
                put("album", r.album)
                put("duration", r.duration)
                put("file_id", r.fileId)
                put("mime", r.mime)
            },
            "key = ?",
            arrayOf(r.key),
        )
        if (updated == 0) {
            db.insertWithOnConflict(
                "music_stats",
                null,
                ContentValues().apply {
                    put("key", r.key)
                    put("chat_id", r.chatId)
                    put("message_id", r.messageId)
                    put("file_id", r.fileId)
                    put("title", r.title)
                    put("artist", r.artist)
                    put("album", r.album)
                    put("duration", r.duration)
                    put("mime", r.mime)
                    put("plays", 1)
                    put("last_played", now)
                    put("first_seen", now)
                },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    fun recentTracks(limit: Int = 50): List<QueueRow> = stats("last_played DESC", limit)

    fun mostPlayed(limit: Int = 50): List<QueueRow> = stats("plays DESC, last_played DESC", limit)

    private fun stats(order: String, limit: Int): List<QueueRow> {
        val out = ArrayList<QueueRow>()
        db.rawQuery(
            "SELECT key, chat_id, message_id, file_id, title, artist, album, duration, mime FROM music_stats " +
                "WHERE plays > 0 ORDER BY $order LIMIT $limit",
            null,
        ).use { c -> while (c.moveToNext()) out.add(readQueueRow(c)) }
        return out
    }

    fun playsOf(key: String): Int =
        db.rawQuery("SELECT plays FROM music_stats WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    /** Artists seen in the play history, with how many of their tracks are known. */
    fun artists(): List<Pair<String, Int>> = grouped("artist")

    /** Albums seen in the play history: Telegram channels double as albums. */
    fun albums(): List<Pair<String, Int>> = grouped("album")

    private fun grouped(column: String): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        db.rawQuery(
            "SELECT $column, COUNT(*) FROM music_stats WHERE $column != '' GROUP BY $column ORDER BY $column COLLATE NOCASE",
            null,
        ).use { c -> while (c.moveToNext()) out.add(c.getString(0) to c.getInt(1)) }
        return out
    }

    fun byArtist(artist: String, limit: Int = 500): List<QueueRow> = by("artist", artist, limit)

    fun byAlbum(album: String, limit: Int = 500): List<QueueRow> = by("album", album, limit)

    private fun by(column: String, value: String, limit: Int): List<QueueRow> {
        val out = ArrayList<QueueRow>()
        db.rawQuery(
            "SELECT key, chat_id, message_id, file_id, title, artist, album, duration, mime FROM music_stats " +
                "WHERE $column = ? ORDER BY title COLLATE NOCASE LIMIT $limit",
            arrayOf(value),
        ).use { c -> while (c.moveToNext()) out.add(readQueueRow(c)) }
        return out
    }

    fun lyrics(key: String): Pair<String, String>? =
        db.rawQuery("SELECT text, source FROM lyrics WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) (c.getString(0) ?: "") to (c.getString(1) ?: "") else null
        }

    fun saveLyrics(key: String, text: String, source: String) {
        val v = ContentValues().apply {
            put("key", key)
            put("text", text)
            put("source", source)
            put("updated", System.currentTimeMillis())
        }
        db.insertWithOnConflict("lyrics", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteLyrics(key: String) {
        db.delete("lyrics", "key = ?", arrayOf(key))
    }

    private fun readQueueRow(c: android.database.Cursor) = QueueRow(
        key = c.getString(0),
        chatId = c.getLong(1),
        messageId = c.getLong(2),
        fileId = c.getInt(3),
        title = c.getString(4) ?: "",
        artist = c.getString(5) ?: "",
        album = c.getString(6) ?: "",
        duration = c.getInt(7),
        mime = c.getString(8) ?: "",
    )

}
