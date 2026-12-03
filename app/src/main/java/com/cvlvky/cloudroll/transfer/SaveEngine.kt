package com.cvlvky.cloudroll.transfer

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.cvlvky.cloudroll.data.Db
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.tg.guessMime
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentLinkedQueue

/** Saves Telegram photos, videos, music and files into the phone's own folders. */
object SaveEngine {

    data class State(
        val running: Boolean = false,
        val done: Int = 0,
        val total: Int = 0,
        val saved: Int = 0,
        val skipped: Int = 0,
        val failed: Int = 0,
        val currentName: String = "",
        val currentPct: Int = 0,
        val message: String = "",
    )

    /** One file, or with [parts] the pieces of a split file joined into [joinedName]. */
    private data class Item(
        val media: TgMedia,
        val folder: String,
        val skipSaved: Boolean,
        val parts: List<TgMedia> = emptyList(),
        val joinedName: String = "",
        /** From Download from links, which can wait for Wi-Fi. */
        val fromLinks: Boolean = false,
    )

    /** A finished file for the Downloads screen: 1 saved, 0 skipped, -1 failed. */
    data class Result(val name: String, val outcome: Int, val uri: String?, val mime: String, val note: String = "", val id: Long = nextId()) {
        private companion object {
            private val counter = java.util.concurrent.atomic.AtomicLong()

            fun nextId() = counter.incrementAndGet()
        }
    }

    val state = MutableStateFlow(State())

    /** The last files saved or failed, newest first. */
    val results = MutableStateFlow<List<Result>>(emptyList())
    private val queue = ConcurrentLinkedQueue<Item>()
    private val mutex = Mutex()

    @Volatile
    private var cancelled = false

    /** Adds files to the save queue and starts the transfer service. */
    fun enqueue(ctx: Context, items: List<TgMedia>, folder: String, skipSaved: Boolean = false, fromLinks: Boolean = false) {
        if (items.isEmpty()) return
        cancelled = false
        items.forEach { queue.add(Item(it, folder, skipSaved, fromLinks = fromLinks)) }
        state.update { s ->
            if (s.running) s.copy(total = s.total + items.size) else State(running = true, total = items.size, message = "Starting")
        }
        TransferService.start(ctx, backup = false)
    }

    /** Downloads the pieces of a split file in order and saves them as one file. */
    fun enqueueJoined(ctx: Context, parts: List<TgMedia>, joinedName: String, folder: String) {
        if (parts.size < 2) return
        cancelled = false
        queue.add(Item(parts.first(), folder, false, parts, joinedName, fromLinks = true))
        state.update { s ->
            if (s.running) s.copy(total = s.total + 1) else State(running = true, total = 1, message = "Starting")
        }
        TransferService.start(ctx, backup = false)
    }

    fun cancel() {
        cancelled = true
        queue.clear()
        // Nothing was running to say it stopped.
        if (!mutex.isLocked) state.update { it.copy(running = false) }
    }

    private fun kindOfMime(mime: String): Kind = when {
        mime.startsWith("video/") -> Kind.VIDEO
        mime.startsWith("image/") -> Kind.PHOTO
        mime.startsWith("audio/") -> Kind.AUDIO
        else -> Kind.FILE
    }

    fun clearResults() {
        results.value = emptyList()
    }

    private fun record(r: Result) {
        results.update { (listOf(r) + it).take(100) }
    }

    private fun metered(ctx: Context): Boolean = try {
        ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
    } catch (e: Exception) {
        true
    }

    /** When waiting for Wi-Fi ends for this run of the queue (0 = no wait yet): three hours in all. */
    @Volatile
    private var wifiDeadline = 0L

    /**
     * Link downloads with "Only on Wi-Fi" on wait for Wi-Fi, three hours at most in one run of the
     * queue (shared by every file and part). False when stopped, or still on mobile data after that.
     */
    private suspend fun waitForWifi(ctx: Context, item: Item): Boolean {
        if (!item.fromLinks || !Prefs.downloadWifiOnly.value) return true
        while (!cancelled && metered(ctx)) {
            if (wifiDeadline == 0L) wifiDeadline = System.currentTimeMillis() + 3 * 60 * 60_000L
            if (System.currentTimeMillis() > wifiDeadline) return false
            state.update { it.copy(currentName = "Waiting for Wi-Fi", currentPct = 0) }
            delay(15_000)
        }
        return !cancelled
    }

    fun hasWork(): Boolean = queue.isNotEmpty()

    suspend fun drain(ctx: Context) = mutex.withLock {
        state.update { it.copy(running = true) }
        wifiDeadline = 0L
        try {
            while (!cancelled) {
                val item = queue.poll() ?: break
                val name = if (item.parts.isNotEmpty()) item.joinedName else item.media.displayName
                val mime = if (item.parts.isNotEmpty()) guessMime(item.joinedName) else item.media.mime
                val shownName = if (item.parts.isNotEmpty()) item.joinedName else fileNameFor(item.media)
                if (item.fromLinks && !waitForWifi(ctx, item)) {
                    if (cancelled) break
                    // Waited three hours for Wi-Fi in this run: link downloads still on mobile data are not done.
                    record(Result(shownName, -1, null, mime, "No Wi-Fi for hours. Download it again from links"))
                    state.update { it.copy(done = it.done + 1, failed = it.failed + 1) }
                    continue
                }
                state.update { it.copy(currentName = name, currentPct = 0) }
                val (outcome, uri, note) = try {
                    if (item.parts.isNotEmpty()) joinParts(ctx, item) else saveOne(ctx, item)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Triple(-1, null, "Couldn't save it")
                }
                record(Result(shownName, outcome, uri?.toString(), mime, note))
                state.update {
                    when (outcome) {
                        1 -> it.copy(done = it.done + 1, saved = it.saved + 1)
                        0 -> it.copy(done = it.done + 1, skipped = it.skipped + 1)
                        else -> it.copy(done = it.done + 1, failed = it.failed + 1)
                    }
                }
            }
        } finally {
            val stopped = cancelled
            state.update { s ->
                val msg = buildString {
                    append(if (s.saved == 1) "1 file saved to your phone" else "${s.saved} files saved to your phone")
                    if (s.skipped > 0) append(", ${s.skipped} skipped")
                    if (s.failed > 0) append(", ${s.failed} failed")
                    append('.')
                }
                s.copy(running = false, message = if (stopped) "Stopped. $msg" else msg)
            }
            cancelled = false
        }
    }

    /** Downloads one file with TDLib, showing how far it has got. */
    private suspend fun download(m: TgMedia, base: Int = 0, of: Int = 1): String? = coroutineScope {
        val watcher = launch {
            Tg.fileFlow(m.file.id).collect { f ->
                if (f != null) {
                    val total = if (f.size > 0) f.size else f.expectedSize
                    if (total > 0) {
                        val pct = (f.local.downloadedSize * 100 / total).toInt().coerceIn(0, 100)
                        state.update { it.copy(currentPct = (base * 100 + pct) / of) }
                    }
                }
            }
        }
        try {
            Tg.localPath(m.file, priority = 8)
        } finally {
            watcher.cancel()
        }
    }

    /**
     * Joins the pieces of a split file: each piece is downloaded, added to the end of the new file and
     * removed from Telegram's cache, so the phone only needs room for the whole file plus one piece.
     */
    private suspend fun joinParts(ctx: Context, item: Item): Triple<Int, Uri?, String> {
        if (item.parts.any { !it.canSave }) return Triple(0, null, "This chat doesn't allow saving")
        val need = item.parts.sumOf { it.size } + (item.parts.maxOfOrNull { it.size } ?: 0L)
        val free = runCatching { StatFs(ctx.filesDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (need > free) return Triple(-1, null, "Not enough free space (needs ${Fmt.size(need)})")
        val mime = guessMime(item.joinedName)
        val pending = MediaSaver.open(ctx, item.joinedName, mime, kindOfMime(mime), item.folder, System.currentTimeMillis())
            ?: return Triple(-1, null, "Couldn't create the file")
        var ok = false
        try {
            for ((i, part) in item.parts.withIndex()) {
                if (cancelled) return Triple(-1, null, "Stopped")
                if (!waitForWifi(ctx, item)) return Triple(-1, null, "No Wi-Fi for hours. Download it again from links")
                state.update { it.copy(currentName = "${item.joinedName} · part ${i + 1} of ${item.parts.size}") }
                val path = download(part, i, item.parts.size) ?: return Triple(-1, null, "Part ${i + 1} didn't download")
                File(path).inputStream().use { it.copyTo(pending.out, 256 * 1024) }
                Tg.client?.deleteFile(fileId = part.file.id)
            }
            ok = true
        } finally {
            MediaSaver.close(ctx, pending, ok)
        }
        return Triple(1, pending.uri, "Joined from ${item.parts.size} parts")
    }

    /** 1 saved, 0 skipped (not allowed or already saved), -1 failed; with where it went. */
    private suspend fun saveOne(ctx: Context, item: Item): Triple<Int, Uri?, String> {
        val m = item.media
        if (!m.canSave) return Triple(0, null, "This chat doesn't allow saving")
        if (item.skipSaved && Db.isSaved(m.key)) return Triple(0, null, "Saved before")
        val path = download(m) ?: return Triple(-1, null, "It didn't download")
        val taken = takenFromCaption(m.caption) ?: (m.date * 1000L)
        val uri = MediaSaver.save(ctx, File(path), fileNameFor(m), m.mime, m.kind, item.folder, taken)
        if (uri != null) Db.markSaved(m.key)
        return if (uri != null) Triple(1, uri, "") else Triple(-1, null, "Couldn't write it to the phone")
    }

    /** Backups made by CloudRoll carry the date the photo was taken; restore puts it back. */
    private fun takenFromCaption(caption: String): Long? {
        val match = Regex("Taken (\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2})").find(caption) ?: return null
        return try {
            LocalDateTime.parse(match.groupValues[1], DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    fun fileNameFor(m: TgMedia): String {
        if (m.fileName.isNotBlank()) return m.fileName
        val stamp = Fmt.stamp(m.date)
        return when (m.kind) {
            Kind.PHOTO -> "IMG_${stamp}_${m.messageId}.jpg"
            Kind.VIDEO, Kind.GIF -> "VID_${stamp}_${m.messageId}.mp4"
            Kind.AUDIO -> "${m.title.ifBlank { "Audio_$stamp" }}.mp3"
            Kind.VOICE -> "Voice_${stamp}_${m.messageId}.ogg"
            Kind.FILE -> "File_${stamp}_${m.messageId}"
        }
    }
}

/** Writes a file into Pictures, Movies, Music or Download under a CloudRoll folder. */
object MediaSaver {
    private fun clean(name: String) = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "CloudRoll" }

    /** A new file being written; it stays hidden until [close]. */
    class Pending(val uri: Uri, val out: java.io.OutputStream)

    fun open(ctx: Context, displayName: String, mime: String, kind: Kind, folder: String, takenMillis: Long): Pending? {
        val (collection, base) = placeFor(mime, kind)
        val resolver = ctx.contentResolver
        val uri = try {
            resolver.insert(collection, valuesFor(displayName, mime, base, folder, takenMillis))
        } catch (e: Exception) {
            null
        } ?: return null
        val out = try {
            resolver.openOutputStream(uri)
        } catch (e: Exception) {
            null
        }
        if (out == null) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        return Pending(uri, out)
    }

    /** Shows the file when [ok], or removes what was written. */
    fun close(ctx: Context, p: Pending, ok: Boolean) {
        runCatching { p.out.close() }
        val resolver = ctx.contentResolver
        if (ok) {
            runCatching { resolver.update(p.uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
        } else {
            runCatching { resolver.delete(p.uri, null, null) }
        }
    }

    private fun placeFor(mime: String, kind: Kind): Pair<Uri, String> = when {
        mime.startsWith("image/") || kind == Kind.PHOTO ->
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_PICTURES
        mime.startsWith("video/") || kind == Kind.VIDEO || kind == Kind.GIF ->
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MOVIES
        mime.startsWith("audio/") || kind == Kind.AUDIO || kind == Kind.VOICE ->
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MUSIC
        else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_DOWNLOADS
    }

    private fun valuesFor(displayName: String, mime: String, base: String, folder: String, takenMillis: Long) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, clean(displayName))
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$base/CloudRoll/${clean(folder)}")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
        if (base == Environment.DIRECTORY_PICTURES || base == Environment.DIRECTORY_MOVIES) {
            put(MediaStore.MediaColumns.DATE_TAKEN, takenMillis)
        }
    }

    fun save(ctx: Context, src: File, displayName: String, mime: String, kind: Kind, folder: String, takenMillis: Long): Uri? {
        val (collection, base) = placeFor(mime, kind)
        val values = valuesFor(displayName, mime, base, folder, takenMillis)
        val resolver = ctx.contentResolver
        val uri = try {
            resolver.insert(collection, values)
        } catch (e: Exception) {
            null
        } ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out, 256 * 1024) } }
                ?: throw IllegalStateException("No output")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }
}
