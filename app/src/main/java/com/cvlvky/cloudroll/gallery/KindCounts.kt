package com.cvlvky.cloudroll.gallery

import android.util.Log
import com.cvlvky.cloudroll.tg.Tg
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.SearchMessagesFilter
import dev.g000sha256.tdl.dto.SearchMessagesFilterAudio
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
 * How many songs (or videos) each chat has, for the Music and Video songs chat choosers. Telegram is
 * asked one chat at a time, chats on screen first; each answer is kept for a day. -1 means Telegram
 * couldn't say (asked again in an hour).
 */
class KindCounts(private val kind: String, private val filter: () -> SearchMessagesFilter) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.w("KindCounts", "Counting failed", e) })
    private val _counts = MutableStateFlow<Map<Long, KindCount>>(emptyMap())
    val counts: StateFlow<Map<Long, KindCount>> = _counts

    private val queue = ArrayDeque<Long>()
    private val queued = HashSet<Long>()
    private var job: Job? = null

    @Volatile
    private var loaded = false

    fun want(chatIds: List<Long>, first: Boolean = false) {
        if (chatIds.isEmpty() || !GalleryDb.ready || !IndexSync.usable()) return
        val now = System.currentTimeMillis()
        val have = _counts.value
        val need = if (loaded) chatIds.filter { KindCount.stale(have[it], now) } else chatIds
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
            _counts.value = runCatching { GalleryDb.kindCounts(kind) }.getOrDefault(emptyMap()) + _counts.value
            loaded = true
        }
        while (currentCoroutineContext().isActive) {
            val id = synchronized(queue) {
                val next = queue.removeFirstOrNull()
                if (next != null) queued.remove(next)
                next
            } ?: break
            val now = System.currentTimeMillis()
            if (!KindCount.stale(_counts.value[id], now)) continue
            if (!IndexSync.usable()) break
            val c = Tg.client ?: break
            var n: Int? = null
            for (attempt in 0 until 3) {
                when (val r = c.getChatMessageCount(chatId = id, topicId = null, filter = filter(), returnLocal = false)) {
                    is TdlResult.Success -> {
                        n = r.result.count.coerceAtLeast(0)
                        break
                    }
                    is TdlResult.Failure -> {
                        val wait = GalleryWords.floodWaitSeconds(r.message) ?: break
                        delay((wait + 1) * 1000L)
                    }
                }
            }
            if (!IndexSync.usable() || Tg.client !== c) break
            val kc = if (n == null) KindCount(-1, now - ChatCounts.FRESH_MS + 60 * 60_000L) else KindCount(n, now)
            runCatching { GalleryDb.saveKindCount(kind, id, kc) }
            _counts.update { it + (id to kc) }
            delay(250)
        }
    }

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

    companion object {
        /** Songs, for Music. */
        val songs = KindCounts("audio") { SearchMessagesFilterAudio() }

        /** Videos, for Video songs. */
        val videos = KindCounts("video") { SearchMessagesFilterVideo() }

        fun clearAll() {
            songs.clear()
            videos.clear()
        }
    }
}

/** One chat's count of one kind, and when it was asked (milliseconds). */
data class KindCount(val count: Int, val checked: Long) {
    companion object {
        fun stale(c: KindCount?, now: Long): Boolean = c == null || now - c.checked > ChatCounts.FRESH_MS || now < c.checked
    }
}
