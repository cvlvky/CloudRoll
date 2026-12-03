package com.cvlvky.cloudroll.tg

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Media from several chats at once, merged newest first and read a page at a time. Each chat and
 * kind (songs, videos, files…) is read on its own, a page at a time, a few chats at once; a page
 * then takes the newest items across all of them, so the merged list is in the right order however
 * it is cut.
 *
 * [fetch] reads one page of one chat; [keep] drops items that don't belong (a document that is not
 * a video, say). A cursor of "" starts again from the newest. A chat Telegram won't show any more
 * (left, private, deleted) is skipped instead of stopping the whole list.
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

        /** The oldest date read so far, kept or not: nothing this source sends later is newer. */
        var oldest: Int? = null
    }

    private var sources = fresh()
    private val seen = HashSet<String>()
    private val gate = Semaphore(4)

    private fun fresh() = chatIds.distinct().flatMap { c -> filters.distinct().map { f -> Source(c, f) } }

    suspend fun page(cursor: String, size: Int = 40): Page {
        if (cursor.isEmpty()) {
            sources = fresh()
            seen.clear()
        }
        val out = ArrayList<TgMedia>(size)
        while (out.size < size) {
            // A source with nothing waiting must be read first, unless everything it can still send is
            // older than the newest item waiting elsewhere.
            val best = sources.filter { it.buffer.isNotEmpty() }.maxOfOrNull { it.buffer.first().date }
            val needed = sources.filter { s -> s.buffer.isEmpty() && !s.done && (best == null || s.oldest.let { it == null || it > best }) }
            if (needed.isNotEmpty()) {
                val error = fillAll(needed)
                if (error != null) {
                    // What is already here is shown; the rest is tried again on the next page.
                    if (out.isNotEmpty()) return Page(out, "more")
                    throw error
                }
                continue
            }
            val next = sources.filter { it.buffer.isNotEmpty() }.maxByOrNull { it.buffer.first().date } ?: break
            val item = next.buffer.removeFirst()
            // The same message can come from two kinds (a video sent as a file): once is enough.
            if (seen.add(item.key)) out += item
        }
        val more = sources.any { it.buffer.isNotEmpty() || !it.done }
        return Page(out, if (more) "more" else null)
    }

    /** Reads the next page of each of [list], four at a time. Returns the first error that should be shown. */
    private suspend fun fillAll(list: List<Source>): Exception? = coroutineScope {
        list.map { s ->
            async {
                gate.withPermit {
                    try {
                        fill(s)
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: TgError) {
                        // Telegram says no for this chat (but not "too many requests"): leave it out.
                        if (e.code in 400..499 && e.code != 429) {
                            s.done = true
                            null
                        } else {
                            e
                        }
                    } catch (e: Exception) {
                        e
                    }
                }
            }
        }.awaitAll().firstOrNull { it != null }
    }

    private suspend fun fill(s: Source) {
        val p = fetch(s.chatId, s.filter, s.cursor)
        p.items.minOfOrNull { it.date }?.let { d -> s.oldest = minOf(s.oldest ?: d, d) }
        p.items.filterTo(s.buffer, keep)
        val next = p.next
        if (next == null || next == s.cursor) s.done = true else s.cursor = next
    }
}
