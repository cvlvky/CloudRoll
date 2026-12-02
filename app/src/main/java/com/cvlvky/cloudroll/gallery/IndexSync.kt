package com.cvlvky.cloudroll.gallery

import android.content.Context
import android.net.ConnectivityManager
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.toMedia
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.ChatListMain
import dev.g000sha256.tdl.dto.FoundMessages
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageAnimation
import dev.g000sha256.tdl.dto.MessageVideoNote
import dev.g000sha256.tdl.dto.SearchMessagesFilter
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilterPhotoAndVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Fills the media index from Telegram and keeps it up to date.
 *
 * On each start it first fetches what is new since last time (usually one page), then walks back
 * through older photos and videos a page at a time. To spare data and storage it does that in the
 * background on Wi-Fi up to [BACKGROUND_CAP] items and on mobile data up to [MOBILE_CAP]; past that,
 * older pages load when you scroll to the end of the gallery, or all of them with "Index everything".
 * New and deleted messages update the index as they happen.
 */
object IndexSync {
    const val MEDIA = 0
    const val FILES = 1
    private val STREAMS = intArrayOf(MEDIA, FILES)

    private const val PAGE = 100
    const val BACKGROUND_CAP = 25_000
    const val MOBILE_CAP = 1_000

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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var demandPages = 0

    /** Where this session's walk back has got to, per stream: the date limit it started with and the next offset. */
    private val session = HashMap<Int, Pair<Int, String>>()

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

    /** Starts (or resumes) the background pass once signed in. Safe to call any number of times. */
    @Synchronized
    fun start() {
        if (!::appContext.isInitialized || job?.isActive == true) return
        job = scope.launch {
            try {
                run()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _status.value = _status.value.copy(running = false, paused = "Paused after an error. It will try again later.")
            }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        session.clear()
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
        stop()
        scope.launch {
            GalleryDb.clear()
            bump()
            refreshStatus()
            start()
        }
    }

    /** After signing out: nothing of the old account may stay. */
    fun forgetAccount() {
        stop()
        scope.launch {
            if (GalleryDb.ready) GalleryDb.clear()
            bump()
            _status.value = Status()
        }
    }

    fun bump() {
        _version.value = _version.value + 1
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
            GalleryDb.remove(chatId, messageIds)
            bump()
        }
    }

    // ---- The pass ----

    private suspend fun run() {
        refreshStatus(running = true)
        for (s in STREAMS) headSync(s)
        while (currentCoroutineContext().isActive) {
            val pending = STREAMS.filter { !GalleryDb.stream(it).done }
            if (pending.isEmpty()) {
                refreshStatus(running = false)
                return
            }
            val demand = demandPages > 0
            val reason = pauseReason()
            if (!demand && reason != null) {
                refreshStatus(running = false, paused = reason)
                // Wait for a scroll to the end, a setting change, or a minute (the network may change).
                withTimeoutOrNull(60_000) { wake.receive() }
                continue
            }
            refreshStatus(running = true)
            for (s in pending) {
                backfillPage(s)
                delay(if (demand) 120 else 700)
            }
            if (demand) demandPages--
        }
    }

    private fun pauseReason(): String? {
        val total = GalleryDb.total()
        val metered = metered()
        return when {
            metered && total >= MOBILE_CAP -> "Older photos are indexed on Wi-Fi, or when you scroll to the end."
            !Prefs.indexEverything.value && total >= BACKGROUND_CAP ->
                "The newest ${"%,d".format(Locale.US, BACKGROUND_CAP)} are indexed. Older ones load when you scroll to the end, or turn on Index everything."
            else -> null
        }
    }

    private fun metered(): Boolean = try {
        appContext.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
    } catch (e: Exception) {
        true
    }

    /** Fetches what arrived since the last pass, newest first, down to the newest date already indexed. */
    private suspend fun headSync(s: Int) {
        val st = GalleryDb.stream(s)
        if (st.head == 0) return
        var offset = ""
        var newest = st.head
        while (currentCoroutineContext().isActive) {
            val r = search(s, minDate = st.head, maxDate = 0, offset = offset) ?: return
            if (GalleryDb.put(r.messages.mapNotNull(::rowOf)) > 0) bump()
            r.messages.maxOfOrNull { it.date }?.let { newest = maxOf(newest, it) }
            offset = r.nextOffset
            if (offset.isEmpty() || r.messages.isEmpty()) break
            delay(150)
        }
        GalleryDb.saveStream(s, GalleryDb.stream(s).copy(head = newest))
    }

    /** One page further back in time. */
    private suspend fun backfillPage(s: Int) {
        val st = GalleryDb.stream(s)
        val (maxDate, offset) = session[s] ?: ((if (st.tail > 0) st.tail + 1 else 0) to "")
        val r = search(s, minDate = 0, maxDate = maxDate, offset = offset) ?: return
        if (GalleryDb.put(r.messages.mapNotNull(::rowOf)) > 0) bump()
        val oldest = r.messages.minOfOrNull { it.date }
        val newest = r.messages.maxOfOrNull { it.date }
        val done = r.nextOffset.isEmpty() || r.messages.isEmpty()
        session[s] = maxDate to r.nextOffset
        GalleryDb.saveStream(
            s,
            StreamState(
                head = maxOf(st.head, newest ?: 0),
                tail = if (oldest == null) st.tail else if (st.tail == 0) oldest else minOf(st.tail, oldest),
                done = done,
            ),
        )
        if (done) session.remove(s)
        refreshStatus(running = !done)
    }

    private fun filterOf(s: Int): SearchMessagesFilter = if (s == MEDIA) SearchMessagesFilterPhotoAndVideo() else SearchMessagesFilterDocument()

    private suspend fun search(s: Int, minDate: Int, maxDate: Int, offset: String): FoundMessages? {
        val c = Tg.client
        if (c == null) {
            delay(5_000)
            return null
        }
        val r = c.searchMessages(
            chatList = ChatListMain(),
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
    suspend fun completeChat(chatId: Long) {
        for (s in STREAMS) {
            var (from, done) = GalleryDb.chatState(chatId, s)
            while (!done && currentCoroutineContext().isActive) {
                val c = Tg.client ?: return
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
                    val wait = GalleryWords.floodWaitSeconds(r.message) ?: return
                    delay((wait + 1) * 1000L)
                    continue
                }
                val found = (r as TdlResult.Success).result
                if (GalleryDb.put(found.messages.mapNotNull(::rowOf)) > 0) bump()
                val next = found.nextFromMessageId
                done = next == 0L || found.messages.isEmpty()
                from = next
                GalleryDb.saveChatState(chatId, s, from, done)
                delay(200)
            }
        }
        refreshStatus()
    }

    private fun refreshStatus(running: Boolean = _status.value.running, paused: String? = null) {
        if (!GalleryDb.ready) return
        val counts = GalleryDb.counts()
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
            Kind.FILE -> Formats.fileType(media.mime, media.fileName) ?: return null
            else -> return null
        }
        val format = if (GType.isFile(type)) Formats.formatOf(media.mime, media.fileName) else ""
        val text = (media.fileName + " " + media.caption).trim().lowercase(Locale.ROOT).take(400)
        return IndexRow(m.chatId, m.id, m.date, type, media.size, media.width, media.height, media.duration, format, text)
    }
}
