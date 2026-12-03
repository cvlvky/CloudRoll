package com.cvlvky.cloudroll.faces

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.util.Log
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.GalleryDb
import com.cvlvky.cloudroll.gallery.IndexSync
import com.cvlvky.cloudroll.tg.ChatKind
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.orNull
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.PhotoSize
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
 * person, all on this phone. It works while the app is open, newest photos first, on Wi-Fi unless
 * you allow mobile data, and not on a low battery. Photos it downloads only for this are removed
 * from Telegram's cache again.
 */
object FaceScan {
    private const val TAG = "FaceScan"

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

    private class Centre(val id: Long, val sum: FloatArray, var count: Int, val named: Boolean, val locked: Boolean) {
        var unit: FloatArray = FaceMath.normalize(sum)
        fun refresh() {
            unit = FaceMath.normalize(sum)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.w(TAG, "Face work failed", e) })
    private val lock = Mutex()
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

    /** CloudRoll came to the screen (start looking, when People is on) or left it (stop). */
    fun appInFront(front: Boolean) {
        inFront = front
        if (front) start() else if (!inJob) stop()
    }

    /**
     * The charging job's turn: looks until [deadline] or until every photo is done, then stops
     * unless CloudRoll is open.
     */
    suspend fun runForJob(deadline: Long) {
        if (!::appContext.isInitialized || !Prefs.faceGroups.value) return
        inJob = true
        try {
            start()
            while (System.currentTimeMillis() < deadline) {
                delay(5_000)
                if (job?.isActive != true || _state.value.done) break
            }
        } finally {
            jobStopped()
        }
    }

    /** The job's time is up (or Android ended it). */
    fun jobStopped() {
        inJob = false
        if (!inFront) stop()
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        FaceDb.init(appContext)
    }

    private fun bump() {
        _version.value = _version.value + 1
    }

    fun coverFile(faceId: Long): File = File(File(appContext.filesDir, "faces"), "$faceId.jpg")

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
            // People still on: start again from the newest photo.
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
        synchronized(this) {
            if (job?.isActive == true) return
            job = scope.launch { run() }
        }
    }

    fun stop() {
        synchronized(this) {
            job?.cancel()
            job = null
        }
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
        !inFront && !inJob -> "Paused while CloudRoll is closed"
        Tg.client == null -> "Waiting for Telegram"
        batteryLow() -> "Paused while the battery is low"
        metered() && !Prefs.faceMobile.value && !mobileThisTime -> "Waiting for Wi-Fi"
        else -> null
    }

    /** The chats People looks at: your private chats, groups and Saved Messages; channels only if you chose. */
    private fun chatsInScope(): Set<Long> {
        val me = Tg.me.value?.id
        val hidden = Prefs.hiddenChats.value.mapNotNull { it.toLongOrNull() }.toSet()
        return Tg.listedChats().filter { c ->
            c.id !in hidden && (c.id == me || c.kind != ChatKind.CHANNEL || Prefs.faceChannels.value)
        }.mapTo(HashSet()) { it.id }
    }

    private suspend fun run() {
        // Just opened: Telegram may still be signing in.
        if (withTimeoutOrNull(60_000) { while (!usable()) delay(1_000) } == null) return
        Tg.loadArchivedChats()
        val engine = withContext(Dispatchers.IO) { runCatching { FaceEngine(appContext) } }.getOrElse { e ->
            Log.w(TAG, "Face finder failed to start", e)
            _state.value = State(error = "Faces can't be found on this phone.")
            return
        }
        try {
            var centres = withContext(Dispatchers.IO) { FaceDb.sums().map { Centre(it.id, it.sum, it.count, it.named, it.locked) }.toMutableList() }
            var cursor = Int.MAX_VALUE to Long.MAX_VALUE
            var sinceMerge = 0
            while (currentCoroutineContext().isActive) {
                if (!usable() || !Prefs.faceGroups.value) break
                val chats = chatsInScope()
                val total = withContext(Dispatchers.IO) { GalleryDb.photoCount(chats) }
                val looked = withContext(Dispatchers.IO) { FaceDb.scannedCount() }.coerceAtMost(total)
                val faces = withContext(Dispatchers.IO) { FaceDb.faceCount() }
                val wait = reasonToWait()
                if (wait != null) {
                    _state.value = State(false, looked, total, faces, wait)
                    delay(30_000)
                    continue
                }
                // The next photos not looked at yet, newest first.
                val page = withContext(Dispatchers.IO) { GalleryDb.photosBefore(chats, cursor.first, cursor.second, 120) }
                if (page.isEmpty()) {
                    // Reached the oldest: done until new photos are indexed (or ten minutes pass).
                    _state.value = State(false, looked, total, faces, null)
                    if (sinceMerge > 0) {
                        centres = mergePass(centres)
                        sinceMerge = 0
                    }
                    val v = IndexSync.version.value
                    withTimeoutOrNull(10 * 60_000L) { IndexSync.version.first { it != v } }
                    delay(5_000)
                    cursor = Int.MAX_VALUE to Long.MAX_VALUE
                    continue
                }
                val last = page.last()
                cursor = last.third to last.second
                val todo = withContext(Dispatchers.IO) {
                    val seen = FaceDb.scannedOf(page.map { it.first to it.second })
                    page.filter { (it.first to it.second) !in seen }
                }
                var changed = false
                for ((k, item) in todo.withIndex()) {
                    val (chat, msg, date) = item
                    if (!currentCoroutineContext().isActive || reasonToWait() != null) break
                    _state.value = State(true, looked + k, total, faces, null)
                    try {
                        changed = true
                        if (look(engine, centres, chat, msg, date)) sinceMerge++
                        // A short rest between photos keeps the app smooth while it works.
                        delay(120)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "A photo couldn't be looked at", e)
                        // The people in memory may be ahead of what was saved: read them again.
                        centres = withContext(Dispatchers.IO) { FaceDb.sums().map { Centre(it.id, it.sum, it.count, it.named, it.locked) }.toMutableList() }
                    }
                }
                if (sinceMerge >= 40) {
                    centres = mergePass(centres)
                    sinceMerge = 0
                }
                if (changed) bump()
            }
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) { engine.close() }
            _state.update { it.copy(running = false) }
        }
    }

    /** The size of a photo to look at: the smallest at least 720 pixels across, else the largest. */
    private fun pick(sizes: Array<PhotoSize>): PhotoSize? =
        sizes.filter { maxOf(it.width, it.height) >= 720 }.minByOrNull { it.width * it.height } ?: sizes.maxByOrNull { it.width * it.height }

    /** Looks at one photo; true when it had faces. A photo that is gone is noted as looked at. */
    private suspend fun look(engine: FaceEngine, centres: MutableList<Centre>, chat: Long, msg: Long, date: Int): Boolean {
        val c = Tg.client ?: return false
        val message = c.getMessage(chatId = chat, messageId = msg).orNull()
        val photo = (message?.content as? MessagePhoto)?.photo
        val size = photo?.sizes?.let { pick(it) }
        if (size == null) {
            withContext(Dispatchers.IO) { FaceDb.savePhoto(chat, msg, date, emptyList()) }
            return false
        }
        val file = size.photo
        val hadIt = file.local.isDownloadingCompleted
        try {
            // Lowest priority: what you look at in the app downloads first. A photo that doesn't
            // arrive in two minutes is tried again on a later pass.
            val path = withTimeoutOrNull(120_000) { Tg.localPath(file, priority = 1) } ?: return false
            val bitmap = withContext(Dispatchers.IO) { decode(path, 1280) }
            if (bitmap == null) {
                withContext(Dispatchers.IO) { FaceDb.savePhoto(chat, msg, date, emptyList()) }
                return false
            }
            val found = try {
                engine.analyze(bitmap)
            } finally {
                bitmap.recycle()
            }
            try {
                withContext(Dispatchers.IO) { savePeople(centres, chat, msg, date, found) }
            } finally {
                found.forEach { it.picture.recycle() }
            }
            return found.isNotEmpty()
        } finally {
            // Downloaded only to look for faces: Telegram's cache doesn't keep it.
            if (!hadIt) withContext(kotlinx.coroutines.NonCancellable) { c.deleteFile(fileId = file.id) }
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
                    Centre(id, FloatArray(FaceMath.DIM), 0, named = false, locked = false).also { centres += it }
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
        }
    }

    private fun savePicture(faceId: Long, picture: Bitmap): Boolean = try {
        val f = coverFile(faceId)
        f.parentFile?.mkdirs()
        FileOutputStream(f).use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    } catch (e: Exception) {
        false
    }

    /** Joins people found apart who are clearly one (never two you named). */
    private suspend fun mergePass(centres: MutableList<Centre>): MutableList<Centre> = withContext(Dispatchers.IO) {
        val eligible = centres.filter { it.count >= 2 }
        val pairs = FaceMath.mergePairs(
            eligible.map { it.id to it.sum },
            eligible.filter { it.named }.mapTo(HashSet()) { it.id },
            eligible.filter { it.locked }.mapTo(HashSet()) { it.id },
        )
        for ((into, from) in pairs) runCatching { FaceDb.merge(into, from) }
        if (pairs.isNotEmpty()) bump()
        FaceDb.sums().map { Centre(it.id, it.sum, it.count, it.named, it.locked) }.toMutableList()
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
                if (wasRunning) start()
            }
        }
    }
}
