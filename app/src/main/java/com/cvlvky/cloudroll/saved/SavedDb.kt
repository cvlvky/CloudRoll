package com.cvlvky.cloudroll.saved

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Saved tab's own database. "items" and "tags" are a copy of what Saved Messages holds and can be
 * rebuilt; "folders" and "placed" are yours (which folder each file is in, and the trash), kept here
 * and backed up into Saved Messages as a small JSON file.
 */
object SavedDb {
    private lateinit var helper: SQLiteOpenHelper

    val ready: Boolean get() = ::helper.isInitialized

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
        helper = object : SQLiteOpenHelper(context.applicationContext, "saved.db", null, 1) {
            override fun onConfigure(db: SQLiteDatabase) {
                runCatching { db.enableWriteAheadLogging() }
            }

            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE items (msg_id INTEGER PRIMARY KEY, date INTEGER NOT NULL, kind TEXT NOT NULL, category INTEGER NOT NULL, " +
                        "mime TEXT NOT NULL DEFAULT '', name TEXT NOT NULL DEFAULT '', size INTEGER NOT NULL DEFAULT 0, " +
                        "duration INTEGER NOT NULL DEFAULT 0, origin TEXT NOT NULL DEFAULT '', origin_id INTEGER NOT NULL DEFAULT 0, " +
                        "text TEXT NOT NULL DEFAULT '', url TEXT NOT NULL DEFAULT '')",
                )
                db.execSQL("CREATE TABLE tags (msg_id INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY (msg_id, tag))")
                db.execSQL("CREATE TABLE folders (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE COLLATE NOCASE, created INTEGER NOT NULL)")
                // "before" is the folder a file was in before it went to the trash (null for Unsorted).
                db.execSQL("CREATE TABLE placed (msg_id INTEGER PRIMARY KEY, folder INTEGER NOT NULL, before INTEGER)")
                db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)")
            }

            // Future versions must keep "folders" and "placed": they are the user's own work.
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
    }

    fun close() {
        if (::helper.isInitialized) runCatching { helper.close() }
    }

    private val db: SQLiteDatabase get() = helper.writableDatabase

    // ---- The copy of Saved Messages ----

    fun putItems(items: List<SavedItem>) {
        if (items.isEmpty()) return
        val d = db
        val ins = d.compileStatement(
            "INSERT OR REPLACE INTO items (msg_id, date, kind, category, mime, name, size, duration, origin, origin_id, text, url) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        val tagIns = d.compileStatement("INSERT OR IGNORE INTO tags (msg_id, tag) VALUES (?, ?)")
        d.beginTransaction()
        try {
            for (i in items) {
                ins.bindLong(1, i.msgId)
                ins.bindLong(2, i.date.toLong())
                ins.bindString(3, i.kind)
                ins.bindLong(4, i.category.ordinal.toLong())
                ins.bindString(5, i.mime)
                ins.bindString(6, i.name)
                ins.bindLong(7, i.size)
                ins.bindLong(8, i.duration.toLong())
                ins.bindString(9, i.origin)
                ins.bindLong(10, i.originId)
                ins.bindString(11, i.text.take(2000))
                ins.bindString(12, i.url)
                ins.executeInsert()
                d.delete("tags", "msg_id = ?", arrayOf(i.msgId.toString()))
                for (t in Tags.of(i.text)) {
                    tagIns.bindLong(1, i.msgId)
                    tagIns.bindString(2, t)
                    tagIns.executeInsert()
                }
            }
            d.setTransactionSuccessful()
        } finally {
            ins.close()
            tagIns.close()
            d.endTransaction()
        }
    }

    /** Messages deleted from Saved Messages: gone from the copy, from folders and from the trash. */
    fun removeItems(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        val list = ids.joinToString(",")
        db.delete("tags", "msg_id IN ($list)", null)
        db.delete("placed", "msg_id IN ($list)", null)
        return db.delete("items", "msg_id IN ($list)", null)
    }

    fun items(): List<SavedItem> {
        val out = ArrayList<SavedItem>()
        db.rawQuery("SELECT msg_id, date, kind, category, mime, name, size, duration, origin, origin_id, text, url FROM items", null).use { c ->
            while (c.moveToNext()) {
                out += SavedItem(
                    c.getLong(0), c.getInt(1), c.getString(2), Category.entries.getOrElse(c.getInt(3)) { Category.OTHER },
                    c.getString(4), c.getString(5), c.getLong(6), c.getInt(7), c.getString(8), c.getLong(9), c.getString(10), c.getString(11),
                )
            }
        }
        return out
    }

    fun count(): Int = db.rawQuery("SELECT COUNT(*) FROM items", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun newestId(): Long = db.rawQuery("SELECT MAX(msg_id) FROM items", null).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }

    fun tags(): Map<Long, List<String>> {
        val out = HashMap<Long, MutableList<String>>()
        db.rawQuery("SELECT msg_id, tag FROM tags", null).use { c ->
            while (c.moveToNext()) out.getOrPut(c.getLong(0)) { ArrayList() } += c.getString(1)
        }
        return out
    }

    // ---- Folders (yours) ----

    fun folders(): List<Folder> {
        val out = ArrayList<Folder>()
        db.rawQuery(
            "SELECT f.id, f.name, COUNT(i.msg_id), COALESCE(SUM(i.size), 0) FROM folders f " +
                "LEFT JOIN placed p ON p.folder = f.id LEFT JOIN items i ON i.msg_id = p.msg_id " +
                "GROUP BY f.id ORDER BY f.name COLLATE NOCASE",
            null,
        ).use { c ->
            while (c.moveToNext()) out += Folder(c.getLong(0), c.getString(1), c.getInt(2), c.getLong(3))
        }
        return out
    }

    /** Creates a folder; returns its id, or the existing one with that name. */
    fun createFolder(name: String, created: Long = System.currentTimeMillis()): Long {
        db.rawQuery("SELECT id FROM folders WHERE name = ? COLLATE NOCASE", arrayOf(name)).use { c -> if (c.moveToFirst()) return c.getLong(0) }
        return db.insert("folders", null, ContentValues().apply {
            put("name", name)
            put("created", created)
        })
    }

    fun renameFolder(id: Long, name: String) {
        db.update("folders", ContentValues().apply { put("name", name) }, "id = ?", arrayOf(id.toString()))
    }

    /** Deletes the folder only: its files go back to Unsorted and stay in Saved Messages. */
    fun deleteFolder(id: Long) {
        db.delete("placed", "folder = ?", arrayOf(id.toString()))
        db.delete("folders", "id = ?", arrayOf(id.toString()))
    }

    /** Which folder each placed message is in ([Folders.TRASH] for the trash). */
    fun placements(): Map<Long, Long> {
        val out = HashMap<Long, Long>()
        db.rawQuery("SELECT msg_id, folder FROM placed", null).use { c -> while (c.moveToNext()) out[c.getLong(0)] = c.getLong(1) }
        return out
    }

    /**
     * Puts messages into a folder, the trash ([Folders.TRASH]) or, with null, back to Unsorted.
     * A folder that no longer exists means Unsorted.
     */
    fun place(ids: Collection<Long>, folderAsked: Long?) {
        if (ids.isEmpty()) return
        val folder = folderAsked?.takeIf { f ->
            f == Folders.TRASH || db.rawQuery("SELECT 1 FROM folders WHERE id = ?", arrayOf(f.toString())).use { it.moveToFirst() }
        }
        val d = db
        d.beginTransaction()
        try {
            for (id in ids) {
                if (folder == null) {
                    d.delete("placed", "msg_id = ?", arrayOf(id.toString()))
                } else {
                    d.insertWithOnConflict("placed", null, ContentValues().apply {
                        put("msg_id", id)
                        put("folder", folder)
                    }, SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    /** Moves files to the trash, remembering where each one was. */
    fun trash(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val now = placements()
        val d = db
        d.beginTransaction()
        try {
            for (id in ids) {
                val was = now[id]
                if (was == Folders.TRASH) continue
                d.insertWithOnConflict("placed", null, ContentValues().apply {
                    put("msg_id", id)
                    put("folder", Folders.TRASH)
                    if (was != null) put("before", was) else putNull("before")
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    /** Takes files out of the trash, back to the folder they were in (Unsorted if it is gone). */
    fun restore(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val folders = folders().mapTo(HashSet()) { it.id }
        val d = db
        d.beginTransaction()
        try {
            for (id in ids) {
                val before = d.rawQuery("SELECT before FROM placed WHERE msg_id = ? AND folder = ?", arrayOf(id.toString(), Folders.TRASH.toString())).use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
                }
                if (before != null && before in folders) {
                    d.insertWithOnConflict("placed", null, ContentValues().apply {
                        put("msg_id", id)
                        put("folder", before)
                        putNull("before")
                    }, SQLiteDatabase.CONFLICT_REPLACE)
                } else {
                    d.delete("placed", "msg_id = ? AND folder = ?", arrayOf(id.toString(), Folders.TRASH.toString()))
                }
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    // ---- Small settings ----

    fun meta(key: String): String? = db.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    fun setMeta(key: String, value: String?) {
        if (value == null) {
            db.delete("meta", "key = ?", arrayOf(key))
        } else {
            db.insertWithOnConflict("meta", null, ContentValues().apply {
                put("key", key)
                put("value", value)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    /** The copy of Saved Messages only (Rebuild); folders stay. */
    fun clearCopy() {
        db.execSQL("DELETE FROM items")
        db.execSQL("DELETE FROM tags")
        setMeta("loaded", null)
        setMeta("head", null)
        setMeta("tail", null)
    }

    /** Another account signed in: nothing of the old one stays. */
    fun clearAll() {
        db.execSQL("DELETE FROM items")
        db.execSQL("DELETE FROM tags")
        db.execSQL("DELETE FROM folders")
        db.execSQL("DELETE FROM placed")
        db.execSQL("DELETE FROM meta")
        runCatching { db.execSQL("VACUUM") }
    }

    // ---- Backup of folders into Saved Messages ----

    /** Folders and trash as JSON, by message id (the same on every device of the account). */
    fun exportJson(now: Long = System.currentTimeMillis()): String {
        val placements = placements()
        val root = JSONObject()
        root.put("app", "CloudRoll")
        root.put("v", 1)
        root.put("saved", now)
        val arr = JSONArray()
        for (f in folders()) {
            val o = JSONObject()
            o.put("name", f.name)
            o.put("items", JSONArray(placements.filterValues { it == f.id }.keys.sorted()))
            arr.put(o)
        }
        root.put("folders", arr)
        root.put("trash", JSONArray(placements.filterValues { it == Folders.TRASH }.keys.sorted()))
        return root.toString()
    }

    /**
     * Restores folders from a backup. Only messages still in Saved Messages ([present]) are placed;
     * folders and placements already on the phone win, and the trash is left out. Returns how many
     * files were placed.
     */
    fun importJson(json: String, present: Set<Long>): Int {
        val root = JSONObject(json)
        if (root.optString("app") != "CloudRoll") return 0
        val already = placements()
        var placed = 0
        val folders = root.optJSONArray("folders") ?: JSONArray()
        for (k in 0 until folders.length()) {
            val o = folders.optJSONObject(k) ?: continue
            val name = o.optString("name").trim()
            if (name.isEmpty() || name.length > Folders.MAX_NAME) continue
            if (name.equals("Trash", ignoreCase = true) || name.equals("Unsorted", ignoreCase = true)) continue
            val id = createFolder(name)
            if (id <= 0) continue
            val items = o.optJSONArray("items") ?: continue
            val ids = (0 until items.length()).map { items.optLong(it) }.filter { it in present && it !in already }
            place(ids, id)
            placed += ids.size
        }
        // The trash is not restored: another phone may have taken files out of it since, and files
        // in the trash are one tap from being deleted for good. They stay in Unsorted instead.
        return placed
    }
}
