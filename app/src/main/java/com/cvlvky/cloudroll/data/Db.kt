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

/** A playlist you made in Music. */
data class Playlist(val id: Long, val name: String, val count: Int, val updated: Long)

/** A song in a playlist: its chat and message ("chat:message"), with its name kept for showing. */
data class PlaylistItem(val key: String, val title: String, val artist: String, val pos: Int)

/** Small local database: what is backed up, what was saved, resume points, playlists and play history. */
object Db {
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
                if (oldVersion < 2) createV2(db)
                if (oldVersion < 3) createV3(db)
            }

            /** Watched films and episodes, playlists, and what you played. */
            private fun createV3(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS watched (key TEXT PRIMARY KEY, at INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS playlists (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, updated INTEGER NOT NULL)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS playlist_items (playlist INTEGER NOT NULL, key TEXT NOT NULL, pos INTEGER NOT NULL, " +
                        "title TEXT NOT NULL DEFAULT '', artist TEXT NOT NULL DEFAULT '', PRIMARY KEY (playlist, key))",
                )
                db.execSQL("CREATE TABLE IF NOT EXISTS plays (key TEXT PRIMARY KEY, count INTEGER NOT NULL, last INTEGER NOT NULL)")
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

    // ---- Watched films and episodes ----

    fun markWatched(key: String) {
        db.execSQL("INSERT OR REPLACE INTO watched (key, at) VALUES (?, ?)", arrayOf<Any>(key, System.currentTimeMillis()))
    }

    fun unmarkWatched(key: String) {
        db.delete("watched", "key = ?", arrayOf(key))
    }

    /** Of these keys, the ones watched to the end. */
    fun watchedOf(keys: Collection<String>): Set<String> {
        if (keys.isEmpty()) return emptySet()
        val out = HashSet<String>()
        keys.chunked(400).forEach { part ->
            val marks = part.joinToString(",") { "?" }
            db.rawQuery("SELECT key FROM watched WHERE key IN ($marks)", part.toTypedArray()).use { c ->
                while (c.moveToNext()) out += c.getString(0)
            }
        }
        return out
    }

    /** Videos finished since [sinceMs], newest first, as (key, when). */
    fun watchedSince(sinceMs: Long, limit: Int = 200): List<Pair<String, Long>> {
        val out = ArrayList<Pair<String, Long>>()
        db.rawQuery("SELECT key, at FROM watched WHERE at >= $sinceMs ORDER BY at DESC LIMIT $limit", null).use { c ->
            while (c.moveToNext()) out += c.getString(0) to c.getLong(1)
        }
        return out
    }

    /** Resume points of these keys. */
    fun positionsOf(keys: Collection<String>): Map<String, Position> {
        if (keys.isEmpty()) return emptyMap()
        val out = HashMap<String, Position>()
        keys.chunked(400).forEach { part ->
            val marks = part.joinToString(",") { "?" }
            db.rawQuery(
                "SELECT key, chat_id, message_id, position, duration, updated, title FROM positions WHERE key IN ($marks)",
                part.toTypedArray(),
            ).use { c -> while (c.moveToNext()) readPosition(c).let { out[it.key] = it } }
        }
        return out
    }

    // ---- Playlists ----

    fun playlists(): List<Playlist> {
        val out = ArrayList<Playlist>()
        db.rawQuery(
            "SELECT p.id, p.name, (SELECT COUNT(*) FROM playlist_items i WHERE i.playlist = p.id), p.updated FROM playlists p ORDER BY p.updated DESC",
            null,
        ).use { c -> while (c.moveToNext()) out += Playlist(c.getLong(0), c.getString(1), c.getInt(2), c.getLong(3)) }
        return out
    }

    fun playlist(id: Long): Playlist? = playlists().firstOrNull { it.id == id }

    fun createPlaylist(name: String): Long {
        val v = ContentValues().apply {
            put("name", name.trim().ifBlank { "Playlist" }.take(80))
            put("updated", System.currentTimeMillis())
        }
        return db.insert("playlists", null, v)
    }

    fun renamePlaylist(id: Long, name: String) {
        db.execSQL("UPDATE playlists SET name = ?, updated = ? WHERE id = $id", arrayOf<Any>(name.trim().ifBlank { "Playlist" }.take(80), System.currentTimeMillis()))
    }

    fun deletePlaylist(id: Long) {
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM playlist_items WHERE playlist = $id")
            db.execSQL("DELETE FROM playlists WHERE id = $id")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun playlistItems(id: Long): List<PlaylistItem> {
        val out = ArrayList<PlaylistItem>()
        db.rawQuery("SELECT key, title, artist, pos FROM playlist_items WHERE playlist = $id ORDER BY pos ASC", null).use { c ->
            while (c.moveToNext()) out += PlaylistItem(c.getString(0), c.getString(1), c.getString(2), c.getInt(3))
        }
        return out
    }

    /** Adds songs at the end of a playlist, skipping ones already in it. Returns how many were added. */
    fun addToPlaylist(id: Long, items: List<PlaylistItem>): Int {
        var added = 0
        db.beginTransaction()
        try {
            var next = db.rawQuery("SELECT COALESCE(MAX(pos), -1) + 1 FROM playlist_items WHERE playlist = $id", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            for (it in items) {
                val v = ContentValues().apply {
                    put("playlist", id)
                    put("key", it.key)
                    put("pos", next)
                    put("title", it.title)
                    put("artist", it.artist)
                }
                if (db.insertWithOnConflict("playlist_items", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1L) {
                    added++
                    next++
                }
            }
            db.execSQL("UPDATE playlists SET updated = ? WHERE id = $id", arrayOf<Any>(System.currentTimeMillis()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return added
    }

    fun removeFromPlaylist(id: Long, key: String) {
        db.delete("playlist_items", "playlist = $id AND key = ?", arrayOf(key))
        renumber(id)
    }

    /** Moves the song at place [from] to place [to], shifting the others. */
    fun movePlaylistItem(id: Long, from: Int, to: Int) {
        val keys = playlistItems(id).map { it.key }.toMutableList()
        if (from !in keys.indices || to !in keys.indices || from == to) return
        keys.add(to, keys.removeAt(from))
        db.beginTransaction()
        try {
            keys.forEachIndexed { i, k -> db.execSQL("UPDATE playlist_items SET pos = $i WHERE playlist = $id AND key = ?", arrayOf<Any>(k)) }
            db.execSQL("UPDATE playlists SET updated = ? WHERE id = $id", arrayOf<Any>(System.currentTimeMillis()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun renumber(id: Long) {
        val keys = playlistItems(id).map { it.key }
        db.beginTransaction()
        try {
            keys.forEachIndexed { i, k -> db.execSQL("UPDATE playlist_items SET pos = $i WHERE playlist = $id AND key = ?", arrayOf<Any>(k)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---- What you played ----

    fun recordPlay(key: String) {
        // Android 10's SQLite has no upsert: update, and insert when there was nothing to update.
        val now = System.currentTimeMillis()
        val v = ContentValues().apply { put("last", now) }
        db.beginTransaction()
        try {
            db.execSQL("UPDATE plays SET count = count + 1, last = ? WHERE key = ?", arrayOf<Any>(now, key))
            val changed = db.compileStatement("SELECT changes()").use { it.simpleQueryForLong() }
            if (changed == 0L) {
                v.put("key", key)
                v.put("count", 1)
                db.insertWithOnConflict("plays", null, v, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Songs played lately, newest first. */
    fun recentPlays(limit: Int = 100): List<String> {
        val out = ArrayList<String>()
        db.rawQuery("SELECT key FROM plays ORDER BY last DESC LIMIT $limit", null).use { c -> while (c.moveToNext()) out += c.getString(0) }
        return out
    }

    /** Songs played most, as (key, times). */
    fun mostPlayed(limit: Int = 100): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        db.rawQuery("SELECT key, count FROM plays WHERE count >= 2 ORDER BY count DESC, last DESC LIMIT $limit", null).use { c ->
            while (c.moveToNext()) out += c.getString(0) to c.getInt(1)
        }
        return out
    }

    fun forgetPlays(keys: Collection<String>) {
        keys.forEach { db.delete("plays", "key = ?", arrayOf(it)) }
    }

    /** Signing out: watched marks, playlists and play history belong to the account. */
    fun clearAccountExtras() {
        db.delete("watched", null, null)
        db.delete("playlist_items", null, null)
        db.delete("playlists", null, null)
        db.delete("plays", null, null)
        db.delete("positions", null, null)
    }
}
