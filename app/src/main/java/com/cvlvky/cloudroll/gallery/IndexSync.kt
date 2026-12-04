package com.cvlvky.cloudroll.gallery

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.toMedia
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.FoundMessages
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageAnimation
import dev.g000sha256.tdl.dto.MessageVideoNote
import dev.g000sha256.tdl.dto.SearchMessagesFilter
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilterPhotoAndVideo
import dev.g000sha256.tdl.dto.SearchMessagesFilterVideo
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Fills the media index from Telegram and keeps it up to date.
 *
 * On each start it first fetches what is new since last time (usually one page), then walks back
 * through older photos and videos a page at a time. To spare data and storage, each pass looks at
 * up to [BACKGROUND_CAP] messages in the background on Wi-Fi and [MOBILE_CAP] on mobile data; past
 * that, older pages load when you scroll to the end of the gallery, or all of them with "Index
 * everything". New and deleted messages update the index as they happen. The index belongs to one
 * Telegram account: signing in as someone else, or signing out, empties it.
 */
object IndexSync {
    const val MEDIA = 0
    const val FILES = 1

    /** Videos only: reaches older videos (films, video songs) than the photo-heavy MEDIA stream does. */
    const val VIDEOS = 2
    private val STREAMS = intArrayOf(MEDIA, FILES, VIDEOS)

    /** For one chat, MEDIA already has its videos. */
    private val CHAT_STREAMS = intArrayOf(MEDIA, FILES)

    private const val PAGE = 100
    const val BACKGROUND_CAP = 25_000
    const val MOBILE_CAP = 1_000
    private const val HEAD_EVERY_MS = 10 * 60_000L
    private const val TAG = "IndexSync"

    data class Status(
        val photos: Int = 0,
        val videos: Int = 0,
        /** Date of the oldest indexed item. */
        val oldest: Int = 0,
        val running: Boolean = false,
        val complete: Boolean = false,
        /** Why the background pass is waiting, in plain words; null when it isn't. */
        val paused: String? = null,
    )

    private val errors = CoroutineExceptionHandler { _, e -> Log.w(TAG, "Index work failed", e) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errors)
    private val lifecycle = Mutex()
    private var job: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var demandPages = 0

    @Volatile
    private var lastHeadSync = 0L

    /** Where this session's walk back has got to, per stream: the date limit it started with and the next offset. */
    private val session = ConcurrentHashMap<Int, Pair<Int, String>>()

    /** Changes each time the index is emptied, so cached views of the old rows are dropped. */
    @Volatile
    var epoch = 0
        private set

    private val _version = MutableStateFlow(0L)

    /** Changes whenever rows were added or removed; open galleries reload on it. */
    val version: StateFlow<Long> = _version

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
        GalleryDb.init(appContext)
        scope.launch { refreshStatus() }
    }

    /**
     * Signed in as [userId]: an index built for another account (or claimed by nobody) is emptied
     * before this returns, and only then is anything shown. Called by TDLib's Ready state.
     */
    suspend fun signedIn(userId: Long) {
        if (!::appContext.isInitialized || userId == 0L) return
        withContext(Dispatchers.IO) {
            lifecycle.withLock {
                val owner = Prefs.indexOwner.value
                val rows = if (owner == userId) 0 else runCatching { GalleryDb.total() }.getOrDefault(1)
                when (IndexOwner.action(owner, userId, rows)) {
                    OwnerAction.KEEP -> Unit
                    OwnerAction.CLAIM -> Prefs.indexOwner.value = userId
                    OwnerAction.CLEAR -> {
                        stopJob()
                        try {
                            clearAll()
                            Prefs.indexOwner.value = userId
                        } catch (e: Exception) {
                            // Not emptied: leave it unclaimed, so nothing shows or extends the other account's rows.
                            Log.w(TAG, "Could not empty the index", e)
                            Prefs.indexOwner.value = 0L
                            return@withLock
                        }
                    }
                }
                launchJob()
            }
        }
    }

    /** True when the index belongs to the account signed in now. */
    fun usable(): Boolean = IndexOwner.mayUse(Prefs.indexOwner.value, Tg.me.value?.id)

    /** Starts (or resumes) the background pass for the signed-in account. Safe to call any number of times. */
    fun start() {
        if (!::appContext.isInitialized) return
        scope.launch {
            lifecycle.withLock {
                if (usable()) launchJob()
            }
        }
    }

    /** TDLib closed (restart or sign-out): stop asking it for pages. */
    fun stop() {
        scope.launch { lifecycle.withLock { stopJob() } }
    }

    /** Scrolled to the end of what is indexed: fetch older pages now, whatever the network. */
    fun requestOlder(pages: Int = 3) {
        demandPages = maxOf(demandPages, pages)
        wake.trySend(Unit)
        start()
    }

    /** A setting changed (Index everything): look again at whether to keep going. */
    fun nudge() {
        wake.trySend(Unit)
        start()
    }

    /** Forgets the whole index and builds it again. */
    fun rebuild() {
        scope.launch {
            lifecycle.withLock {
                stopJob()
                clearAll()
                launchJob()
            }
        }
    }

    /** After signing out: nothing of the old account may stay. */
    fun forgetAccount() {
        scope.launch {
            lifecycle.withLock {
                stopJob()
                Prefs.indexOwner.value = 0L
                if (GalleryDb.ready) clearAll()
            }
        }
    }

    fun bump() {
        _version.value = _version.value + 1
    }

    private fun launchJob() {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                run()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Index pass stopped", e)
                _status.value = _status.value.copy(running = false, paused = "Paused after an error. It tries again when you reopen the gallery.")
            }
        }
    }

    private suspend fun stopJob() {
        job?.cancelAndJoin()
        job = null
        chosenJob?.cancelAndJoin()
        chosenJob = null
        synchronized(chosenQueue) { chosenQueue.clear() }
        session.clear()
    }

    private var chosenJob: Job? = null
    private val chosenQueue = ArrayDeque<Long>()

    /** A chat was unticked: it no longer waits to be indexed in full. */
    fun unchoose(chatId: Long) {
        synchronized(chosenQueue) { chosenQueue.remove(chatId) }
    }

    /**
     * Chats you ticked for the gallery: all their photos and videos are indexed in the background,
     * one chat at a time, whatever the data caps of the general pass.
     */
    fun completeChats(chatIds: Collection<Long>) {
        if (!::appContext.isInitialized || chatIds.isEmpty()) return
        scope.launch {
            lifecycle.withLock {
                if (!usable()) return@withLock
                synchronized(chosenQueue) { chatIds.forEach { if (it !in chosenQueue) chosenQueue.addLast(it) } }
                if (chosenJob?.isActive == true) return@withLock
                chosenJob = scope.launch {
                    while (true) {
                        val id = synchronized(chosenQueue) { chosenQueue.removeFirstOrNull() } ?: break
                        if (!usable()) break
                        try {
                            completeChat(id)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Indexing a chosen chat stopped", e)
                        }
                    }
                }
            }
        }
    }

    private fun clearAll() {
        GalleryDb.clear()
        ChatCounts.clear()
        KindCounts.clearAll()
        com.cvlvky.cloudroll.movies.TgMovies.clearLibrary()
        epoch++
        lastHeadSync = 0L
        demandPages = 0
        _status.value = Status()
        bump()
    }

    // ---- Live updates from TDLib ----

    fun onMessage(m: Message) {
        if (!GalleryDb.ready) return
        val row = rowOf(m) ?: return
        scope.launch {
            if (GalleryDb.put(listOf(row)) > 0) {
                bump()
                refreshStatus()
            }
        }
    }

    fun onDeleted(chatId: Long, messageIds: LongArray) {
        if (!GalleryDb.ready || messageIds.isEmpty()) return
        scope.launch {
            if (GalleryDb.remove(chatId, messageIds) > 0) bump()
        }
        // Faces found in them go too.
        com.cvlvky.cloudroll.faces.FaceScan.messagesDeleted(chatId, messageIds)
    }

    // ---- The pass ----

    private suspend fun run() {
        refreshStatus(running = true)
        // Once, after the update that added archived chats: the pass walks again from the newest so
        // archived chats' older photos come in too (what is indexed stays; the usual caps apply).
        if (!Prefs.indexWalkedArchive.value) {
            runCatching { GalleryDb.resetStreams() }
            Prefs.indexWalkedArchive.value = true
        }
        val now = System.currentTimeMillis()
        if (now - lastHeadSync > HEAD_EVERY_MS) {
            var ok = true
            for (s in STREAMS) if (!headSync(s)) ok = false
            if (ok) lastHeadSync = now
        }
        while (currentCoroutineContext().isActive) {
            val pending = STREAMS.filter { !GalleryDb.stream(it).done }
            if (pending.isEmpty()) {
                refreshStatus(running = false)
                return
            }
            val demand = demandPages > 0
            val metered = metered()
            val cap = when {
                metered -> MOBILE_CAP
                Prefs.indexEverything.value -> Int.MAX_VALUE
                else -> BACKGROUND_CAP
            }
            val allowed = if (demand) pending else pending.filter { GalleryDb.stream(it).scanned < cap }
            if (allowed.isEmpty()) {
                val reason = if (metered) {
                    "Older photos are indexed on Wi-Fi, or when you scroll to the end."
                } else {
                    "The newest ${"%,d".format(Locale.US, BACKGROUND_CAP)} are indexed. Older ones load when you scroll to the end, or turn on Index everything."
                }
                refreshStatus(running = false, paused = reason)
                // Wait for a scroll to the end, a setting change, or a minute (the network may change).
                withTimeoutOrNull(60_000) { wake.receive() }
                continue
            }
            refreshStatus(running = true)
            for (s in allowed) {
                backfillPage(s)
                delay(if (demand) 120 else 700)
            }
            if (demand) demandPages = (demandPages - 1).coerceAtLeast(0)
        }
    }

    private fun metered(): Boolean = try {
        appContext.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
    } catch (e: Exception) {
        true
    }

    /** Fetches what arrived since the last pass, newest first, down to the newest date already indexed. False when it gave up. */
    private suspend fun headSync(s: Int): Boolean {
        val st = GalleryDb.stream(s)
        if (st.head == 0) return true
        var offset = ""
        var newest = st.head
        while (currentCoroutineContext().isActive) {
            val r = search(s, minDate = st.head, maxDate = 0, offset = offset) ?: return false
            if (GalleryDb.put(r.messages.mapNotNull(::rowOf)) > 0) bump()
            r.messages.maxOfOrNull { it.date }?.let { newest = maxOf(newest, it) }
            if (r.nextOffset.isEmpty() || r.nextOffset == offset) break
            offset = r.nextOffset
            delay(150)
        }
        GalleryDb.saveStream(s, GalleryDb.stream(s).copy(head = newest))
        return true
    }

    /** One page further back in time. */
    private suspend fun backfillPage(s: Int) {
        val st = GalleryDb.stream(s)
        val (maxDate, offset) = session[s] ?: ((if (st.tail > 0) st.tail + 1 else 0) to "")
        val r = search(s, minDate = 0, maxDate = maxDate, offset = offset) ?: return
        if (GalleryDb.put(r.messages.mapNotNull(::rowOf)) > 0) bump()
        val oldest = r.messages.minOfOrNull { it.date }
        val newest = r.messages.maxOfOrNull { it.date }
        // The end is an empty next offset. An offset that does not move would loop forever: also the end.
        val done = r.nextOffset.isEmpty() || (r.messages.isEmpty() && r.nextOffset == offset)
        session[s] = maxDate to r.nextOffset
        GalleryDb.saveStream(
            s,
            StreamState(
                head = maxOf(st.head, newest ?: 0),
                tail = if (oldest == null) st.tail else if (st.tail == 0) oldest else minOf(st.tail, oldest),
                done = done,
                scanned = st.scanned + r.messages.size,
            ),
        )
        if (done) session.remove(s)
        refreshStatus(running = !done)
    }

    private fun filterOf(s: Int): SearchMessagesFilter = when (s) {
        MEDIA -> SearchMessagesFilterPhotoAndVideo()
        VIDEOS -> SearchMessagesFilterVideo()
        else -> SearchMessagesFilterDocument()
    }

    private suspend fun search(s: Int, minDate: Int, maxDate: Int, offset: String): FoundMessages? {
        val c = Tg.client
        if (c == null) {
            delay(5_000)
            return null
        }
        // Every chat, archived ones too (null searches all chat lists).
        val r = c.searchMessages(
            chatList = null,
            query = "",
            offset = offset,
            limit = PAGE,
            filter = filterOf(s),
            chatTypeFilter = null,
            minDate = minDate,
            maxDate = maxDate,
        )
        return when (r) {
            is TdlResult.Success -> r.result
            is TdlResult.Failure -> {
                val wait = GalleryWords.floodWaitSeconds(r.message)
                delay(((wait ?: 20) + 1) * 1000L)
                null
            }
        }
    }

    /**
     * Makes one chat's album complete: walks back through all its photos, videos and files.
     * Runs while the album is open; it remembers where it got to.
     */
    suspend fun completeChat(chatId: Long) = withContext(Dispatchers.IO) {
        for (s in CHAT_STREAMS) {
            var (from, done) = GalleryDb.chatState(chatId, s)
            while (!done && currentCoroutineContext().isActive) {
                val c = Tg.client ?: return@withContext
                val r = c.searchChatMessages(
                    chatId = chatId,
                    topicId = null,
                    query = "",
                    senderId = null,
                    fromMessageId = from,
                    offset = 0,
                    limit = PAGE,
                    filter = filterOf(s),
                )
                if (r is TdlResult.Failure) {
                    val wait = GalleryWords.floodWaitSeconds(r.message) ?: return@withContext
                    delay((wait + 1) * 1000L)
                    continue
                }
                val found = (r as TdlResult.Success).result
                if (GalleryDb.put(found.messages.mapNotNull(::rowOf)) > 0) bump()
                val next = found.nextFromMessageId
                done = next == 0L || found.messages.isEmpty() || next == from
                from = next
                GalleryDb.saveChatState(chatId, s, from, done)
                delay(200)
            }
        }
        refreshStatus()
    }

    private fun refreshStatus(running: Boolean = _status.value.running, paused: String? = null) {
        if (!GalleryDb.ready) return
        val hidden = Prefs.hiddenChats.value.mapNotNull { it.toLongOrNull() }.toSet()
        val counts = GalleryDb.counts(hidden)
        val complete = STREAMS.all { GalleryDb.stream(it).done }
        _status.value = Status(counts.photos, counts.videos, counts.oldest, running && !complete, complete, if (complete) null else paused)
    }

    /** The index row for a Telegram message, or null when it is not a photo or video. */
    fun rowOf(m: Message): IndexRow? {
        if (m.sendingState != null) return null
        val content = m.content
        if (content is MessageVideoNote || content is MessageAnimation) return null
        val media = m.toMedia() ?: return null
        val type = when (media.kind) {
            Kind.PHOTO -> GType.PHOTO
            Kind.VIDEO -> GType.VIDEO
            Kind.FILE -> Formats.fileType(media.mime, media.fileName, media.size) ?: return null
            else -> return null
        }
        val format = if (GType.isFile(type)) Formats.formatOf(media.mime, media.fileName) else ""
        val text = (media.fileName + " " + media.caption).trim().lowercase(Locale.ROOT).take(400)
        return IndexRow(m.chatId, m.id, m.date, type, media.size, media.width, media.height, media.duration, format, text, media.file.remote.uniqueId)
    }
}
