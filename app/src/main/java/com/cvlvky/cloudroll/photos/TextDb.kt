package com.cvlvky.cloudroll.photos

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.cvlvky.cloudroll.gallery.GallerySql
import java.util.Locale

/**
 * photo_text.db: the words read in your photos and what they show, for searching. Everything stays
 * on the phone and can be read again any time.
 */
object TextDb {
    private lateinit var helper: SQLiteOpenHelper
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
        helper = object : SQLiteOpenHelper(context.applicationContext, "photo_text.db", null, 1) {
            override fun onConfigure(db: SQLiteDatabase) {
                runCatching { db.enableWriteAheadLogging() }
            }

            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE words (chat_id INTEGER NOT NULL, msg_id INTEGER NOT NULL, date INTEGER NOT NULL, " +
                        "text TEXT NOT NULL DEFAULT '', labels TEXT NOT NULL DEFAULT '', PRIMARY KEY (chat_id, msg_id)) WITHOUT ROWID",
                )
                db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
    }

    private val db: SQLiteDatabase get() = helper.writableDatabase

    /** Of these photos, the ones already read. */
    fun scannedOf(keys: List<Pair<Long, Long>>): Set<Pair<Long, Long>> {
        if (keys.isEmpty()) return emptySet()
        val out = HashSet<Pair<Long, Long>>()
        keys.groupBy({ it.first }, { it.second }).forEach { (chat, msgs) ->
            db.rawQuery("SELECT msg_id FROM words WHERE chat_id = $chat AND msg_id IN (${msgs.joinToString(",")})", null).use { c ->
                while (c.moveToNext()) out += chat to c.getLong(0)
            }
        }
        return out
    }

    fun count(): Int = db.rawQuery("SELECT COUNT(*) FROM words", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** How many photos have words or things found in them. */
    fun withWords(): Int = db.rawQuery("SELECT COUNT(*) FROM words WHERE text != '' OR labels != ''", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun save(chatId: Long, msgId: Long, date: Int, words: PhotoWords?) {
        val text = words?.text.orEmpty().replace(Regex("\\s+"), " ").trim().lowercase(Locale.ROOT).take(4_000)
        val labels = words?.labels.orEmpty().joinToString(" ") { it.lowercase(Locale.ROOT) }
        db.execSQL(
            "INSERT OR REPLACE INTO words (chat_id, msg_id, date, text, labels) VALUES ($chatId, $msgId, $date, ?, ?)",
            arrayOf<Any>(text, if (labels.isEmpty()) "" else " $labels "),
        )
    }

    /**
     * Photos whose words or things match every word of [query] (start of a word for things, anywhere
     * in the text), newest first, as "chat:message" keys.
     */
    fun search(query: String, limit: Int = 3_000): List<String> {
        val terms = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.length >= 2 }.take(5)
        if (terms.isEmpty()) return emptyList()
        val args = ArrayList<String>()
        val where = terms.joinToString(" AND ") { t ->
            args += GallerySql.likeArg(t)
            args += "% " + GallerySql.likeArg(t).removePrefix("%")
            "(text LIKE ? ESCAPE '\\' OR labels LIKE ? ESCAPE '\\')"
        }
        val out = ArrayList<String>()
        db.rawQuery("SELECT chat_id, msg_id FROM words WHERE $where ORDER BY date DESC LIMIT $limit", args.toTypedArray()).use { c ->
            while (c.moveToNext()) out += "${c.getLong(0)}:${c.getLong(1)}"
        }
        return out
    }

    fun removeMessages(chatId: Long, msgIds: LongArray) {
        if (msgIds.isEmpty()) return
        db.execSQL("DELETE FROM words WHERE chat_id = $chatId AND msg_id IN (${msgIds.joinToString(",")})")
    }

    fun meta(key: String): String? = db.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    fun setMeta(key: String, value: String) {
        db.execSQL("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)", arrayOf<Any>(key, value))
    }

    fun clear() {
        db.execSQL("DELETE FROM words")
        db.execSQL("DELETE FROM meta")
        runCatching { db.execSQL("VACUUM") }
    }
}
