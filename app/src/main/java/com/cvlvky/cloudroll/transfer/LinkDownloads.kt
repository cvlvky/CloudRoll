package com.cvlvky.cloudroll.transfer

import android.content.Context
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.GalleryWords
import com.cvlvky.cloudroll.saved.SplitFiles
import com.cvlvky.cloudroll.saved.TgLink
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.tg.orNull
import com.cvlvky.cloudroll.tg.toMedia
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Downloads from pasted Telegram links (like t.me/channel/123): one file per link, or every file
 * between two links of the same chat. Pieces of a split file (Film.mkv.001, .002…) found together
 * are joined into one file.
 */
object LinkDownloads {
    const val MAX_RANGE = 500

    /** What the links point to: files to save one by one, split files to join, and what went wrong. */
    data class Found(
        val singles: List<TgMedia> = emptyList(),
        /** Joined name to its pieces, in order. */
        val joined: Map<String, List<TgMedia>> = emptyMap(),
        val problems: List<String> = emptyList(),
        /** Messages looked at that had no file (text, polls…). */
        val withoutFile: Int = 0,
        /** Files in chats that don't allow saving. */
        val blocked: Int = 0,
    ) {
        val files get() = singles.size + joined.size
        val bytes get() = singles.sumOf { it.size } + joined.values.sumOf { list -> list.sumOf { it.size } }
    }

    /** Splits found media into single files and complete split sets (when joining is on). */
    fun arrange(media: List<TgMedia>, join: Boolean): Pair<List<TgMedia>, Map<String, List<TgMedia>>> {
        val unique = media.distinctBy { it.chatId to it.messageId }
        if (!join) return unique to emptyMap()
        val groups = SplitFiles.groups(unique.map { it.fileName })
        val used = HashSet<Int>()
        val joined = LinkedHashMap<String, List<TgMedia>>()
        for ((name, idx) in groups) {
            joined[name] = idx.map { unique[it] }
            used += idx
        }
        return unique.filterIndexed { i, _ -> i !in used } to joined
    }

    private suspend fun <T> retrying(call: suspend () -> TdlResult<T>): TdlResult<T> {
        var r = call()
        repeat(3) {
            val f = r as? TdlResult.Failure ?: return r
            val wait = GalleryWords.floodWaitSeconds(f.message) ?: return r
            delay((wait + 1) * 1000L)
            r = call()
        }
        return r
    }

    /**
     * Finds the files behind the links in [text]. With [range], the first and last links must be from
     * one chat, and every message between them is looked at (at most [MAX_RANGE]).
     */
    suspend fun resolve(text: String, range: Boolean, progress: (String) -> Unit = {}): Found = withContext(Dispatchers.IO) {
        val c = Tg.client ?: return@withContext Found(problems = listOf("Telegram isn't connected yet. Try again in a moment."))
        val links = TgLink.all(text)
        if (links.isEmpty()) {
            return@withContext Found(problems = listOf("No message links found. Copy a link from a message in Telegram (Copy Link); it looks like t.me/channel/123."))
        }
        val problems = ArrayList<String>()
        val messages = ArrayList<Message>()
        if (range) {
            val a = links.first()
            val b = links.last()
            if (links.size < 2) {
                return@withContext Found(problems = listOf("For a range, paste two links: the first and the last message."))
            }
            if (!a.sameChat(b)) {
                return@withContext Found(problems = listOf("The first and last links are from different chats."))
            }
            val info = retrying { c.getMessageLinkInfo(url = a.url()) }
            val chatId = info.orNull()?.chatId ?: 0L
            if (chatId == 0L) {
                return@withContext Found(problems = listOf("Couldn't open ${a.url()}. Join the chat first, or check the link."))
            }
            val ids = TgLink.range(a, b, MAX_RANGE)
            if (maxOf(a.message, b.message) - minOf(a.message, b.message) + 1 > MAX_RANGE) {
                problems += "Only the first $MAX_RANGE messages of the range are looked at."
            }
            for ((k, chunk) in ids.chunked(100).withIndex()) {
                progress("Reading messages ${k * 100 + 1}–${k * 100 + chunk.size} of ${ids.size}…")
                val r = retrying { c.getMessages(chatId = chatId, messageIds = chunk.map { TgLink.tdlibId(it) }.toLongArray()) }
                if (r is TdlResult.Success) messages += r.result.messages.filterNotNull() else problems += "Some messages couldn't be read."
                delay(150)
            }
        } else {
            for ((i, link) in links.withIndex()) {
                progress("Opening link ${i + 1} of ${links.size}…")
                val r = retrying { c.getMessageLinkInfo(url = link.url()) }
                val m = r.orNull()?.message
                if (m == null) problems += "Couldn't open ${link.url()}" else messages += m
                delay(150)
            }
        }
        val media = messages.mapNotNull { it.toMedia() }
        val allowed = media.filter { it.canSave }
        val (singles, joined) = arrange(allowed, Prefs.joinParts.value)
        Found(singles, joined, problems.distinct(), messages.size - media.size, media.size - allowed.size)
    }

    /** Puts what was found into the save queue; files go to Pictures, Movies, Music or Download under CloudRoll. */
    fun start(ctx: Context, found: Found) {
        found.singles.groupBy { it.chatId }.forEach { (chatId, list) ->
            SaveEngine.enqueue(ctx, list.filter { it.canSave }, Tg.chatTitle(chatId), fromLinks = true)
        }
        found.joined.forEach { (name, parts) -> SaveEngine.enqueueJoined(ctx, parts, name, Tg.chatTitle(parts.first().chatId)) }
    }
}
