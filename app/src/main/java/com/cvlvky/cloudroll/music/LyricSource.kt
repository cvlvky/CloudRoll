package com.cvlvky.cloudroll.music

import android.content.Context
import android.util.Log
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import dev.g000sha256.tdl.TdlResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The words of the song playing, for the player's lyrics view.
 *
 * The song's own tags come first, because they are exact and work offline. When a file carries no
 * words, LRCLIB is asked instead: a free, open lyrics database with no key, the same source the
 * open-source players Gramophone and Auxio use. Nothing is uploaded: only the title, artist and
 * length are sent, and only when you open the lyrics.
 */
object LyricSource {
    private const val TAG = "LyricSource"
    private const val PREFIX = 512L * 1024
    private const val USER_AGENT = "CloudRoll/1.0 (https://github.com/cvlvky/CloudRoll)"

    /** What the lyrics view is doing for the song playing. */
    data class State(
        val key: String = "",
        val lyrics: Lyrics? = null,
        val loading: Boolean = false,
        /** Said under the words when there are none ("No lyrics found"). */
        val note: String = "",
        /** "file" or "lrclib", for the small credit line. */
        val from: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** Lyrics already looked up this run, including the songs that have none (null). */
    private val cache = HashMap<String, Pair<Lyrics?, String>>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    /** Stops looking (the player closed, or another song started). */
    fun forget() {
        job?.cancel()
        job = null
        _state.value = State()
    }

    /** Finds the words of [m]: from its tags first, then from LRCLIB. */
    fun load(ctx: Context, m: TgMedia) {
        val key = m.key
        cache[key]?.let {
            _state.value = State(key, it.first, false, if (it.first == null) "No lyrics found for this song" else "", it.second)
            return
        }
        if (_state.value.key == key && _state.value.loading) return
        job?.cancel()
        _state.value = State(key, null, true)
        job = scope.launch {
            val found = withContext(Dispatchers.IO) { find(m) }
            cache[key] = found
            if (_state.value.key == key) {
                _state.value = State(
                    key = key,
                    lyrics = found.first,
                    loading = false,
                    note = if (found.first == null) "No lyrics found for this song" else "",
                    from = found.second,
                )
            }
        }
    }

    private suspend fun find(m: TgMedia): Pair<Lyrics?, String> {
        val fromFile = runCatching { TagReader.lyrics(prefixOf(m)) }.getOrNull().orEmpty()
        if (fromFile.isNotBlank()) {
            Lyrics.parse(fromFile)?.let { return it to "file" }
        }
        val online = runCatching { fromLrclib(m) }.getOrNull()
        if (online != null) return online to "lrclib"
        return null to ""
    }

    /** The first bytes of the song, from the phone when it is there, else downloaded and removed again. */
    private suspend fun prefixOf(m: TgMedia): ByteArray {
        val local = m.file.local
        if (local.isDownloadingCompleted && local.path.isNotEmpty()) {
            readPrefixFile(local.path)?.let { return it }
        }
        val c = Tg.client ?: return ByteArray(0)
        val f = (c.downloadFile(fileId = m.file.id, priority = 1, offset = 0L, limit = PREFIX, synchronous = true) as? TdlResult.Success)?.result
            ?: return ByteArray(0)
        return try {
            if (f.local.path.isEmpty()) ByteArray(0) else readPrefixFile(f.local.path) ?: ByteArray(0)
        } finally {
            if (!f.local.isDownloadingCompleted) runCatching { c.deleteFile(fileId = m.file.id) }
        }
    }

    private fun readPrefixFile(path: String): ByteArray? = try {
        RandomAccessFile(path, "r").use { r ->
            val n = minOf(r.length(), PREFIX).toInt()
            val buf = ByteArray(n)
            r.readFully(buf)
            buf
        }
    } catch (e: Exception) {
        null
    }

    // ---- LRCLIB ----

    private fun fromLrclib(m: TgMedia): Lyrics? {
        val title = m.title.ifBlank { m.fileName.substringBeforeLast('.') }.trim()
        if (title.isEmpty()) return null
        val artist = m.performer.trim()
        val exact = buildString {
            append("https://lrclib.net/api/get?track_name=").append(enc(title))
            if (artist.isNotEmpty()) append("&artist_name=").append(enc(artist))
            if (m.duration > 0) append("&duration=").append(m.duration)
        }
        objectFrom(exact)?.let { o -> lyricsIn(o)?.let { return it } }
        val search = buildString {
            append("https://lrclib.net/api/search?track_name=").append(enc(title))
            if (artist.isNotEmpty()) append("&artist_name=").append(enc(artist))
        }
        val list = arrayFrom(search) ?: return null
        // The result closest to this song's length that has words.
        var best: Lyrics? = null
        var bestGap = Long.MAX_VALUE
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val words = lyricsIn(o) ?: continue
            val gap = if (m.duration > 0) kotlin.math.abs(o.optInt("duration", 0) - m.duration).toLong() else 0L
            if (gap < bestGap) {
                bestGap = gap
                best = words
            }
        }
        return best
    }

    /** The words of one LRCLIB answer: the timed ones when it has them. */
    private fun lyricsIn(o: JSONObject): Lyrics? {
        val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() }
        val plain = o.optString("plainLyrics").takeIf { it.isNotBlank() }
        return Lyrics.parse(synced ?: plain ?: return null)
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 8_000
        c.setRequestProperty("User-Agent", USER_AGENT)
        c.setRequestProperty("Accept", "application/json")
        try {
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        Log.w(TAG, "Lyrics lookup failed", e)
        null
    }

    private fun objectFrom(url: String): JSONObject? = try {
        get(url)?.let { JSONObject(it) }
    } catch (e: Exception) {
        null
    }

    private fun arrayFrom(url: String): JSONArray? = try {
        get(url)?.let { JSONArray(it) }
    } catch (e: Exception) {
        null
    }
}
