package com.cvlvky.cloudroll.tg

/**
 * Media from several chats at once, merged newest first and read a page at a time. Each chat and
 * kind (songs, videos, files…) is read on its own, 60 messages at a time; a page then takes the
 * newest items across all of them, so the merged list is in the right order however it is cut.
 *
 * [fetch] reads one page of one chat; [keep] drops items that don't belong (a document that is not
 * a video, say). A cursor of "" starts again from the newest.
 */
class MultiChatLoader(
    private val chatIds: List<Long>,
    private val filters: List<MediaFilter>,
    private val keep: (TgMedia) -> Boolean = { true },
    private val fetch: suspend (chatId: Long, filter: MediaFilter, cursor: String) -> Page,
) {
    private class Source(val chatId: Long, val filter: MediaFilter) {
        val buffer = ArrayDeque<TgMedia>()
        var cursor = ""
        var done = false
    }

    private var sources = fresh()
    private val seen = HashSet<String>()

    private fun fresh() = chatIds.distinct().flatMap { c -> filters.distinct().map { f -> Source(c, f) } }

    suspend fun page(cursor: String, size: Int = 40): Page {
        if (cursor.isEmpty()) {
            sources = fresh()
            seen.clear()
        }
        val out = ArrayList<TgMedia>(size)
        while (out.size < size) {
            for (s in sources) if (s.buffer.isEmpty() && !s.done) fill(s)
            // Compare only when every source that may have more has something waiting, or an older
            // item of one chat could come before a newer one of another.
            if (sources.any { it.buffer.isEmpty() && !it.done }) continue
            val next = sources.filter { it.buffer.isNotEmpty() }.maxByOrNull { it.buffer.first().date } ?: break
            val item = next.buffer.removeFirst()
            // The same message can come from two kinds (a video sent as a file): once is enough.
            if (seen.add(item.key)) out += item
        }
        val more = sources.any { it.buffer.isNotEmpty() || !it.done }
        return Page(out, if (more) "more" else null)
    }

    private suspend fun fill(s: Source) {
        val p = fetch(s.chatId, s.filter, s.cursor)
        p.items.filterTo(s.buffer, keep)
        val next = p.next
        if (next == null || next == s.cursor) s.done = true else s.cursor = next
    }
}
