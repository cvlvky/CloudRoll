package com.cvlvky.cloudroll.saved

import android.content.Context
import android.util.Log
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.GalleryWords
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.orNull
import com.cvlvky.cloudroll.tg.toMedia
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageOriginChannel
import dev.g000sha256.tdl.dto.MessageOriginChat
import dev.g000sha256.tdl.dto.MessageOriginHiddenUser
import dev.g000sha256.tdl.dto.MessageOriginUser
import dev.g000sha256.tdl.dto.MessageText
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import dev.g000sha256.tdl.dto.TextEntity
import dev.g000sha256.tdl.dto.TextEntityTypeTextUrl
import dev.g000sha256.tdl.dto.TextEntityTypeUrl
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the Saved tab's copy of Saved Messages current: reads the whole chat once (a page of 100 at
 * a time), then only what is new, and follows new, edited and deleted messages live. Folder changes
 * are backed up into Saved Messages as "CloudRoll folders.json", and restored from it on a new phone.
 */
object SavedSync {
    const val BACKUP_NAME = "CloudRoll folders.json"
    private const val TAG = "SavedSync"

    data class Status(val loading: Boolean = false, val read: Int = 0, val error: String? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.w(TAG, "Saved work failed", e) })
    private val lock = Mutex()
    @Volatile
    private var job: Job? = null

    @Volatile
    private var backupJob: Job? = null
    private lateinit var appContext: Context
    private val names = ConcurrentHashMap<Long, String>()

    private val _version = MutableStateFlow(0L)

    /** Changes whenever the copy or the folders change; the Saved tab reloads on it. */
    val version: StateFlow<Long> = _version

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    fun init(context: Context) {
        appContext = context.applicationContext
        SavedDb.init(appContext)
    }

    fun bump() {
        _version.value = _version.value + 1
    }

    /** Saved Messages is the private chat with yourself: its id is your own user id. */
    private fun savedChatId(): Long = Tg.me.value?.id ?: 0L

    /**
     * Signed in: the Saved tab's data belongs to one account. Anything left from another account is
     * emptied first, and the data is only claimed for this account once that worked.
     */
    suspend fun signedIn(userId: Long) {
        if (!::appContext.isInitialized || userId == 0L) return
        withContext(Dispatchers.IO) {
            lock.withLock {
                val owner = runCatching { SavedDb.meta("owner")?.toLongOrNull() }.getOrNull() ?: 0L
                if (owner != userId) {
                    stopWork()
                    if (runCatching { SavedDb.clearAll() }.isSuccess) runCatching { SavedDb.setMeta("owner", userId.toString()) }
                    bump()
                }
            }
        }
    }

    /** Signed out: nothing of the account stays (folders come back from the backup file on signing in). */
    fun forgetAccount() {
        scope.launch {
            lock.withLock {
                stopWork()
                runCatching { SavedDb.clearAll() }
                bump()
            }
        }
    }

    private suspend fun stopWork() {
        job?.cancelAndJoin()
        job = null
        backupJob?.cancelAndJoin()
        backupJob = null
        backupDirty = false
        names.clear()
        _status.value = Status()
    }

    /** True when the Saved data belongs to the account signed in now. */
    fun usable(): Boolean {
        val me = Tg.me.value?.id ?: return false
        return SavedDb.ready && runCatching { SavedDb.meta("owner") }.getOrNull() == me.toString()
    }

    /**
     * Reads what is new, and the first time everything, newest first. A first read that was stopped
     * (app closed) carries on from where it got to. Then restores folders on a new phone.
     */
    fun refresh() {
        if (!::appContext.isInitialized) return
        if (job?.isActive == true) return
        job = scope.launch {
            if (!usable()) return@launch
            val chatId = savedChatId()
            if (chatId == 0L) return@launch
            Tg.client?.createPrivateChat(userId = chatId, force = false)
            _status.value = Status(loading = true, read = SavedDb.count())
            try {
                val head = SavedDb.meta("head")?.toLongOrNull() ?: 0L
                if (head == 0L) {
                    val done = readHistory(chatId, from = 0L, stopAt = 0L) { newest, oldest ->
                        if (SavedDb.meta("head") == null) SavedDb.setMeta("head", newest.toString())
                        SavedDb.setMeta("tail", oldest.toString())
                    }
                    if (done) SavedDb.setMeta("loaded", "1")
                } else {
                    // The stop point moves only once the catch-up got all the way, so a read cut short
                    // is done again next time instead of leaving a gap.
                    var newestSeen = head
                    val caughtUp = readHistory(chatId, from = 0L, stopAt = head) { newest, _ -> if (newest > newestSeen) newestSeen = newest }
                    if (caughtUp && newestSeen > head) SavedDb.setMeta("head", newestSeen.toString())
                    if (SavedDb.meta("loaded") != "1") {
                        val tail = SavedDb.meta("tail")?.toLongOrNull() ?: 0L
                        val done = readHistory(chatId, from = tail, stopAt = 0L) { _, oldest -> SavedDb.setMeta("tail", oldest.toString()) }
                        if (done) SavedDb.setMeta("loaded", "1")
                    }
                }
                if (SavedDb.meta("loaded") == "1") restoreFoldersIfNeeded(chatId)
                _status.value = Status(loading = false, read = SavedDb.count())
                bump()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Reading Saved Messages failed", e)
                _status.value = Status(loading = false, read = SavedDb.count(), error = "Couldn't read all of Saved Messages.")
            }
        }
    }

    /**
     * Reads Saved Messages back from [from] (0 = the newest message) a page at a time, until [stopAt]
     * (0 = the very first message). [onPage] gets each page's newest and oldest ids. True when it
     * got there; false if Telegram is gone.
     */
    private suspend fun readHistory(chatId: Long, from: Long, stopAt: Long, onPage: (Long, Long) -> Unit): Boolean {
        var at = from
        var pages = 0
        while (currentCoroutineContext().isActive) {
            val c = Tg.client ?: return false
            val r = c.getChatHistory(chatId = chatId, fromMessageId = at, offset = 0, limit = 100, onlyLocal = false)
            if (r is TdlResult.Failure) {
                val wait = GalleryWords.floodWaitSeconds(r.message)
                if (wait != null) {
                    delay((wait + 1) * 1000L)
                    continue
                }
                throw IllegalStateException(r.message)
            }
            // The message the page started from can come back again; it is not new.
            val msgs = (r as TdlResult.Success).result.messages.filterNotNull().filter { it.id != at }
            if (msgs.isEmpty()) return true
            SavedDb.putItems(msgs.mapNotNull { itemOf(it) })
            val oldest = msgs.minOf { it.id }
            onPage(msgs.maxOf { it.id }, oldest)
            _status.value = Status(loading = true, read = SavedDb.count())
            // The Saved tab reloads every few pages, not on every one.
            if (++pages % 3 == 1) bump()
            if (stopAt > 0 && oldest <= stopAt) return true
            at = oldest
            delay(120)
        }
        return false
    }

    /** Rebuilds the copy of Saved Messages (folders stay). */
    fun rebuild() {
        scope.launch {
            lock.withLock {
                job?.cancelAndJoin()
                job = null
                runCatching { SavedDb.clearCopy() }
                bump()
            }
            refresh()
        }
    }

    // ---- Live updates ----

    fun onMessage(m: Message) {
        if (!SavedDb.ready || m.chatId == 0L || m.chatId != savedChatId()) return
        scope.launch {
            if (!usable()) return@launch
            itemOf(m)?.let {
                SavedDb.putItems(listOf(it))
                bump()
            }
        }
    }

    fun onDeleted(chatId: Long, ids: LongArray) {
        if (!SavedDb.ready || chatId == 0L || chatId != savedChatId() || ids.isEmpty()) return
        scope.launch {
            if (!usable()) return@launch
            if (SavedDb.removeItems(ids.toList()) > 0) bump()
        }
    }

    /** A caption was edited (new hashtags): read the message again. */
    fun onChanged(chatId: Long, messageId: Long) {
        if (!SavedDb.ready || chatId == 0L || chatId != savedChatId()) return
        scope.launch {
            if (!usable()) return@launch
            val r = Tg.client?.getMessage(chatId = chatId, messageId = messageId)
            if (r is TdlResult.Success) {
                itemOf(r.result)?.let {
                    SavedDb.putItems(listOf(it))
                    bump()
                }
            }
        }
    }

    // ---- Turning messages into items ----

    private suspend fun nameOfChat(chatId: Long): String {
        names[chatId]?.let { return it }
        val t = Tg.chatTitle(chatId).takeIf { it != "Chat" }
            ?: Tg.client?.getChat(chatId = chatId)?.orNull()?.title
            ?: "A chat"
        names[chatId] = t
        return t
    }

    private suspend fun nameOfUser(userId: Long): String {
        names[userId]?.let { return it }
        val u = Tg.client?.getUser(userId = userId)?.orNull()
        val t = listOfNotNull(u?.firstName, u?.lastName).joinToString(" ").trim().ifBlank { "Someone" }
        names[userId] = t
        return t
    }

    private fun firstUrl(text: FormattedText): String? {
        for (e in text.entities) {
            when (val t = e.type) {
                is TextEntityTypeTextUrl -> return t.url
                is TextEntityTypeUrl -> {
                    val end = e.offset + e.length
                    if (e.offset >= 0 && end <= text.text.length) return text.text.substring(e.offset, end)
                }
                else -> Unit
            }
        }
        return null
    }

    /** The Saved tab's view of a message, or null for plain text and service messages. */
    suspend fun itemOf(m: Message): SavedItem? {
        if (m.sendingState != null) return null
        val (origin, originId) = when (val o = m.forwardInfo?.origin) {
            is MessageOriginChannel -> nameOfChat(o.chatId) to o.chatId
            is MessageOriginChat -> nameOfChat(o.senderChatId) to o.senderChatId
            is MessageOriginUser -> nameOfUser(o.senderUserId) to o.senderUserId
            is MessageOriginHiddenUser -> o.senderName to 0L
            else -> "" to 0L
        }
        val media = m.toMedia()
        if (media != null) {
            if (media.kind == Kind.FILE && media.fileName == BACKUP_NAME) return null
            val kind = when (media.kind) {
                Kind.PHOTO -> "photo"
                Kind.VIDEO -> "video"
                Kind.GIF -> "gif"
                Kind.AUDIO -> "audio"
                Kind.VOICE -> "voice"
                Kind.FILE -> "file"
            }
            return SavedItem(
                m.id, m.date, kind, Category.of(kind, media.mime, media.fileName), media.mime, media.fileName,
                media.size, media.duration, origin, originId, media.caption, "",
            )
        }
        val c = m.content
        if (c is MessageText) {
            val url = firstUrl(c.text) ?: return null
            return SavedItem(m.id, m.date, "link", Category.LINKS, "", "", 0, 0, origin, originId, c.text.text, url)
        }
        return null
    }

    // ---- Folders, trash and deleting ----
    // These run on a background thread; a database error (storage full) is logged, never a crash.

    private inline fun <T> safely(what: String, fallback: T, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't $what", e)
        fallback
    }

    /** Creates a folder; its id, or 0 when it couldn't be made. */
    fun createFolder(name: String): Long {
        val id = safely("create a folder", 0L) { SavedDb.createFolder(name) }
        if (id > 0) changed()
        return id.coerceAtLeast(0L)
    }

    fun renameFolder(id: Long, name: String) {
        safely("rename a folder", Unit) { SavedDb.renameFolder(id, name) }
        changed()
    }

    fun deleteFolder(id: Long) {
        safely("delete a folder", Unit) { SavedDb.deleteFolder(id) }
        changed()
    }

    /** Moves files into a folder, or back to Unsorted with null. */
    fun move(ids: Collection<Long>, folder: Long?) {
        safely("move files", Unit) { SavedDb.place(ids, folder) }
        changed()
    }

    fun trash(ids: Collection<Long>) {
        safely("move files to the trash", Unit) { SavedDb.trash(ids) }
        changed()
    }

    /** Back to the folder each file was in before the trash. */
    fun restore(ids: Collection<Long>) {
        safely("restore files", Unit) { SavedDb.restore(ids) }
        changed()
    }

    /**
     * Deletes messages from Saved Messages for good (all your devices). Only files that are in the
     * trash are deleted, whatever is asked; it returns how many were.
     */
    suspend fun deleteForever(ids: Collection<Long>): Int = withContext(Dispatchers.IO) {
        val chatId = savedChatId()
        val c = Tg.client ?: return@withContext 0
        if (chatId == 0L || ids.isEmpty() || !usable()) return@withContext 0
        val allowed = SavedViews.onlyTrash(ids, safely("read the trash", emptyMap()) { SavedDb.placements() })
        var deleted = 0
        for (chunk in allowed.chunked(100)) {
            val r = c.deleteMessages(chatId = chatId, messageIds = chunk.toLongArray(), revoke = true)
            if (r is TdlResult.Success) {
                safely("forget deleted files", 0) { SavedDb.removeItems(chunk) }
                deleted += chunk.size
            }
        }
        changed()
        deleted
    }

    private fun changed() {
        bump()
        scheduleBackup()
    }

    // ---- Backup of the folders into Saved Messages ----

    @Volatile
    private var backupDirty = false

    /**
     * Sends the folders to Saved Messages a few seconds after the last change, one send at a time and
     * never cut off half way. Nothing is sent before this phone has looked for an older backup, nor
     * while files are being uploaded (one backup when they are done, waiting half an hour at most).
     * A failed send is tried again later, waiting longer each time, and given up after four tries
     * until the next change.
     */
    private fun scheduleBackup() {
        if (!::appContext.isInitialized || !Prefs.savedBackup.value) return
        synchronized(this) {
            backupDirty = true
            if (backupJob?.isActive == true) return
            backupJob = scope.launch { backupLoop() }
        }
    }

    private suspend fun backupLoop() {
        var failures = 0
        while (true) {
            // Whether to stop is decided under the lock, so a change that comes in now is not missed.
            val stop = synchronized(this) {
                if (!backupDirty) backupJob = null
                !backupDirty
            }
            if (stop) return
            delay(8_000)
            var waited = 0L
            while (UploadEngine.state.value.running && waited < 30 * 60_000L) {
                delay(5_000)
                waited += 5_000
            }
            if (!usable() || SavedDb.meta("restored") != "1" || !Prefs.savedBackup.value) {
                synchronized(this) { backupJob = null }
                return
            }
            backupDirty = false
            val wait = try {
                uploadBackup()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Folder backup failed", e)
                30
            }
            if (wait == null) {
                failures = 0
            } else if (++failures < 4) {
                backupDirty = true
                val backoff = (30L shl (failures - 1)).coerceAtMost(3_600L)
                delay(maxOf(wait.toLong(), backoff) * 1000L)
            }
        }
    }

    /** Before signing out: sends folder changes that are not in the backup yet. */
    suspend fun flushBackup() {
        if (!::appContext.isInitialized || !backupDirty || !Prefs.savedBackup.value || !usable()) return
        if (SavedDb.meta("restored") != "1") return
        val running = backupJob
        if (running?.isActive == true) {
            running.join()
        } else {
            backupDirty = false
            runCatching { uploadBackup() }
        }
    }

    private fun isOurBackup(m: Message?): Boolean =
        m != null && m.forwardInfo == null && (m.content as? MessageDocument)?.document?.fileName == BACKUP_NAME

    /** Sends the backup file. Null when it went (or there was nothing to do), else seconds to wait before trying again. */
    private suspend fun uploadBackup(): Int? {
        val chatId = savedChatId()
        val c = Tg.client ?: return 60
        if (chatId == 0L) return null
        // Its own folder, so the file keeps its name and a send still going on keeps its file.
        val dir = File(appContext.cacheDir, "folders_backup/${System.nanoTime()}").apply { mkdirs() }
        try {
            val file = File(dir, BACKUP_NAME)
            file.writeText(SavedDb.exportJson())
            val content = InputMessageDocument(
                document = InputDocument(document = InputFileLocal(path = file.path), thumbnail = null, disableContentTypeDetection = true),
                caption = FormattedText(text = "CloudRoll keeps your Saved tab folders in this file. Keep it to get them back on a new phone.", entities = emptyArray<TextEntity>()),
            )
            val sent = c.sendMessage(chatId = chatId, inputMessageContent = content)
            if (sent !is TdlResult.Success) return GalleryWords.floodWaitSeconds((sent as TdlResult.Failure).message) ?: 60
            val tempId = sent.result.id
            val result = withTimeoutOrNull(180_000) { Tg.sendResults.first { it.oldMessageId == tempId } }
            if (result == null || result.error != null) {
                // Not sent: the waiting or failed message is taken away; the caller tries again later.
                c.deleteMessages(chatId = chatId, messageIds = longArrayOf(tempId), revoke = true)
                return result?.error?.let { GalleryWords.floodWaitSeconds(it) } ?: 60
            }
            if (!usable()) return null
            val previous = SavedDb.meta("backup_msg")?.toLongOrNull()
            SavedDb.setMeta("backup_msg", result.newMessageId.toString())
            if (previous != null && previous != result.newMessageId) {
                // Only ever the app's own older backup file.
                val old = c.getMessage(chatId = chatId, messageId = previous).orNull()
                if (isOurBackup(old)) c.deleteMessages(chatId = chatId, messageIds = longArrayOf(previous), revoke = true)
            }
            return null
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * Once per account on this phone, after Saved Messages has been read: finds the newest backup file
     * the app sent and merges its folders in (what is on the phone wins). Until then nothing is backed
     * up, so a half-made backup can't hide the real one.
     */
    private suspend fun restoreFoldersIfNeeded(chatId: Long) {
        if (SavedDb.meta("restored") == "1") return
        val c = Tg.client ?: return
        val r = c.searchChatMessages(
            chatId = chatId, topicId = null, query = "CloudRoll folders", senderId = null,
            fromMessageId = 0, offset = 0, limit = 20, filter = SearchMessagesFilterDocument(),
        )
        if (r is TdlResult.Failure) return
        val backups = r.orNull()?.messages?.filter { isOurBackup(it) }?.sortedByDescending { it.id }.orEmpty()
        val present = SavedDb.items().mapTo(HashSet()) { it.msgId }
        for (found in backups) {
            val doc = (found.content as MessageDocument).document.document
            // Not downloaded (no connection): try again on the next refresh.
            val path = Tg.localPath(doc, 32) ?: return
            // A file that can't be read (damaged, or someone else's file of that name): the next older one.
            val ok = runCatching { SavedDb.importJson(File(path).readText(), present) }
                .onFailure { Log.w(TAG, "A folder backup couldn't be read", it) }
                .isSuccess
            if (ok) {
                SavedDb.setMeta("backup_msg", found.id.toString())
                break
            }
        }
        SavedDb.setMeta("restored", "1")
        bump()
        // What this phone has now (its own folders plus the restored ones) becomes the backup.
        if (SavedDb.folders().isNotEmpty() || SavedDb.placements().isNotEmpty()) scheduleBackup()
    }
}
