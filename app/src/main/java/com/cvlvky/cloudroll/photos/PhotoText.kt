package com.cvlvky.cloudroll.photos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.util.Log
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.GalleryDb
import com.cvlvky.cloudroll.tg.ChatKind
import com.cvlvky.cloudroll.tg.Tg
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.PhotoSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Search inside photos: reads the words in the photos of your chats, groups and Saved Messages, and
 * what they show, so Gallery's search finds a receipt, a signboard or "car". All on this phone,
 * newest photos first, on Wi-Fi, while the app is open or the phone charges. Photos downloaded only
 * for this are removed from Telegram's cache again.
 */
object PhotoText {
    private const val TAG = "PhotoText"
    private val TOP = Int.MAX_VALUE to Long.MAX_VALUE

    data class State(
        val running: Boolean = false,
        val read: Int = 0,
        val total: Int = 0,
        val waiting: String? = null,
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.w(TAG, "Photo reading failed", e) })
    private val lock = Mutex()
    private lateinit var appContext: Context

    @Volatile
    private var job: Job? = null

    @Volatile
    private var inFront = false

    @Volatile
    private var inJob = false

    @Volatile
    private var idle = false

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun init(context: Context) {
        appContext = context.applicationContext
        TextDb.init(appContext)
    }

    private fun ready(): Boolean = ::appContext.isInitialized && TextDb.ready

    fun appInFront(front: Boolean) {
        inFront = front
        if (front) start() else if (!inJob) stop()
    }

    suspend fun runForJob(deadline: Long) {
        if (!ready() || !Prefs.photoSearch.value) return
        inJob = true
        try {
            start()
            delay(5_000)
            while (System.currentTimeMillis() < deadline) {
                if (job?.isActive != true || idle || _state.value.error != null) break
                delay(5_000)
            }
        } finally {
            inJob = false
            if (!inFront) {
                withContext(NonCancellable) {
                    job?.cancelAndJoin()
                    _state.update { it.copy(running = false) }
                }
            }
        }
    }

    fun jobStopped() {
        inJob = false
        if (!inFront) stop()
    }

    // ---- Account ----

    private fun owned(): Boolean {
        val me = Tg.me.value?.id ?: return false
        return runCatching { TextDb.meta("owner") }.getOrNull() == me.toString()
    }

    suspend fun signedIn(userId: Long) {
        if (!ready() || userId == 0L) return
        withContext(Dispatchers.IO) {
            lock.withLock {
                val owner = runCatching { TextDb.meta("owner")?.toLongOrNull() }.getOrNull() ?: 0L
                if (owner != userId) {
                    job?.cancelAndJoin()
                    runCatching {
                        TextDb.clear()
                        TextDb.setMeta("owner", userId.toString())
                    }
                }
            }
        }
        if (inFront) start()
    }

    fun forgetAccount() {
        if (!ready()) return
        scope.launch {
            lock.withLock {
                job?.cancelAndJoin()
                runCatching { TextDb.clear() }
                _state.value = State()
            }
        }
    }

    /** Settings → Delete photo search data. */
    fun deleteAll() {
        if (!ready()) return
        scope.launch {
            lock.withLock {
                job?.cancelAndJoin()
                runCatching {
                    TextDb.clear()
                    Tg.me.value?.id?.let { TextDb.setMeta("owner", it.toString()) }
                }
                _state.value = State()
            }
            if (inFront) start()
        }
    }

    fun messagesDeleted(chatId: Long, ids: LongArray) {
        if (!ready() || ids.isEmpty()) return
        scope.launch(Dispatchers.IO) { runCatching { TextDb.removeMessages(chatId, ids) } }
    }

    /** Photos matching [query], as "chat:message" keys (empty when search inside photos is off). */
    fun search(query: String): Set<String> {
        if (!ready() || !Prefs.photoSearch.value || !owned()) return emptySet()
        return runCatching { TextDb.search(query).toSet() }.getOrDefault(emptySet())
    }

    // ---- Reading ----

    fun start() {
        if (!ready() || !Prefs.photoSearch.value) return
        scope.launch {
            lock.withLock {
                val prev = job
                if (prev?.isActive == true) return@withLock
                prev?.join()
                if (Prefs.photoSearch.value && (inFront || inJob)) job = scope.launch { run() }
            }
        }
    }

    fun stop() {
        job?.cancel()
        _state.update { it.copy(running = false) }
    }

    private fun metered(): Boolean = try {
        appContext.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
    } catch (e: Exception) {
        true
    }

    private fun batteryLow(): Boolean = try {
        val bm = appContext.getSystemService(BatteryManager::class.java)
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
        level in 1..19 && bm?.isCharging != true
    } catch (e: Exception) {
        false
    }

    private fun reasonToWait(): String? = when {
        Tg.client == null -> "Waiting for Telegram"
        batteryLow() -> "Paused while the battery is low"
        metered() -> "Waiting for Wi-Fi"
        else -> null
    }

    /** Your chats, groups and Saved Messages, without hidden chats or chats that don't allow saving. */
    private fun chatsInScope(): Set<Long> {
        val hidden = Prefs.hiddenChats.value.mapNotNull { it.toLongOrNull() }.toSet()
        return Tg.listedChats().filter { c -> c.id !in hidden && !c.isProtected && c.kind != ChatKind.CHANNEL }.mapTo(HashSet()) { it.id }
    }

    private fun wanted(): Boolean = inFront || inJob

    private suspend fun run() {
        if (withTimeoutOrNull(60_000) { while (!owned()) delay(1_000) } == null) return
        _state.update { it.copy(error = null) }
        Tg.loadArchivedChats()
        val engine = withContext(Dispatchers.Default) { runCatching { TextEngine() } }.getOrElse {
            _state.value = State(error = "Photos can't be read on this phone (it needs Google Play services).")
            return
        }
        idle = false
        try {
            var cursor = TOP
            var chats = emptySet<Long>()
            var total = 0
            var newest = 0
            var read = 0
            var failures = 0
            while (currentCoroutineContext().isActive && wanted() && Prefs.photoSearch.value) {
                if (cursor == TOP) {
                    chats = chatsInScope()
                    val stamp = withContext(Dispatchers.IO) { GalleryDb.photoStamp(chats) }
                    total = stamp.first
                    newest = stamp.second
                    read = withContext(Dispatchers.IO) { TextDb.count() }.coerceAtMost(total)
                }
                val wait = reasonToWait()
                if (wait != null) {
                    _state.value = State(false, read, total, wait)
                    delay(30_000)
                    continue
                }
                val page = withContext(Dispatchers.IO) { GalleryDb.photosBefore(chats, cursor.first, cursor.second, 120) }
                if (page.isEmpty()) {
                    _state.value = State(false, read, total, null)
                    idle = true
                    while (currentCoroutineContext().isActive && wanted()) {
                        delay(2 * 60_000L)
                        val stamp = withContext(Dispatchers.IO) { GalleryDb.photoStamp(chatsInScope()) }
                        if (stamp.first != total || stamp.second != newest) break
                    }
                    idle = false
                    cursor = TOP
                    continue
                }
                val todo = withContext(Dispatchers.IO) {
                    val seen = TextDb.scannedOf(page.map { it.first to it.second })
                    page.filter { (it.first to it.second) !in seen }
                }
                var pausedAt: Triple<Long, Long, Int>? = null
                for (item in todo) {
                    if (!currentCoroutineContext().isActive || !wanted()) break
                    if (reasonToWait() != null) {
                        pausedAt = item
                        break
                    }
                    _state.value = State(true, read, total, null)
                    try {
                        if (look(engine, item.first, item.second, item.third)) read++
                        failures = 0
                        delay(150)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ToolsNotReady) {
                        // First use: Google Play services fetches the reading tools; try again shortly.
                        _state.value = State(false, read, total, "Getting the photo reading tools from Google Play services")
                        pausedAt = item
                        delay(60_000)
                        break
                    } catch (e: Exception) {
                        Log.w(TAG, "A photo couldn't be read", e)
                        if (++failures >= 10) {
                            _state.value = State(false, read, total, error = "Photos couldn't be read just now. It tries again next time you open CloudRoll.")
                            return
                        }
                    }
                }
                cursor = pausedAt?.let { it.third to it.second + 1 } ?: page.last().let { it.third to it.second }
            }
        } finally {
            withContext(NonCancellable) { engine.close() }
            idle = false
            _state.update { it.copy(running = false) }
        }
    }

    /** The size to read: the smallest at least 1000 pixels across (text needs detail), else the largest. */
    private fun pick(sizes: Array<PhotoSize>): PhotoSize? =
        sizes.filter { maxOf(it.width, it.height) >= 1000 }.minByOrNull { it.width * it.height } ?: sizes.maxByOrNull { it.width * it.height }

    /** Reads one photo. True when done with (saved, with or without words); false to try again later. */
    private suspend fun look(engine: TextEngine, chat: Long, msg: Long, date: Int): Boolean {
        val c = Tg.client ?: return false
        val photo = when (val r = c.getMessage(chatId = chat, messageId = msg)) {
            is TdlResult.Success -> (r.result.content as? MessagePhoto)?.photo
            is TdlResult.Failure -> if (r.code == 400 || r.code == 404) null else return false
        }
        val size = photo?.sizes?.let { pick(it) }
        if (size == null) {
            withContext(Dispatchers.IO) { TextDb.save(chat, msg, date, null) }
            return true
        }
        val file = size.photo
        val hadIt = file.local.isDownloadingCompleted
        try {
            val path = withTimeoutOrNull(120_000) { Tg.localPath(file, priority = 1) } ?: return false
            val bitmap = withContext(Dispatchers.IO) { decode(path, 1600) }
            if (bitmap == null) {
                withContext(Dispatchers.IO) { TextDb.save(chat, msg, date, null) }
                return true
            }
            val words = engine.read(bitmap)
            withContext(Dispatchers.IO) { TextDb.save(chat, msg, date, words) }
            return true
        } finally {
            if (!hadIt) withContext(NonCancellable) { c.deleteFile(fileId = file.id) }
        }
    }

    private fun decode(path: String, max: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
