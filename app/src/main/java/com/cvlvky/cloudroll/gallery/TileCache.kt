package com.cvlvky.cloudroll.gallery

import androidx.compose.runtime.mutableStateMapOf
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.tg.toMedia
import dev.g000sha256.tdl.TdlResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Telegram's own message for each index row that is on screen or about to be: it holds the
 * thumbnail and the file to open. Read from TDLib's database on the phone a chat at a time, so a
 * screenful arrives in a few milliseconds; at most [MAX] are kept.
 */
object TileCache {
    private const val MAX = 3_000
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Tiles read this map, so each one redraws when its message arrives. Written on the main thread. */
    private val map = mutableStateMapOf<String, TgMedia>()
    private val order = ArrayDeque<String>()
    private val loading = HashSet<String>()
    private val prefetched = HashSet<Int>()

    operator fun get(key: String): TgMedia? = map[key]

    fun clear() {
        scope.launch(Dispatchers.Main) {
            map.clear()
            order.clear()
        }
        synchronized(loading) { loading.clear() }
        synchronized(prefetched) { prefetched.clear() }
    }

    /** Loads the messages for rows [from, to) of a view. */
    suspend fun ensure(rows: RowSet, from: Int, to: Int) {
        val a = from.coerceIn(0, rows.size)
        val b = to.coerceIn(a, rows.size)
        if (a >= b) return
        ensureKeys((a until b).map { rows.chatIds[it] to rows.msgIds[it] })
    }

    suspend fun ensureKeys(pairs: List<Pair<Long, Long>>) {
        val need = synchronized(loading) {
            pairs.filter { (c, m) ->
                val k = "$c:$m"
                !map.containsKey(k) && loading.add(k)
            }
        }
        if (need.isEmpty()) return
        try {
            val found = load(need)
            if (found.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    for (m in found) {
                        if (map.put(m.key, m) == null) order.addLast(m.key)
                    }
                    while (order.size > MAX) map.remove(order.removeFirst())
                }
            }
        } finally {
            synchronized(loading) { need.forEach { (c, m) -> loading.remove("$c:$m") } }
        }
    }

    /** The messages for these rows in the same order, leaving out any that are gone. */
    suspend fun resolve(pairs: List<Pair<Long, Long>>): List<TgMedia> {
        ensureKeys(pairs)
        val have = withContext(Dispatchers.Main) { pairs.mapNotNull { (c, m) -> map["$c:$m"] } }
        if (have.size == pairs.size) return have
        // Some fell out of the cache while loading (a very long list): read those directly.
        val missing = pairs.filter { (c, m) -> have.none { it.chatId == c && it.messageId == m } }
        val extra = load(missing).associateBy { it.key }
        val byKey = have.associateBy { it.key } + extra
        return pairs.mapNotNull { (c, m) -> byKey["$c:$m"] }
    }

    /** Starts small, low-priority thumbnail downloads for rows that will scroll into view next. */
    fun prefetch(rows: RowSet, from: Int, to: Int) {
        val a = from.coerceIn(0, rows.size)
        val b = to.coerceIn(a, rows.size)
        val ids = ArrayList<Int>()
        for (i in a until b) {
            val m = map[rows.key(i)] ?: continue
            val f = m.thumb ?: continue
            if (f.local.isDownloadingCompleted) continue
            val fresh = synchronized(prefetched) { prefetched.add(f.id) }
            if (fresh) ids += f.id
        }
        if (ids.isEmpty()) return
        scope.launch { ids.forEach { Tg.startDownload(it, priority = 1) } }
    }

    private suspend fun load(pairs: List<Pair<Long, Long>>): List<TgMedia> = coroutineScope {
        val c = Tg.client ?: return@coroutineScope emptyList()
        pairs.groupBy({ it.first }, { it.second }).flatMap { (chatId, ids) ->
            ids.chunked(100).map { chunk ->
                async(Dispatchers.IO) {
                    val r = c.getMessages(chatId = chatId, messageIds = chunk.toLongArray())
                    if (r !is TdlResult.Success) return@async emptyList<TgMedia>()
                    val got = ArrayList<TgMedia>()
                    val seen = HashSet<Long>()
                    for (msg in r.result.messages) {
                        if (msg == null) continue
                        seen += msg.id
                        msg.toMedia()?.let(got::add)
                    }
                    // Messages Telegram no longer has (deleted while the app was closed) leave the index.
                    if (Tg.online.value) {
                        val gone = chunk.filter { it !in seen }
                        if (gone.isNotEmpty() && gone.size < chunk.size) {
                            GalleryDb.remove(chatId, gone.toLongArray())
                            IndexSync.bump()
                        }
                    }
                    got
                }
            }
        }.awaitAll().flatten()
    }
}
