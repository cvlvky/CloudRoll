package com.cvlvky.cloudroll.saved

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.cvlvky.cloudroll.gallery.GalleryWords
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.transfer.TransferService
import com.cvlvky.cloudroll.util.Fmt
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.TextEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentLinkedQueue

/** Uploads files from the phone into Saved Messages (as files, at full quality), into a folder of the Saved tab. */
object UploadEngine {
    data class State(
        val running: Boolean = false,
        val done: Int = 0,
        val total: Int = 0,
        val sent: Int = 0,
        val failed: Int = 0,
        val currentName: String = "",
        val currentPct: Int = 0,
        val message: String = "",
    )

    private data class Item(val uri: Uri, val folder: Long?)

    val state = MutableStateFlow(State())
    private val queue = ConcurrentLinkedQueue<Item>()
    private val mutex = Mutex()

    @Volatile
    private var cancelled = false

    /** Adds files to the upload queue and starts the transfer service. [folder] null means Unsorted. */
    fun enqueue(ctx: Context, uris: List<Uri>, folder: Long?) {
        if (uris.isEmpty()) return
        cancelled = false
        uris.forEach { queue.add(Item(it, folder)) }
        state.update { s ->
            if (s.running) s.copy(total = s.total + uris.size) else State(running = true, total = uris.size, message = "Starting")
        }
        TransferService.start(ctx, backup = false)
    }

    fun cancel() {
        cancelled = true
        queue.clear()
        // Nothing was running to say it stopped.
        if (!mutex.isLocked) state.update { it.copy(running = false) }
    }

    fun hasWork(): Boolean = queue.isNotEmpty()

    suspend fun drain(ctx: Context) = mutex.withLock {
        state.update { it.copy(running = true) }
        try {
            while (!cancelled) {
                val item = queue.poll() ?: break
                val ok = try {
                    sendOne(ctx, item)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                state.update { if (ok) it.copy(done = it.done + 1, sent = it.sent + 1) else it.copy(done = it.done + 1, failed = it.failed + 1) }
            }
        } finally {
            val stopped = cancelled
            state.update { s ->
                val msg = buildString {
                    append(if (s.sent == 1) "1 file uploaded to Saved Messages" else "${s.sent} files uploaded to Saved Messages")
                    if (s.failed > 0) append(", ${s.failed} failed")
                    append('.')
                }
                s.copy(running = false, message = if (stopped) "Stopped. $msg" else msg)
            }
            cancelled = false
        }
    }

    private fun nameAndSize(ctx: Context, uri: Uri): Pair<String, Long> {
        var name = ""
        var size = -1L
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0).orEmpty()
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        return name.ifBlank { "File_${System.currentTimeMillis()}" } to size
    }

    private suspend fun sendOne(ctx: Context, item: Item): Boolean {
        val c = Tg.client ?: return false
        val chatId = Tg.me.value?.id ?: return false
        val (name, size) = nameAndSize(ctx, item.uri)
        state.update { it.copy(currentName = name, currentPct = 0) }
        val limit = if (Tg.me.value?.isPremium == true) 4000L shl 20 else 2000L shl 20
        if (size > limit) {
            state.update { it.copy(message = "$name is over ${Fmt.size(limit)}, more than Telegram takes.") }
            return false
        }
        val free = runCatching { StatFs(ctx.cacheDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (size > 0 && size + (64L shl 20) > free) {
            state.update { it.copy(message = "Not enough free space to prepare $name.") }
            return false
        }
        // TDLib reads files by path, so the file is copied into the app's cache first, into a folder
        // of its own: Telegram names the file after the copy, so the copy keeps the original name.
        val dir = File(ctx.cacheDir, "saved_upload/${System.nanoTime()}").apply { mkdirs() }
        val temp = File(dir, fileNameFor(name))
        try {
            withContext(kotlinx.coroutines.Dispatchers.IO) {
                ctx.contentResolver.openInputStream(item.uri)?.use { input -> FileOutputStream(temp).use { input.copyTo(it, 256 * 1024) } }
                    ?: throw IllegalStateException("Can't read the file")
            }
            val content = InputMessageDocument(
                document = InputDocument(document = InputFileLocal(path = temp.path), thumbnail = null, disableContentTypeDetection = true),
                caption = FormattedText(text = "", entities = emptyArray<TextEntity>()),
            )
            var attempts = 0
            while (true) {
                val sent = c.sendMessage(chatId = chatId, inputMessageContent = content)
                if (sent is TdlResult.Failure) {
                    val wait = GalleryWords.floodWaitSeconds(sent.message)
                    if (wait != null && attempts++ < 3) {
                        delay((wait + 1) * 1000L)
                        continue
                    }
                    return false
                }
                val message = (sent as TdlResult.Success).result
                val tempId = message.id
                val fileId = (message.content as? MessageDocument)?.document?.document?.id
                val result = try {
                    coroutineScope {
                        val watcher = fileId?.let { id ->
                            launch {
                                Tg.fileFlow(id).collect { f ->
                                    if (f != null) {
                                        val total = if (f.size > 0) f.size else f.expectedSize
                                        if (total > 0) state.update { it.copy(currentPct = (f.remote.uploadedSize * 100 / total).toInt().coerceIn(0, 100)) }
                                    }
                                }
                            }
                        }
                        try {
                            // Waits in short steps, so Stop or signing out ends the wait at once.
                            val deadline = System.currentTimeMillis() + 300_000L + maxOf(size, 0L) / 40L
                            var got: com.cvlvky.cloudroll.tg.SendResult? = null
                            while (got == null && !cancelled && Tg.client === c && System.currentTimeMillis() < deadline) {
                                got = withTimeoutOrNull(5_000) { Tg.sendResults.first { it.oldMessageId == tempId } }
                            }
                            got
                        } finally {
                            watcher?.cancel()
                        }
                    }
                } catch (e: CancellationException) {
                    withContext(NonCancellable) { c.deleteMessages(chatId = chatId, messageIds = longArrayOf(tempId), revoke = true) }
                    throw e
                }
                if (result == null) {
                    c.deleteMessages(chatId = chatId, messageIds = longArrayOf(tempId), revoke = true)
                    return false
                }
                if (result.error != null) {
                    val wait = GalleryWords.floodWaitSeconds(result.error)
                    if (wait != null && attempts++ < 3) {
                        delay((wait + 1) * 1000L)
                        continue
                    }
                    return false
                }
                if (item.folder != null) SavedSync.move(listOf(result.newMessageId), item.folder)
                return true
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /** The original name, with only what a file name can't hold taken out, and not too long. */
    fun fileNameFor(name: String): String {
        val clean = name.replace('/', '_').replace('\u0000', '_').trim().ifBlank { "File" }
        if (clean.length <= 200) return clean
        val dot = clean.lastIndexOf('.')
        val ext = if (dot > 0 && clean.length - dot <= 12) clean.substring(dot) else ""
        return clean.take(200 - ext.length) + ext
    }
}
