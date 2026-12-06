package com.cvlvky.cloudroll.player

import com.cvlvky.cloudroll.data.Db
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** One line of lyrics and when it starts, or 0 when the file has no timing. */
data class LyricLine(val timeMs: Long, val text: String)

/**
 * Lyrics: reading LRC, keeping them on the phone, and finding them when asked.
 *
 * Nothing is sent anywhere by itself. A search runs only when the listener taps "Search online",
 * and then only the title, artist and length are sent, never the audio file.
 */
object Lyrics {

    private val TIME = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    /** Reads LRC (or plain text, which comes back with time 0) into lines in order. */
    fun parse(text: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            val times = TIME.findAll(line).toList()
            val body = line.replace(TIME, "").trim()
            if (times.isEmpty()) {
                if (body.isNotEmpty()) out += LyricLine(0L, body)
            } else {
                times.forEach { m ->
                    val minutes = m.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = m.groupValues[2].toLongOrNull() ?: 0L
                    val fraction = m.groupValues[3]
                    val millis = when (fraction.length) {
                        0 -> 0L
                        1 -> fraction.toLong() * 100
                        2 -> fraction.toLong() * 10
                        else -> fraction.take(3).toLong()
                    }
                    out += LyricLine(minutes * 60_000 + seconds * 1_000 + millis, body)
                }
            }
        }
        return out.sortedBy { it.timeMs }
    }

    fun isSynced(lines: List<LyricLine>): Boolean = lines.count { it.timeMs > 0 } > 1

    /** The line being sung at [positionMs], or -1 before the first timed line. */
    fun lineAt(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var found = -1
        for (i in lines.indices) {
            val t = lines[i].timeMs
            // A line timed at 0:00 is a real first line, not an untimed one.
            if (t <= positionMs + 120) found = i
            if (t > positionMs + 120) break
        }
        return found
    }

    fun load(key: String): Pair<String, String>? = runCatching { Db.lyrics(key) }.getOrNull()

    fun save(key: String, text: String, source: String) {
        runCatching { Db.saveLyrics(key, text, source) }
    }

    fun delete(key: String) {
        runCatching { Db.deleteLyrics(key) }
    }

    /**
     * Looks a song up by title, artist and length on LRCLIB, a free public lyrics service.
     * Called only from an explicit tap in the UI. Returns the LRC text, or null when there is none.
     */
    suspend fun searchOnline(title: String, artist: String, durationSeconds: Int): String? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null
        val base = "https://lrclib.net/api/get?track_name=${enc(title)}&artist_name=${enc(artist)}"
        val url = if (durationSeconds > 0) "$base&duration=$durationSeconds" else base
        runCatching {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "CloudRoll (Telegram music player)")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (connection.responseCode != 200) return@runCatching null
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val synced = json.optString("syncedLyrics").takeIf { it.isNotBlank() }
                val plain = json.optString("plainLyrics").takeIf { it.isNotBlank() }
                synced ?: plain
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
