package com.cvlvky.cloudroll.player

import com.cvlvky.cloudroll.data.Prefs

/**
 * Subtitle files picked from a chat, remembered per video so the same one comes back next time.
 * Kept in one small setting string set: a subtitle choice is a preference, not a document.
 */
object Subtitles {
    data class Entry(
        val key: String,
        val chatId: Long,
        val messageId: Long,
        val mime: String,
        val name: String,
    )

    private const val MAX = 200

    fun find(key: String): Entry? =
        Prefs.subtitleFiles.value.asSequence().mapNotNull(::decode).firstOrNull { it.key == key }

    fun remember(entry: Entry) {
        val kept = Prefs.subtitleFiles.value.filterNot { decode(it)?.key == entry.key }
        Prefs.subtitleFiles.value = (kept + encode(entry)).takeLast(MAX).toSet()
    }

    fun forget(key: String) {
        Prefs.subtitleFiles.value = Prefs.subtitleFiles.value.filterNot { decode(it)?.key == key }.toSet()
    }

    /** The MIME type Media3 needs for a subtitle file, from its name. */
    fun mimeOf(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "vtt" -> "text/vtt"
        "ass", "ssa" -> "text/x-ssa"
        else -> "application/x-subrip"
    }

    private fun encode(e: Entry) = listOf(e.key, e.chatId.toString(), e.messageId.toString(), e.mime, e.name).joinToString("|")

    private fun decode(s: String): Entry? {
        val p = s.split('|', limit = 5)
        if (p.size < 5) return null
        val chat = p[1].toLongOrNull() ?: return null
        val msg = p[2].toLongOrNull() ?: return null
        if (p[0].isBlank() || p[3].isBlank()) return null
        return Entry(p[0], chat, msg, p[3], p[4])
    }
}
