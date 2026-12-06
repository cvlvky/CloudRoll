package com.cvlvky.cloudroll.player

import com.cvlvky.cloudroll.data.Db
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.TgMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Where each video was left, written off the main thread.
 *
 * The viewer saves every few seconds while a film plays, so the write path must never sit in front of
 * a frame: values go through a conflated channel and one writer coroutine owns the database. The same
 * rule as before decides what is worth remembering: not GIFs, not clips under ten minutes, nothing
 * within the last six per cent.
 */
object Positions {
    private data class Save(
        val key: String,
        val chatId: Long,
        val messageId: Long,
        val position: Long,
        val duration: Long,
        val title: String,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channel = Channel<Save>(Channel.CONFLATED)

    init {
        scope.launch {
            for (save in channel) {
                runCatching {
                    Db.savePosition(save.key, save.chatId, save.messageId, save.position, save.duration, save.title)
                }
                // Coalesce bursts: one write per moment is enough for a resume point.
                delay(250)
            }
        }
    }

    /** Reads the resume point for a video, on the calling coroutine (call it from IO). */
    fun resumeAt(key: String): Long = runCatching { Db.position(key)?.position ?: 0L }.getOrDefault(0L)

    /** Saves where a video is, or forgets it when it is finished or too short to resume. */
    fun save(m: TgMedia, positionMs: Long, durationMs: Long, title: String) {
        if (m.kind == Kind.GIF) return
        if (positionMs <= 0) return
        if (durationMs in 1 until 10 * 60_000L) {
            forget(m.key)
            return
        }
        if (durationMs > 0 && positionMs >= durationMs * 0.94) {
            forget(m.key)
            return
        }
        channel.trySend(Save(m.key, m.chatId, m.messageId, positionMs, durationMs, title))
    }

    fun forget(key: String) {
        scope.launch { runCatching { Db.removePosition(key) } }
    }

    /** Writes the last value straight away, for when the viewer closes. */
    fun flush() {
        scope.launch {
            runCatching {
                val pending = channel.tryReceive().getOrNull()
                if (pending != null) {
                    Db.savePosition(pending.key, pending.chatId, pending.messageId, pending.position, pending.duration, pending.title)
                }
            }
        }
    }
}
