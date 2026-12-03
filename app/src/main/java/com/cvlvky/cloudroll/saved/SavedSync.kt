package com.cvlvky.cloudroll.saved

import android.content.Context
import android.util.Log
import com.cvlvky.cloudroll.data.Prefs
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
    private var job: Job? = null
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

    /** Signed in: the Saved tab's data belongs to one account; another account's is emptied first. */
    suspend fun signedIn(userId: Long) {
        if (!::appContext.isInitialized || userId == 0L) return
        withContext(Dispatchers.IO) {
            lock.withLock {
                val owner = SavedDb.meta("owner")?.toLongOrNull() ?: 0L
                if (owner != userId) {
                    if (owner != 0L || SavedDb.count() > 0 || SavedDb.folders().isNotEmpty()) runCatching { SavedDb.clearAll() }
                    SavedDb.setMeta("owner", userId.toString())
                    bump()
                }
            }
        }
    }

    fun forgetAccount() {
        scope.launch {
            lock.withLock {
                job?.cancel()
                runCatching { SavedDb.clearAll() }
                bump()
            }
        }
    }

    /** True when the Saved data belongs to the account signed in now. */
    fun usable(): Boolean = SavedDb.ready && Tg.me.value?.id != null && SavedDb.meta("owner") == Tg.me.value?.id.toString()

    /** Reads what is new (everything the first time) and restores folders on a new phone. */
    fun refresh() {
        if (!::appContext.isInitialized) return
        if (job?.isActive == true) return
        job = scope.launch {
            if (!usable()) return@launch
            val chatId = savedChatId()
            if (chatId == 0L) return@launch
            Tg.client?.createPrivateChat(userId = chatId, force = false)
            _status.value = Status(loading = true)
            try {
                val full = SavedDb.meta("loaded") != "1"
                readHistory(chatId, stopAt = if (full) 0L else SavedDb.newestId())
                if (full) SavedDb.setMeta("loaded", "1")
                restoreFoldersIfNeeded(chatId)
                _status.value = Status(loading = false, read = SavedDb.count())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Reading Saved Messages failed", e)
                _status.value = Status(loading = false, read = SavedDb.count(), error = "Couldn't read Saved Messages. Pull down to try again.")
            }
        }
    }

    /** Reads Saved Messages from the newest message back, until [stopAt] (0 = to the very first). */
    private suspend fun readHistory(chatId: Long, stopAt: Long) {
        val c = Tg.client ?: return
        var from = 0L
        var read = 0
        while (currentCoroutineContext().isActive) {
            val r = c.getChatHistory(chatId = chatId, fromMessageId = from, offset = 0, limit = 100, onlyLocal = false)
            if (r is TdlResult.Failure) {
                val wait = Regex("(?:FLOOD_WAIT_|retry after )(\\d+)", RegexOption.IGNORE_CASE).find(r.message)?.groupValues?.get(1)?.toIntOrNull()
                if (wait != null) {
                    delay((wait + 1) * 1000L)
                    continue
                }
                throw IllegalStateException(r.message)
            }
            // The message the page started from can come back again; it is not new.
            val msgs = (r as TdlResult.Success).result.messages.filterNotNull().filter { it.id != from }
            if (msgs.isEmpty()) break
            SavedDb.putItems(msgs.mapNotNull { itemOf(it) })
            read += msgs.size
            _status.value = Status(loading = true, read = read)
            bump()
            val oldest = msgs.minOf { it.id }
            if (stopAt > 0 && oldest <= stopAt) break
            from = oldest
            delay(120)
        }
    }

    /** Rebuilds the copy of Saved Messages (folders stay). */
    fun rebuild() {
        scope.launch {
            lock.withLock {
                job?.cancel()
                SavedDb.clearCopy()
                bump()
            }
            refresh()
        }
    }

    // ---- Live updates ----

    fun onMessage(m: Message) {
        if (!SavedDb.ready || m.chatId == 0L || m.chatId != savedChatId() || !usable()) return
        scope.launch {
            itemOf(m)?.let {
                SavedDb.putItems(listOf(it))
                bump()
            }
        }
    }

    fun onDeleted(chatId: Long, ids: LongArray) {
        if (!SavedDb.ready || chatId != savedChatId() || ids.isEmpty() || !usable()) return
        scope.launch {
            if (SavedDb.removeItems(ids.toList()) > 0) bump()
        }
    }

    /** A caption was edited (new hashtags): read the message again. */
    fun onChanged(chatId: Long, messageId: Long) {
        if (!SavedDb.ready || chatId != savedChatId() || !usable()) return
        scope.launch {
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

    fun createFolder(name: String): Long {
        val id = SavedDb.createFolder(name)
        changed()
        return id
    }

    fun renameFolder(id: Long, name: String) {
        SavedDb.renameFolder(id, name)
        changed()
    }

    fun deleteFolder(id: Long) {
        SavedDb.deleteFolder(id)
        changed()
    }

    /** Moves files into a folder, or back to Unsorted with null. */
    fun move(ids: Collection<Long>, folder: Long?) {
        SavedDb.place(ids, folder)
        changed()
    }

    fun trash(ids: Collection<Long>) {
        SavedDb.trash(ids)
        changed()
    }

    /** Back to the folder each file was in before the trash. */
    fun restore(ids: Collection<Long>) {
        SavedDb.restore(ids)
        changed()
    }

    /** Deletes the messages from Saved Messages for good (all your devices). */
    suspend fun deleteForever(ids: Collection<Long>): Boolean = withContext(Dispatchers.IO) {
        val chatId = savedChatId()
        val c = Tg.client ?: return@withContext false
        if (chatId == 0L || ids.isEmpty()) return@withContext false
        var ok = true
        for (chunk in ids.chunked(100)) {
            val r = c.deleteMessages(chatId = chatId, messageIds = chunk.toLongArray(), revoke = true)
            if (r is TdlResult.Failure) ok = false else SavedDb.removeItems(chunk)
        }
        changed()
        ok
    }

    private fun changed() {
        bump()
        scheduleBackup()
    }

    // ---- Backup of the folders into Saved Messages ----

    private fun scheduleBackup() {
        if (!Prefs.savedBackup.value) return
        backupJob?.cancel()
        backupJob = scope.launch {
            delay(8_000)
            uploadBackup()
        }
    }

    private suspend fun uploadBackup() {
        val chatId = savedChatId()
        val c = Tg.client ?: return
        if (chatId == 0L || !usable()) return
        val file = File(appContext.cacheDir, BACKUP_NAME)
        file.writeText(SavedDb.exportJson())
        val content = InputMessageDocument(
            document = InputDocument(document = InputFileLocal(path = file.path), thumbnail = null, disableContentTypeDetection = true),
            caption = FormattedText(text = "CloudRoll keeps your Saved tab folders in this file. Keep it to restore them on a new phone.", entities = emptyArray<TextEntity>()),
        )
        val sent = c.sendMessage(chatId = chatId, inputMessageContent = content)
        if (sent !is TdlResult.Success) return
        val result = withTimeoutOrNull(120_000) { Tg.sendResults.first { it.oldMessageId == sent.result.id } } ?: return
        if (result.error != null) return
        val previous = SavedDb.meta("backup_msg")?.toLongOrNull()
        SavedDb.setMeta("backup_msg", result.newMessageId.toString())
        if (previous != null && previous != result.newMessageId) {
            c.deleteMessages(chatId = chatId, messageIds = longArrayOf(previous), revoke = true)
        }
    }

    /** On a new phone (no folders yet), finds the newest backup in Saved Messages and restores it. */
    private suspend fun restoreFoldersIfNeeded(chatId: Long) {
        if (SavedDb.meta("restored") == "1" || SavedDb.folders().isNotEmpty()) return
        val c = Tg.client ?: return
        val r = c.searchChatMessages(
            chatId = chatId, topicId = null, query = "CloudRoll folders", senderId = null,
            fromMessageId = 0, offset = 0, limit = 20, filter = SearchMessagesFilterDocument(),
        )
        val found = r.orNull()?.messages
            ?.filter { (it.content as? MessageDocument)?.document?.fileName == BACKUP_NAME }
            ?.maxByOrNull { it.id }
        if (found == null) {
            SavedDb.setMeta("restored", "1")
            return
        }
        val doc = (found.content as MessageDocument).document.document
        val path = Tg.localPath(doc, 32) ?: return
        val json = File(path).readText()
        val present = SavedDb.items().mapTo(HashSet()) { it.msgId }
        val placed = SavedDb.importJson(json, present)
        SavedDb.setMeta("backup_msg", found.id.toString())
        SavedDb.setMeta("restored", "1")
        if (placed > 0 || SavedDb.folders().isNotEmpty()) bump()
    }
}
