package com.cvlvky.cloudroll.faces

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** A person: the faces grouped together, with the name you gave them. */
data class Person(val id: Long, val name: String, val hidden: Boolean, val photos: Int, val cover: Long)

/** One face found in a photo. Its box is in parts of the photo's width and height (0 to 1). */
data class FaceRow(
    val id: Long,
    val chatId: Long,
    val msgId: Long,
    val date: Int,
    val box: FloatArray,
    val quality: Float,
    val emb: FloatArray,
    val person: Long,
)

/** A person's running sum of faces, for comparing new faces. */
data class PersonSum(val id: Long, val sum: FloatArray, val count: Int, val named: Boolean, val locked: Boolean, val hidden: Boolean = false)

/**
 * faces.db: the faces found in your photos and the people they are grouped into. Everything stays
 * on the phone. Names, merges and "not this person" are yours; the rest can be found again.
 */
object FaceDb {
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
        helper = object : SQLiteOpenHelper(context.applicationContext, "faces.db", null, 1) {
            override fun onConfigure(db: SQLiteDatabase) {
                runCatching { db.enableWriteAheadLogging() }
            }

            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE faces (id INTEGER PRIMARY KEY AUTOINCREMENT, chat_id INTEGER NOT NULL, msg_id INTEGER NOT NULL, " +
                        "date INTEGER NOT NULL, l REAL NOT NULL, t REAL NOT NULL, r REAL NOT NULL, b REAL NOT NULL, " +
                        "quality REAL NOT NULL, emb BLOB NOT NULL, person INTEGER NOT NULL, crop INTEGER NOT NULL DEFAULT 0)",
                )
                db.execSQL("CREATE INDEX faces_person ON faces (person)")
                db.execSQL("CREATE INDEX faces_msg ON faces (chat_id, msg_id)")
                // locked: made by "not this person"; it takes no new faces and is never joined by itself.
                db.execSQL(
                    "CREATE TABLE people (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL DEFAULT '', " +
                        "hidden INTEGER NOT NULL DEFAULT 0, locked INTEGER NOT NULL DEFAULT 0, sum BLOB NOT NULL, " +
                        "count INTEGER NOT NULL, cover INTEGER NOT NULL DEFAULT 0, cover_quality REAL NOT NULL DEFAULT 0)",
                )
                db.execSQL("CREATE TABLE scanned (chat_id INTEGER NOT NULL, msg_id INTEGER NOT NULL, faces INTEGER NOT NULL, PRIMARY KEY (chat_id, msg_id)) WITHOUT ROWID")
                db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)")
            }

            // Later versions must keep people's names and merges.
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
    }

    private val db: SQLiteDatabase get() = helper.writableDatabase

    // ---- Photos looked at ----

    /** Of these photos, the ones already looked at. */
    fun scannedOf(keys: List<Pair<Long, Long>>): Set<Pair<Long, Long>> {
        if (keys.isEmpty()) return emptySet()
        val out = HashSet<Pair<Long, Long>>()
        for (chunk in keys.chunked(400)) {
            val where = chunk.joinToString(" OR ") { (c, m) -> "(chat_id = $c AND msg_id = $m)" }
            db.rawQuery("SELECT chat_id, msg_id FROM scanned WHERE $where", null).use { c ->
                while (c.moveToNext()) out += c.getLong(0) to c.getLong(1)
            }
        }
        return out
    }

    fun scannedCount(): Int = db.rawQuery("SELECT COUNT(*) FROM scanned", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun faceCount(): Int = db.rawQuery("SELECT COUNT(*) FROM faces", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /**
     * Saves what one photo gave: its faces, each already given a person, and the people's new sums.
     * All at once, so a photo is never half saved.
     */
    fun savePhoto(chatId: Long, msgId: Long, date: Int, faces: List<NewFace>): List<Long> {
        val d = db
        val ids = ArrayList<Long>()
        d.beginTransaction()
        try {
            for (f in faces) {
                ids += d.insert("faces", null, ContentValues().apply {
                    put("chat_id", chatId)
                    put("msg_id", msgId)
                    put("date", date)
                    put("l", f.box[0])
                    put("t", f.box[1])
                    put("r", f.box[2])
                    put("b", f.box[3])
                    put("quality", f.quality)
                    put("emb", FaceMath.toBytes(f.emb))
                    put("person", f.person)
                })
            }
            d.insertWithOnConflict("scanned", null, ContentValues().apply {
                put("chat_id", chatId)
                put("msg_id", msgId)
                put("faces", faces.size)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
        return ids
    }

    /** A face about to be saved, with the person it was given. */
    data class NewFace(val box: FloatArray, val quality: Float, val emb: FloatArray, val person: Long)

    // ---- People ----

    /** Runs [block] as one change: all of it is saved, or none. */
    fun <T> tx(block: () -> T): T {
        val d = db
        d.beginTransaction()
        try {
            val r = block()
            d.setTransactionSuccessful()
            return r
        } finally {
            d.endTransaction()
        }
    }

    /** A small picture of this face was saved (faces/<id>.jpg). */
    fun markCrop(faceId: Long) {
        db.execSQL("UPDATE faces SET crop = 1 WHERE id = ?", arrayOf<Any>(faceId))
    }

    fun cropCount(person: Long): Int =
        db.rawQuery("SELECT COUNT(*) FROM faces WHERE person = ? AND crop = 1", arrayOf(person.toString())).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** The best face of a person that has a picture saved, as (face id, quality), or null. */
    fun bestCrop(person: Long): Pair<Long, Float>? =
        db.rawQuery("SELECT id, quality FROM faces WHERE person = ? AND crop = 1 ORDER BY quality DESC LIMIT 1", arrayOf(person.toString()))
            .use { c -> if (c.moveToFirst()) c.getLong(0) to c.getFloat(1) else null }

    fun newPerson(sum: FloatArray, count: Int, locked: Boolean = false): Long =
        db.insert("people", null, ContentValues().apply {
            put("sum", FaceMath.toBytes(sum))
            put("count", count)
            put("locked", if (locked) 1 else 0)
        })

    fun saveSum(id: Long, sum: FloatArray, count: Int) {
        db.update("people", ContentValues().apply {
            put("sum", FaceMath.toBytes(sum))
            put("count", count)
        }, "id = ?", arrayOf(id.toString()))
    }

    fun sums(): List<PersonSum> {
        val out = ArrayList<PersonSum>()
        db.rawQuery("SELECT id, sum, count, name, locked, hidden FROM people WHERE count > 0", null).use { c ->
            while (c.moveToNext()) {
                out += PersonSum(c.getLong(0), FaceMath.fromBytes(c.getBlob(1)), c.getInt(2), c.getString(3).isNotBlank(), c.getInt(4) != 0, c.getInt(5) != 0)
            }
        }
        return out
    }

    fun setCover(id: Long, faceId: Long, quality: Float) {
        db.update("people", ContentValues().apply {
            put("cover", faceId)
            put("cover_quality", quality)
        }, "id = ?", arrayOf(id.toString()))
    }

    fun coverQuality(id: Long): Float =
        db.rawQuery("SELECT cover_quality FROM people WHERE id = ?", arrayOf(id.toString())).use { c -> if (c.moveToFirst()) c.getFloat(0) else 0f }

    /** "AND f.chat_id NOT IN (…)" for chats left out (hidden ones); numbers only. */
    private fun notIn(chats: Collection<Long>): String = if (chats.isEmpty()) "" else " AND f.chat_id NOT IN (${chats.joinToString(",")})"

    /**
     * People in at least [minPhotos] photos, named ones first, then the ones in most photos, counting
     * only photos outside [exclude] chats. The number is written into the query: SQLite would compare
     * a bound "2" as text, and never match.
     */
    fun people(minPhotos: Int = 2, includeHidden: Boolean = true, exclude: Collection<Long> = emptyList()): List<Person> {
        val out = ArrayList<Person>()
        // The picture too must come from a chat that is shown: the one chosen, else the best other.
        val cover = if (exclude.isEmpty()) {
            "p.cover"
        } else {
            val ids = exclude.joinToString(",")
            "COALESCE((SELECT c.id FROM faces c WHERE c.id = p.cover AND c.chat_id NOT IN ($ids)), " +
                "(SELECT c.id FROM faces c WHERE c.person = p.id AND c.crop = 1 AND c.chat_id NOT IN ($ids) ORDER BY c.quality DESC LIMIT 1), 0)"
        }
        db.rawQuery(
            "SELECT p.id, p.name, p.hidden, COUNT(DISTINCT f.chat_id || ':' || f.msg_id) AS n, $cover FROM people p " +
                "JOIN faces f ON f.person = p.id WHERE 1 = 1${notIn(exclude)} GROUP BY p.id HAVING n >= $minPhotos " +
                "ORDER BY (p.name = '') ASC, n DESC, p.id ASC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val p = Person(c.getLong(0), c.getString(1), c.getInt(2) != 0, c.getInt(3), c.getLong(4))
                if (includeHidden || !p.hidden) out += p
            }
        }
        return out
    }

    fun person(id: Long, exclude: Collection<Long> = emptyList()): Person? = people(minPhotos = 1, exclude = exclude).firstOrNull { it.id == id }

    /** The photos a person is in, newest first, as (chat, message, date), leaving out [exclude] chats. */
    fun photosOf(person: Long, exclude: Collection<Long> = emptyList()): List<Triple<Long, Long, Int>> {
        val out = ArrayList<Triple<Long, Long, Int>>()
        db.rawQuery(
            "SELECT DISTINCT chat_id, msg_id, date FROM faces f WHERE person = ?${notIn(exclude)} ORDER BY date DESC, msg_id DESC",
            arrayOf(person.toString()),
        ).use { c ->
            while (c.moveToNext()) out += Triple(c.getLong(0), c.getLong(1), c.getInt(2))
        }
        return out
    }

    /**
     * The people in one photo, for the viewer: not hidden, in at least two photos, each with the face
     * picture to show (this photo's face when it has one, else the person's picture).
     */
    fun peopleIn(chatId: Long, msgId: Long): List<Person> {
        val out = ArrayList<Person>()
        db.rawQuery(
            "SELECT p.id, p.name, p.hidden, (SELECT COUNT(DISTINCT f2.chat_id || ':' || f2.msg_id) FROM faces f2 WHERE f2.person = p.id) AS n, " +
                "CASE WHEN f.crop = 1 THEN f.id ELSE p.cover END FROM faces f JOIN people p ON p.id = f.person " +
                "WHERE f.chat_id = $chatId AND f.msg_id = $msgId AND p.hidden = 0 ORDER BY (p.name = '') ASC, f.l ASC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val person = Person(c.getLong(0), c.getString(1), c.getInt(2) != 0, c.getInt(3), c.getLong(4))
                if (person.photos >= 2 && out.none { it.id == person.id }) out += person
            }
        }
        return out
    }

    fun facesOf(person: Long): List<FaceRow> = faces("person = ?", arrayOf(person.toString()))

    fun face(id: Long): FaceRow? = faces("id = ?", arrayOf(id.toString())).firstOrNull()

    private fun faces(where: String, args: Array<String>): List<FaceRow> {
        val out = ArrayList<FaceRow>()
        db.rawQuery("SELECT id, chat_id, msg_id, date, l, t, r, b, quality, emb, person FROM faces WHERE $where", args).use { c ->
            while (c.moveToNext()) {
                out += FaceRow(
                    c.getLong(0), c.getLong(1), c.getLong(2), c.getInt(3),
                    floatArrayOf(c.getFloat(4), c.getFloat(5), c.getFloat(6), c.getFloat(7)),
                    c.getFloat(8), FaceMath.fromBytes(c.getBlob(9)), c.getLong(10),
                )
            }
        }
        return out
    }

    fun rename(id: Long, name: String) {
        db.update("people", ContentValues().apply { put("name", name.trim().take(60)) }, "id = ?", arrayOf(id.toString()))
    }

    fun setHidden(id: Long, hidden: Boolean) {
        db.update("people", ContentValues().apply { put("hidden", if (hidden) 1 else 0) }, "id = ?", arrayOf(id.toString()))
    }

    /** [from]'s faces become [into]'s; [from] goes. The sums are added. Nothing happens if either is gone. */
    fun merge(into: Long, from: Long) {
        if (into == from || sumOf(into) == null || sumOf(from) == null) return
        val d = db
        d.beginTransaction()
        try {
            val a = sumOf(into)
            val b = sumOf(from)
            if (a != null && b != null) {
                FaceMath.add(a.first, b.first)
                saveSum(into, a.first, a.second + b.second)
            }
            d.execSQL("UPDATE faces SET person = ? WHERE person = ?", arrayOf<Any>(into, from))
            // The better picture of the two stays.
            d.rawQuery("SELECT cover, cover_quality FROM people WHERE id = ?", arrayOf(from.toString())).use { c ->
                if (c.moveToFirst() && c.getFloat(1) > coverQuality(into)) setCover(into, c.getLong(0), c.getFloat(1))
            }
            d.delete("people", "id = ?", arrayOf(from.toString()))
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    private fun sumOf(id: Long): Pair<FloatArray, Int>? =
        db.rawQuery("SELECT sum, count FROM people WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) FaceMath.fromBytes(c.getBlob(0)) to c.getInt(1) else null
        }

    /**
     * "Not this person": the faces of [person] in one photo move to a person of their own, who
     * takes no new faces by itself. Returns the new person's id, or 0 when there was nothing to move.
     */
    fun removeFromPhoto(person: Long, chatId: Long, msgId: Long): Long {
        val moving = faces("person = ? AND chat_id = ? AND msg_id = ?", arrayOf(person.toString(), chatId.toString(), msgId.toString()))
        if (moving.isEmpty()) return 0
        val d = db
        d.beginTransaction()
        try {
            val sum = FloatArray(FaceMath.DIM)
            moving.forEach { FaceMath.add(sum, it.emb) }
            val fresh = newPerson(sum, moving.size, locked = true)
            for (f in moving) d.execSQL("UPDATE faces SET person = ? WHERE id = ?", arrayOf<Any>(fresh, f.id))
            sumOf(person)?.let { (s, n) ->
                moving.forEach { FaceMath.subtract(s, it.emb) }
                saveSum(person, s, (n - moving.size).coerceAtLeast(0))
            }
            // Pictures follow their faces: each side gets its best one.
            bestCrop(fresh)?.let { (f, q) -> setCover(fresh, f, q) }
            val best = bestCrop(person)
            if (best != null) setCover(person, best.first, best.second) else setCover(person, 0, 0f)
            d.setTransactionSuccessful()
            return fresh
        } finally {
            d.endTransaction()
        }
    }

    // ---- Messages deleted in Telegram ----

    private fun msgIn(ids: LongArray): String = ids.joinToString(",")

    /** True when any of these messages has faces. */
    fun hasFaces(chatId: Long, msgIds: LongArray): Boolean {
        if (msgIds.isEmpty()) return false
        return db.rawQuery("SELECT 1 FROM faces WHERE chat_id = $chatId AND msg_id IN (${msgIn(msgIds)}) LIMIT 1", null).use { it.moveToFirst() }
    }

    /** Forgets that these messages were looked at (they have no faces). */
    fun forgetScanned(chatId: Long, msgIds: LongArray) {
        if (msgIds.isEmpty()) return
        db.execSQL("DELETE FROM scanned WHERE chat_id = $chatId AND msg_id IN (${msgIn(msgIds)})")
    }

    /**
     * These messages are gone: their faces leave their people (sums and pictures follow), and they
     * are forgotten. Returns the ids of the faces removed, so their picture files can go too.
     */
    fun removeMessages(chatId: Long, msgIds: LongArray): List<Long> {
        if (msgIds.isEmpty()) return emptyList()
        val gone = faces("chat_id = $chatId AND msg_id IN (${msgIn(msgIds)})", emptyArray())
        val d = db
        d.beginTransaction()
        try {
            for ((person, list) in gone.groupBy { it.person }) {
                sumOf(person)?.let { (s, n) ->
                    list.forEach { FaceMath.subtract(s, it.emb) }
                    saveSum(person, s, (n - list.size).coerceAtLeast(0))
                }
            }
            d.execSQL("DELETE FROM faces WHERE chat_id = $chatId AND msg_id IN (${msgIn(msgIds)})")
            d.execSQL("DELETE FROM scanned WHERE chat_id = $chatId AND msg_id IN (${msgIn(msgIds)})")
            // A person whose picture was one of these gets their best other one.
            val removed = gone.mapTo(HashSet()) { it.id }
            for (person in gone.mapTo(HashSet()) { it.person }) {
                val cover = d.rawQuery("SELECT cover FROM people WHERE id = ?", arrayOf(person.toString())).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
                if (cover in removed) {
                    val best = bestCrop(person)
                    if (best != null) setCover(person, best.first, best.second) else setCover(person, 0, 0f)
                }
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
        return gone.map { it.id }
    }

    // ---- Small settings and clearing ----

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

    /** Everything goes: faces, people, names, what was looked at. */
    fun clearAll() {
        db.execSQL("DELETE FROM faces")
        db.execSQL("DELETE FROM people")
        db.execSQL("DELETE FROM scanned")
        db.execSQL("DELETE FROM meta")
        runCatching { db.execSQL("VACUUM") }
    }
}
