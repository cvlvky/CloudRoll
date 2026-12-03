package com.cvlvky.cloudroll.gallery

import android.util.Log
import com.cvlvky.cloudroll.tg.Tg
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.SearchMessagesFilter
import dev.g000sha256.tdl.dto.SearchMessagesFilterPhoto
import dev.g000sha256.tdl.dto.SearchMessagesFilterVideo
import kotlinx.coroutines.CoroutineExceptionHandler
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

/**
 * How many photos and videos each chat has on Telegram, so the chat chooser and Albums can show
 * every chat, not only the ones the index has reached. Telegram is asked one chat at a time, chats
 * on screen first, and each answer is kept for a day.
 */
object ChatCounts {
    const val FRESH_MS = 24 * 60 * 60_000L
    private const val TAG = "ChatCounts"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.w(TAG, "Counting failed", e) })
    private val _counts = MutableStateFlow<Map<Long, ChatCount>>(emptyMap())
    val counts: StateFlow<Map<Long, ChatCount>> = _counts

    private val queue = ArrayDeque<Long>()
    private val queued = HashSet<Long>()
    private var job: Job? = null

    @Volatile
    private var loaded = false

    /** True when the count is missing or more than a day old. */
    fun stale(c: ChatCount?, now: Long): Boolean = c == null || now - c.checked > FRESH_MS || now < c.checked

    /**
     * Counts these chats (in this order) when their count is missing or old. [first] puts them ahead
     * of chats already waiting, for the rows on screen.
     */
    fun want(chatIds: List<Long>, first: Boolean = false) {
        if (chatIds.isEmpty() || !GalleryDb.ready || !IndexSync.usable()) return
        val now = System.currentTimeMillis()
        val have = _counts.value
        val need = if (loaded) chatIds.filter { stale(have[it], now) } else chatIds
        if (need.isEmpty()) return
        synchronized(queue) {
            if (first) {
                for (id in need.asReversed()) {
                    if (queued.contains(id)) queue.remove(id) else queued.add(id)
                    queue.addFirst(id)
                }
            } else {
                for (id in need) if (queued.add(id)) queue.addLast(id)
            }
            if (job?.isActive != true) job = scope.launch { drain() }
        }
    }

    private suspend fun drain() {
        if (!loaded) {
            _counts.value = runCatching { GalleryDb.chatCounts() }.getOrDefault(emptyMap()) + _counts.value
            loaded = true
        }
        while (currentCoroutineContext().isActive) {
            val id = synchronized(queue) {
                val next = queue.removeFirstOrNull()
                if (next != null) queued.remove(next)
                next
            } ?: break
            val now = System.currentTimeMillis()
            if (!stale(_counts.value[id], now)) continue
            if (!IndexSync.usable()) break
            val c = Tg.client ?: break
            val photos = count(c, id, SearchMessagesFilterPhoto())
            val videos = count(c, id, SearchMessagesFilterVideo())
            // Signed out or into another account while asking: the answer belongs to no one now.
            if (!IndexSync.usable() || Tg.client !== c) break
            // A chat Telegram won't count (a secret chat, or one you left) is remembered as unknown (-1)
            // and asked again in an hour.
            val cc = if (photos == null || videos == null) {
                ChatCount(photos ?: -1, videos ?: -1, now - FRESH_MS + 60 * 60_000L)
            } else {
                ChatCount(photos, videos, now)
            }
            runCatching { GalleryDb.saveChatCount(id, cc) }
            _counts.update { it + (id to cc) }
            delay(250)
        }
    }

    private suspend fun count(c: TdlClient, chatId: Long, filter: SearchMessagesFilter): Int? {
        repeat(3) {
            when (val r = c.getChatMessageCount(chatId = chatId, topicId = null, filter = filter, returnLocal = false)) {
                is TdlResult.Success -> return r.result.count.coerceAtLeast(0)
                is TdlResult.Failure -> {
                    val wait = GalleryWords.floodWaitSeconds(r.message) ?: return null
                    delay((wait + 1) * 1000L)
                }
            }
        }
        return null
    }

    /** The index was emptied (another account, or Rebuild): the counts go with it. */
    fun clear() {
        synchronized(queue) {
            job?.cancel()
            job = null
            queue.clear()
            queued.clear()
        }
        _counts.value = emptyMap()
        loaded = false
    }
}

/** The best count known for a chat: the larger of what the index holds and what Telegram said. */
object BestCount {
    fun of(indexed: AlbumRow?, server: ChatCount?): Pair<Int, Int> {
        val p = maxOf(indexed?.photos ?: 0, server?.photos ?: 0)
        val v = maxOf(indexed?.videos ?: 0, server?.videos ?: 0)
        return p to v
    }

    /** True when the chat is known to have photos or videos. */
    fun hasMedia(indexed: AlbumRow?, server: ChatCount?): Boolean = of(indexed, server).let { it.first + it.second > 0 }

    /** True when nothing is known yet (not indexed, not counted). */
    fun unknown(indexed: AlbumRow?, server: ChatCount?): Boolean = indexed == null && (server == null || server.photos < 0 && server.videos < 0)

    /** True when Telegram was asked and couldn't say. */
    fun failed(indexed: AlbumRow?, server: ChatCount?): Boolean = indexed == null && server != null && server.photos < 0 && server.videos < 0
}
