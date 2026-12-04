package com.cvlvky.cloudroll.faces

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
import java.io.File
import java.io.FileOutputStream

/**
 * People: looks at the photos in your chats, groups and Saved Messages for faces and groups them by
 * person, all on this phone. It works while the app is open and while the phone charges (FaceJob),
 * newest photos first, on Wi-Fi unless you allow mobile data, and not on a low battery. Photos it
 * downloads only for this are removed from Telegram's cache again.
 *
 * Only one scan ever runs, and your changes (names, joins, "not this person") wait for it to stop:
 * the scan keeps people in memory while it works.
 */
object FaceScan {
    private const val TAG = "FaceScan"

    /** Where a walk through the photos starts: before the newest. */
    private val TOP = Int.MAX_VALUE to Long.MAX_VALUE

    data class State(
        val running: Boolean = false,
        val looked: Int = 0,
        val total: Int = 0,
        val faces: Int = 0,
        /** Why it is not looking now, in plain words; null when it is (or is done). */
        val waiting: String? = null,
        val error: String? = null,
    ) {
        val done: Boolean get() = !running && waiting == null && total > 0 && looked >= total
    }

    private class Centre(val id: Long, val sum: FloatArray, var count: Int, val named: Boolean, val locked: Boolean, val hidden: Boolean) {
        var unit: FloatArray = FaceMath.normalize(sum)
        fun refresh() {
            unit = FaceMath.normalize(sum)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.w(TAG, "Face work failed", e) })
    private val lock = Mutex()

    @Volatile
    private var job: Job? = null
    private lateinit var appContext: Context

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val _version = MutableStateFlow(0L)

    /** Changes when people change; the People tab reloads on it. */
    val version: StateFlow<Long> = _version

    @Volatile
    private var mobileThisTime = false

    /** True while CloudRoll is on screen; looking stops when it goes to the background. */
    @Volatile
    var inFront = false
        private set

    /** True while the charging job ([FaceJob]) has its few minutes. */
    @Volatile
    private var inJob = false

    /** True when every photo has been looked at and the scan only waits for new ones. */
    @Volatile
    private var idle = false

    /**
     * People who got faces since the last joining pass: only they can have become alike. Kept between
     * scans (one ends whenever the app closes); used by one scan at a time.
     */
    private val touched = HashSet<Long>()

    /** Deleted messages with faces, waiting for the scan to tidy them between photos. */
    private val pendingDeletes = java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, LongArray>>()

    fun init(context: Context) {
        appContext = context.applicationContext
        FaceDb.init(appContext)
    }

    private fun bump() {
        _version.value = _version.value + 1
    }

    fun coverFile(faceId: Long): File = File(File(appContext.filesDir, "faces"), "$faceId.jpg")

    // ---- When to look ----

    /** CloudRoll came to the screen (start looking, when People is on) or left it (stop). */
    fun appInFront(front: Boolean) {
        inFront = front
        if (front) start() else if (!inJob) stop()
    }

    /**
     * The charging job's turn: looks until [deadline] or until every photo is done, then stops
     * (and waits for the last photo to be tidied up) unless CloudRoll is open.
     */
    suspend fun runForJob(deadline: Long) {
        if (!::appContext.isInitialized || !Prefs.faceGroups.value) return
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

    /** Android ended the job early. */
    fun jobStopped() {
        inJob = false
        if (!inFront) stop()
    }

    // ---- Account ----

    suspend fun signedIn(userId: Long) {
        if (!::appContext.isInitialized || userId == 0L) return
        withContext(Dispatchers.IO) {
            lock.withLock {
                val owner = runCatching { FaceDb.meta("owner")?.toLongOrNull() }.getOrNull() ?: 0L
                if (owner != userId) {
                    job?.cancelAndJoin()
                    if (wipe()) runCatching { FaceDb.setMeta("owner", userId.toString()) }
                    bump()
                }
            }
            FaceScheduler.update(appContext)
        }
        if (inFront) start()
    }

    fun forgetAccount() {
        if (!::appContext.isInitialized) return
        FaceScheduler.cancel(appContext)
        scope.launch {
            lock.withLock {
                job?.cancelAndJoin()
                wipe()
                _state.value = State()
                bump()
            }
        }
    }

    /** Settings → Delete face data: everything goes; it starts again from nothing if left on. */
    fun deleteAll() {
        if (!::appContext.isInitialized) return
        scope.launch {
            lock.withLock {
                job?.cancelAndJoin()
                val me = Tg.me.value?.id
                if (wipe() && me != null) runCatching { FaceDb.setMeta("owner", me.toString()) }
                _state.value = State()
                bump()
            }
            if (inFront) start()
        }
    }

    private fun wipe(): Boolean {
        val ok = runCatching { FaceDb.clearAll() }.isSuccess
        runCatching { File(appContext.filesDir, "faces").deleteRecursively() }
        return ok
    }

    fun usable(): Boolean {
        val me = Tg.me.value?.id ?: return false
        return FaceDb.ready && runCatching { FaceDb.meta("owner") }.getOrNull() == me.toString()
    }

    // ---- Looking for faces ----

    /** Starts looking (when People is on), or does nothing if it already is. */
    fun start() {
        if (!::appContext.isInitialized || !Prefs.faceGroups.value) return
        scope.launch {
            lock.withLock {
                val prev = job
                if (prev?.isActive == true) return@withLock
                // A scan that was just stopped may still be finishing its last photo: never two at once.
                prev?.join()
                // The app may have closed while this waited.
                if (Prefs.faceGroups.value && (inFront || inJob)) job = scope.launch { run() }
            }
        }
    }

    /** Stops looking. The scan tidies up its current photo by itself; [start] waits for that. */
    fun stop() {
        job?.cancel()
        _state.update { it.copy(running = false) }
    }

    /** "Use mobile data now": until the app closes. */
    fun allowMobileNow() {
        mobileThisTime = true
        stop()
        start()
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

    /** Why not to look now, or null. */
    private fun reasonToWait(): String? = when {
        Tg.client == null -> "Waiting for Telegram"
        batteryLow() -> "Paused while the battery is low"
        metered() && !Prefs.faceMobile.value && !mobileThisTime -> "Waiting for Wi-Fi"
        else -> null
    }

    /**
     * The chats People looks at: your private chats, groups and Saved Messages; channels only if you
     * chose. Hidden chats and chats that don't allow saving are left out.
     */
    private fun chatsInScope(): Set<Long> {
        val me = Tg.me.value?.id
        val hidden = hiddenChats()
        return Tg.listedChats().filter { c ->
            c.id !in hidden && !c.isProtected && (c.id == me || c.kind != ChatKind.CHANNEL || Prefs.faceChannels.value)
        }.mapTo(HashSet()) { it.id }
    }

    /** Chats hidden from Gallery and Music: People doesn't show their photos either. */
    fun hiddenChats(): Set<Long> = Prefs.hiddenChats.value.mapNotNull { it.toLongOrNull() }.toSet()

    private fun loadCentres(): MutableList<Centre> =
        FaceDb.sums().map { Centre(it.id, it.sum, it.count, it.named, it.locked, it.hidden) }.toMutableList()

    /** True while there is a reason to look: CloudRoll on screen, or the charging job's turn. */
    private fun wanted(): Boolean = inFront || inJob

    /** Applies deleted messages that were waiting; true when people changed. */
    private fun drainDeletes(): Boolean {
        var any = false
        while (true) {
            val (chat, ids) = pendingDeletes.poll() ?: break
            runCatching { FaceDb.removeMessages(chat, ids).forEach { coverFile(it).delete() } }
            any = true
        }
        return any
    }

    private suspend fun run() {
        // Just opened: Telegram may still be signing in.
        if (withTimeoutOrNull(60_000) { while (!usable()) delay(1_000) } == null) return
        _state.update { it.copy(error = null) }
        Tg.loadArchivedChats()
        val engine = withContext(Dispatchers.IO) { runCatching { FaceEngine(appContext) } }.getOrElse { e ->
            Log.w(TAG, "Face finder failed to start", e)
            _state.value = State(error = "Faces can't be found on this phone.")
            return
        }
        idle = false
        try {
            var centres = withContext(Dispatchers.IO) {
                if (drainDeletes()) bump()
                loadCentres()
            }
            var cursor = TOP
            var chats = emptySet<Long>()
            var total = 0
            var newest = 0
            var looked = 0
            var faces = 0
            var failures = 0
            // Photos put off on this walk (Telegram busy, a slow download): walk again for them, a few times.
            var putOff = false
            var retries = 0
            while (currentCoroutineContext().isActive && wanted()) {
                if (!usable() || !Prefs.faceGroups.value) break
                if (cursor == TOP) {
                    // A walk from the newest photo: what to look at and the numbers, once per walk.
                    chats = chatsInScope()
                    val stamp = withContext(Dispatchers.IO) { GalleryDb.photoStamp(chats) }
                    total = stamp.first
                    newest = stamp.second
                    looked = withContext(Dispatchers.IO) { FaceDb.scannedCount() }.coerceAtMost(total)
                    faces = withContext(Dispatchers.IO) { FaceDb.faceCount() }
                    putOff = false
                }
                val wait = reasonToWait()
                if (wait != null) {
                    _state.value = State(false, looked, total, faces, wait)
                    if (pendingDeletes.isNotEmpty()) {
                        centres = withContext(Dispatchers.IO) {
                            drainDeletes()
                            loadCentres()
                        }
                        bump()
                    }
                    delay(30_000)
                    continue
                }
                // The next photos not looked at yet, newest first.
                val page = withContext(Dispatchers.IO) { GalleryDb.photosBefore(chats, cursor.first, cursor.second, 120) }
                if (page.isEmpty()) {
                    // Reached the oldest. Everyone is compared once per walk (that also catches up
                    // after the app was closed part way); then it rests until there are new photos.
                    _state.value = State(false, looked, total, faces, null)
                    centres = mergePass(centres, null)
                    idle = true
                    var lastCheck = System.currentTimeMillis()
                    while (currentCoroutineContext().isActive && wanted()) {
                        delay(30_000)
                        if (withContext(Dispatchers.IO) { drainDeletes() }) {
                            centres = withContext(Dispatchers.IO) { loadCentres() }
                            bump()
                        }
                        // At most every two minutes: new or deleted photos, or ones put off earlier.
                        if (System.currentTimeMillis() - lastCheck < 2 * 60_000L) continue
                        lastCheck = System.currentTimeMillis()
                        if (putOff && retries < 3) {
                            retries++
                            break
                        }
                        val stamp = withContext(Dispatchers.IO) { GalleryDb.photoStamp(chatsInScope()) }
                        if (stamp.first != total || stamp.second != newest) break
                    }
                    idle = false
                    cursor = TOP
                    continue
                }
                val todo = withContext(Dispatchers.IO) {
                    val seen = FaceDb.scannedOf(page.map { it.first to it.second })
                    page.filter { (it.first to it.second) !in seen }
                }
                var changed = false
                var pausedAt: Triple<Long, Long, Int>? = null
                for (item in todo) {
                    if (!currentCoroutineContext().isActive || !wanted()) break
                    if (reasonToWait() != null) {
                        pausedAt = item
                        break
                    }
                    if (pendingDeletes.isNotEmpty()) {
                        centres = withContext(Dispatchers.IO) {
                            drainDeletes()
                            loadCentres()
                        }
                        changed = true
                    }
                    _state.value = State(true, looked, total, faces, null)
                    try {
                        val before = touched.size
                        if (look(engine, centres, item.first, item.second, item.third)) {
                            looked++
                            changed = true
                            if (touched.size > before) faces++
                        } else {
                            putOff = true
                        }
                        failures = 0
                        // A short rest between photos keeps the app smooth while it works.
                        delay(120)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "A photo couldn't be looked at", e)
                        putOff = true
                        // The people in memory may be ahead of what was saved: read them again.
                        centres = withContext(Dispatchers.IO) { loadCentres() }
                        if (++failures >= 10) {
                            _state.value = State(false, looked, total, faces, error = "Faces couldn't be found in your photos just now. People tries again next time you open CloudRoll.")
                            if (changed) bump()
                            return
                        }
                    }
                }
                // Carry on after the last photo of the page, or from the one that was paused on.
                cursor = pausedAt?.let { it.third to it.second + 1 } ?: page.last().let { it.third to it.second }
                if (touched.size >= 40) centres = mergePass(centres, touched)
                if (changed) bump()
            }
        } finally {
            withContext(NonCancellable) { engine.close() }
            idle = false
            _state.update { it.copy(running = false) }
        }
    }

    /** The size of a photo to look at: the smallest at least 720 pixels across, else the largest. */
    private fun pick(sizes: Array<PhotoSize>): PhotoSize? =
        sizes.filter { maxOf(it.width, it.height) >= 720 }.minByOrNull { it.width * it.height } ?: sizes.maxByOrNull { it.width * it.height }

    /**
     * Looks at one photo. True when it is done with (saved, with or without faces); false when it
     * should be tried again on a later walk (Telegram busy, the photo didn't arrive).
     */
    private suspend fun look(engine: FaceEngine, centres: MutableList<Centre>, chat: Long, msg: Long, date: Int): Boolean {
        val c = Tg.client ?: return false
        val photo = when (val r = c.getMessage(chatId = chat, messageId = msg)) {
            is TdlResult.Success -> (r.result.content as? MessagePhoto)?.photo
            // Gone from Telegram: noted as looked at. Anything else (a flood wait, a restart) waits for later.
            is TdlResult.Failure -> if (r.code == 400 || r.code == 404) null else return false
        }
        val size = photo?.sizes?.let { pick(it) }
        if (size == null) {
            withContext(Dispatchers.IO) { FaceDb.savePhoto(chat, msg, date, emptyList()) }
            return true
        }
        val file = size.photo
        val hadIt = file.local.isDownloadingCompleted
        try {
            // Lowest priority: what you look at in the app downloads first. A photo that doesn't
            // arrive in two minutes is tried again on a later walk.
            val path = withTimeoutOrNull(120_000) { Tg.localPath(file, priority = 1) } ?: return false
            val bitmap = withContext(Dispatchers.IO) { decode(path, 1280) }
            if (bitmap == null) {
                withContext(Dispatchers.IO) { FaceDb.savePhoto(chat, msg, date, emptyList()) }
                return true
            }
            // The photo itself is left to the garbage collector: if looking is stopped half way, face
            // finding may still be reading it.
            val found = engine.analyze(bitmap)
            try {
                withContext(Dispatchers.IO) { savePeople(centres, chat, msg, date, found) }
            } finally {
                found.forEach { it.picture.recycle() }
            }
            return true
        } finally {
            // Downloaded only to look for faces: Telegram's cache doesn't keep it.
            if (!hadIt) withContext(NonCancellable) { c.deleteFile(fileId = file.id) }
        }
    }

    private fun decode(path: String, max: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })
    }

    /** Gives each face a person (or a new one) and saves the photo's faces, all in one go. */
    private fun savePeople(centres: MutableList<Centre>, chat: Long, msg: Long, date: Int, found: List<FoundFace>) {
        if (found.isEmpty()) {
            FaceDb.savePhoto(chat, msg, date, emptyList())
            return
        }
        FaceDb.tx {
            // One person can't be twice in the same photo.
            val inPhoto = HashSet<Long>()
            val faces = found.map { f ->
                val open = centres.filter { !it.locked && it.id !in inPhoto }
                val i = FaceMath.assign(f.emb, open.map { it.unit })
                val who = if (i >= 0) {
                    open[i]
                } else {
                    val id = FaceDb.newPerson(f.emb.copyOf(), 0)
                    Centre(id, FloatArray(FaceMath.DIM), 0, named = false, locked = false, hidden = false).also { centres += it }
                }
                inPhoto += who.id
                FaceMath.add(who.sum, f.emb)
                who.count++
                who.refresh()
                FaceDb.saveSum(who.id, who.sum, who.count)
                FaceDb.NewFace(f.box, f.quality, f.emb, who.id)
            }
            val ids = FaceDb.savePhoto(chat, msg, date, faces)
            // A small picture for each person's best few faces, used as their picture.
            faces.forEachIndexed { k, nf ->
                val better = nf.quality > FaceDb.coverQuality(nf.person)
                if (better || FaceDb.cropCount(nf.person) < 6) {
                    if (savePicture(ids[k], found[k].picture)) {
                        FaceDb.markCrop(ids[k])
                        if (better) FaceDb.setCover(nf.person, ids[k], nf.quality)
                    }
                }
            }
            faces.forEach { touched += it.person }
        }
    }

    private fun savePicture(faceId: Long, picture: Bitmap): Boolean = try {
        val f = coverFile(faceId)
        f.parentFile?.mkdirs()
        FileOutputStream(f).use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    } catch (e: Exception) {
        false
    }

    /**
     * Joins people found apart who are clearly one: never two you named, never ones you hid or took
     * out by hand. With [only], just pairs with someone in it (people who got faces lately); null
     * compares everyone.
     */
    private suspend fun mergePass(centres: List<Centre>, only: Set<Long>?): MutableList<Centre> = withContext(Dispatchers.IO) {
        val eligible = centres.filter { it.count >= 2 }
        val pairs = FaceMath.mergePairs(
            eligible.map { it.id to it.sum },
            named = eligible.filter { it.named }.mapTo(HashSet()) { it.id },
            locked = eligible.filter { it.locked || it.hidden }.mapTo(HashSet()) { it.id },
            only = only?.toSet(),
        )
        for ((into, from) in pairs) runCatching { FaceDb.merge(into, from) }
        touched.clear()
        if (pairs.isNotEmpty()) bump()
        loadCentres()
    }

    // ---- Your changes ----

    fun rename(person: Long, name: String) = change { FaceDb.rename(person, name) }

    fun setHidden(person: Long, hidden: Boolean) = change { FaceDb.setHidden(person, hidden) }

    /** [from] becomes part of [into]. */
    fun merge(into: Long, from: Long) = change { FaceDb.merge(into, from) }

    /** "Not this person" for these photos. */
    fun removePhotos(person: Long, photos: List<Pair<Long, Long>>) = change {
        photos.forEach { (c, m) -> FaceDb.removeFromPhoto(person, c, m) }
    }

    /** Messages deleted in Telegram: their faces and face pictures go too. */
    fun messagesDeleted(chatId: Long, messageIds: LongArray) {
        if (!::appContext.isInitialized || messageIds.isEmpty() || !FaceDb.ready) return
        scope.launch {
            val hadFaces = withContext(Dispatchers.IO) { runCatching { FaceDb.hasFaces(chatId, messageIds) }.getOrDefault(false) }
            when {
                !hadFaces -> withContext(Dispatchers.IO) { runCatching { FaceDb.forgetScanned(chatId, messageIds) } }
                // A scan is on: it tidies them between photos instead of starting over.
                job?.isActive == true -> pendingDeletes += chatId to messageIds
                else -> change { FaceDb.removeMessages(chatId, messageIds).forEach { coverFile(it).delete() } }
            }
        }
    }

    /**
     * Runs a change while no photo is being looked at (the scan keeps people in memory), then lets
     * the scan read them again.
     */
    private fun change(block: () -> Unit) {
        if (!::appContext.isInitialized) return
        scope.launch {
            lock.withLock {
                val wasRunning = job?.isActive == true
                job?.cancelAndJoin()
                withContext(Dispatchers.IO) { runCatching { block() }.onFailure { Log.w(TAG, "Change failed", it) } }
                bump()
                if (wasRunning && (inFront || inJob)) start()
            }
        }
    }
}
