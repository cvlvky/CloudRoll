package com.cvlvky.cloudroll.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.cvlvky.cloudroll.data.Db
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.data.QueueRow
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.Repo
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the music player is doing, for the mini player and the full player screen. */
data class NowPlaying(
    val active: Boolean = false,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val key: String = "",
    val index: Int = 0,
    val count: Int = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    val sleepAt: Long = 0L,
    val sleepAtEnd: Boolean = false,
)

/**
 * The app's side of the music player: a controller connected to [PlaybackService].
 *
 * The service still owns the player and the media session; this object adds the queue the listener
 * can change, the queue surviving a restart, play counts, the fade between tracks and the sleep
 * timer. Nothing here touches the audio path, so streaming, lock-screen controls and Bluetooth
 * buttons behave exactly as before.
 */
object Music {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var sleepJob: Job? = null
    private var fadeJob: Job? = null
    private var saveJob: Job? = null
    private var resolving: String? = null

    /** The tracks of the current queue, by media id, for artwork and favourites. */
    private val queueMedia = HashMap<String, TgMedia>()

    private val _state = MutableStateFlow(NowPlaying())
    val state: StateFlow<NowPlaying> = _state

    /** The queue as rows, so the player can show, reorder and remove it. */
    private val _queue = MutableStateFlow<List<QueueRow>>(emptyList())
    val queue: StateFlow<List<QueueRow>> = _queue

    fun current(): TgMedia? = queueMedia[_state.value.key]

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh(player)

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val c = controller ?: return
            refresh(c)
            mediaItem?.let { item ->
                val row = rowOf(item)
                scope.launch(Dispatchers.IO) { runCatching { Db.bumpPlay(row) } }
                fadeIn()
            }
            persistSoon()
        }
    }

    fun connect(ctx: Context) {
        if (future != null) return
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val f = MediaController.Builder(ctx, token).buildAsync()
        future = f
        f.addListener({
            val c = try {
                f.get()
            } catch (e: Exception) {
                future = null
                return@addListener
            }
            controller = c
            c.addListener(listener)
            c.setPlaybackSpeed(Prefs.musicSpeedPct.value / 100f)
            restore(c)
            refresh(c)
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun withController(ctx: Context, action: (MediaController) -> Unit) {
        val c = controller
        if (c != null) {
            action(c)
        } else {
            pending.add(action)
            connect(ctx)
        }
    }

    private fun refresh(p: Player) {
        val item = p.currentMediaItem
        val md = p.mediaMetadata
        val key = item?.mediaId?.substringBeforeLast(':').orEmpty()
        _state.value = _state.value.copy(
            active = p.mediaItemCount > 0,
            playing = p.isPlaying,
            buffering = p.playbackState == Player.STATE_BUFFERING,
            title = md.title?.toString().orEmpty(),
            artist = md.artist?.toString().orEmpty(),
            album = md.albumTitle?.toString().orEmpty(),
            key = key,
            index = p.currentMediaItemIndex,
            count = p.mediaItemCount,
            shuffle = p.shuffleModeEnabled,
            repeat = p.repeatMode,
            speed = p.playbackParameters.speed,
        )
        _queue.value = (0 until p.mediaItemCount).map { rowOf(p.getMediaItemAt(it)) }
        resolveArtwork(key)
        fadeTick()
    }

    /** Artwork and favourites need the Telegram media; fetch it once per track. */
    private fun resolveArtwork(key: String) {
        if (key.isBlank() || queueMedia.containsKey(key) || resolving == key) return
        resolving = key
        val chatId = key.substringBefore(':').toLongOrNull() ?: return
        val messageId = key.substringAfter(':').toLongOrNull() ?: return
        scope.launch {
            val m = runCatching { Repo.media(chatId, messageId) }.getOrNull()
            if (m != null) queueMedia[m.key] = m
            resolving = null
            if (m != null) _state.value = _state.value.copy(key = _state.value.key)
        }
    }

    // ---- Building media items ----

    private fun artistOf(m: TgMedia): String = if (m.performer.isNotBlank()) m.performer else Tg.chatTitle(m.chatId)

    private fun toItem(m: TgMedia): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(m.displayName)
            .setArtist(artistOf(m))
            .setAlbumTitle(Tg.chatTitle(m.chatId))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(Bundle().apply {
                putLong("chatId", m.chatId)
                putLong("messageId", m.messageId)
                putString("mime", m.mime)
                putInt("duration", m.duration)
                putString("album", Tg.chatTitle(m.chatId))
            })
            .build()
        return MediaItem.Builder()
            .setMediaId("${m.chatId}:${m.messageId}:${m.file.id}")
            .setMediaMetadata(meta)
            .build()
    }

    private fun toItem(r: QueueRow): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(r.title.ifBlank { "Track" })
            .setArtist(r.artist)
            .setAlbumTitle(r.album)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(Bundle().apply {
                putLong("chatId", r.chatId)
                putLong("messageId", r.messageId)
                putString("mime", r.mime)
                putInt("duration", r.duration)
                putString("album", r.album)
            })
            .build()
        return MediaItem.Builder()
            .setMediaId("${r.chatId}:${r.messageId}:${r.fileId}")
            .setMediaMetadata(meta)
            .build()
    }

    private fun rowOf(item: MediaItem): QueueRow {
        val parts = item.mediaId.split(':')
        val chatId = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val messageId = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        val fileId = parts.getOrNull(2)?.toIntOrNull() ?: 0
        val extras = item.mediaMetadata.extras
        return QueueRow(
            key = "$chatId:$messageId",
            chatId = chatId,
            messageId = messageId,
            fileId = fileId,
            title = item.mediaMetadata.title?.toString().orEmpty(),
            artist = item.mediaMetadata.artist?.toString().orEmpty(),
            album = extras?.getString("album") ?: item.mediaMetadata.albumTitle?.toString().orEmpty(),
            duration = extras?.getInt("duration") ?: 0,
            mime = extras?.getString("mime").orEmpty(),
        )
    }

    // ---- Playing ----

    /** Plays [list] from [index], replacing the queue. */
    fun play(ctx: Context, list: List<TgMedia>, index: Int, shuffle: Boolean = false) {
        val tracks = list.filter { it.isAudio }
        if (tracks.isEmpty()) return
        val start = tracks.indexOfFirst { it.key == list.getOrNull(index)?.key }.coerceAtLeast(0)
        queueMedia.clear()
        tracks.forEach { queueMedia[it.key] = it }
        withController(ctx) { c ->
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(tracks.map(::toItem), if (shuffle) 0 else start, 0L)
            c.prepare()
            c.play()
        }
    }

    /** Plays a queue that was stored as rows: recently played, an artist, an album. */
    fun playRows(ctx: Context, rows: List<QueueRow>, index: Int, shuffle: Boolean = false) {
        if (rows.isEmpty()) return
        withController(ctx) { c ->
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(rows.map(::toItem), if (shuffle) 0 else index.coerceIn(0, rows.lastIndex), 0L)
            c.prepare()
            c.play()
        }
    }

    /** Adds songs to the end of the queue, without stopping what is playing. */
    fun addToQueue(ctx: Context, tracks: List<TgMedia>) {
        val songs = tracks.filter { it.isAudio }
        if (songs.isEmpty()) return
        songs.forEach { queueMedia[it.key] = it }
        withController(ctx) { c ->
            if (c.mediaItemCount == 0) {
                c.setMediaItems(songs.map(::toItem), 0, 0L)
                c.prepare()
            } else {
                c.addMediaItems(songs.map(::toItem))
            }
        }
        persistSoon()
    }

    /** Puts songs straight after the one playing. */
    fun playNext(ctx: Context, tracks: List<TgMedia>) {
        val songs = tracks.filter { it.isAudio }
        if (songs.isEmpty()) return
        songs.forEach { queueMedia[it.key] = it }
        withController(ctx) { c ->
            if (c.mediaItemCount == 0) {
                c.setMediaItems(songs.map(::toItem), 0, 0L)
                c.prepare()
                c.play()
            } else {
                c.addMediaItems(c.currentMediaItemIndex + 1, songs.map(::toItem))
            }
        }
        persistSoon()
    }

    /** Moves the track at [from] to [to], for the drag in the queue. */
    fun moveItem(from: Int, to: Int) {
        val c = controller ?: return
        if (from == to || from !in 0 until c.mediaItemCount || to !in 0 until c.mediaItemCount) return
        c.moveMediaItem(from, to)
        persistSoon()
    }

    fun removeItem(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        if (c.mediaItemCount == 1) {
            clearQueue()
            return
        }
        c.removeMediaItem(index)
        persistSoon()
    }

    fun clearQueue() {
        val c = controller ?: return
        c.stop()
        c.clearMediaItems()
        queueMedia.clear()
        _queue.value = emptyList()
        cancelSleep()
        scope.launch(Dispatchers.IO) { runCatching { Db.clearQueue() } }
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        val c = controller ?: return
        if (c.currentPosition > 4_000) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
    }

    fun position(): Long = controller?.currentPosition ?: 0L

    fun duration(): Long = controller?.duration?.takeIf { it > 0 } ?: 0L

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
        persistSoon()
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        persistSoon()
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        controller?.setPlaybackSpeed(clamped)
        Prefs.musicSpeedPct.value = (clamped * 100).toInt()
    }

    fun stop() {
        val c = controller ?: return
        c.stop()
        c.clearMediaItems()
        queueMedia.clear()
        _queue.value = emptyList()
        cancelSleep()
        scope.launch(Dispatchers.IO) { runCatching { Db.clearQueue() } }
    }

    // ---- Queue survival ----

    /** Saves the queue a second after it changes, and on every track change. */
    private fun persistSoon() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1_000)
            persistNow()
        }
    }

    fun persistNow() {
        val c = controller ?: return
        val rows = (0 until c.mediaItemCount).map { rowOf(c.getMediaItemAt(it)) }
        val index = c.currentMediaItemIndex
        val position = c.currentPosition
        val shuffle = c.shuffleModeEnabled
        val repeat = c.repeatMode
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (rows.isEmpty()) Db.clearQueue() else Db.saveQueue(rows, index, position, shuffle, repeat)
            }
        }
    }

    /** Puts back the queue from the last run, paused where it was left. */
    private fun restore(c: MediaController) {
        if (c.mediaItemCount > 0) return
        scope.launch {
            val saved = runCatching { Db.loadQueue() }.getOrNull() ?: return@launch
            if (saved.rows.isEmpty() || c.mediaItemCount > 0) return@launch
            val items = saved.rows.map(::toItem)
            c.shuffleModeEnabled = saved.shuffle
            c.repeatMode = saved.repeat
            c.setMediaItems(items, saved.current.coerceIn(0, items.lastIndex), saved.position.coerceAtLeast(0L))
            c.prepare()
            c.playWhenReady = false
            refresh(c)
        }
    }

    // ---- Fade between tracks ----

    /**
     * Fades the next track in, and the current one out, over [Prefs.crossfadeSec] seconds.
     * ExoPlayer plays one track at a time, so this is a fade at each end of a track rather than an
     * overlap of two; gapless files still join without a gap.
     */
    private fun fadeIn() {
        val ms = Prefs.crossfadeSec.value * 1000L
        val c = controller ?: return
        fadeJob?.cancel()
        if (ms <= 0) {
            c.volume = 1f
            return
        }
        fadeJob = scope.launch {
            val steps = 20
            for (i in 1..steps) {
                c.volume = i / steps.toFloat()
                delay(ms / steps)
            }
            c.volume = 1f
        }
    }

    /** Runs while the track plays: ramps the volume down over the last seconds when a fade is set. */
    private fun fadeTick() {
        val ms = Prefs.crossfadeSec.value * 1000L
        val c = controller ?: return
        if (ms <= 0 || !c.isPlaying) return
        val duration = c.duration
        if (duration <= 0) return
        val left = duration - c.currentPosition
        if (left in 0..ms && fadeJob?.isActive != true) {
            c.volume = (left.toFloat() / ms).coerceIn(0f, 1f)
        }
    }

    // ---- Sleep timer ----

    /** Pauses after [minutes] minutes, or at the end of this track when [minutes] is 0. */
    fun sleep(minutes: Int) {
        sleepJob?.cancel()
        if (minutes == 0) {
            _state.value = _state.value.copy(sleepAt = 0L, sleepAtEnd = true)
            val startIndex = controller?.currentMediaItemIndex ?: return
            sleepJob = scope.launch {
                while (isActive) {
                    delay(500)
                    val c = controller ?: break
                    val left = c.duration - c.currentPosition
                    if (c.currentMediaItemIndex != startIndex || (c.duration > 0 && left < 600)) {
                        c.pause()
                        break
                    }
                }
                _state.value = _state.value.copy(sleepAtEnd = false)
            }
            return
        }
        val at = System.currentTimeMillis() + minutes * 60_000L
        _state.value = _state.value.copy(sleepAt = at, sleepAtEnd = false)
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            controller?.pause()
            _state.value = _state.value.copy(sleepAt = 0L)
        }
    }

    fun cancelSleep() {
        sleepJob?.cancel()
        sleepJob = null
        _state.value = _state.value.copy(sleepAt = 0L, sleepAtEnd = false)
    }

    fun isFavourite(key: String) = Prefs.isFavourite(key)

    fun kindOfCurrent(): Kind? = current()?.kind
}
