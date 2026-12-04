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
import com.cvlvky.cloudroll.music.MusicLib
import com.cvlvky.cloudroll.tg.Kind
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.pow

/** What the music player is doing, for the mini player and the full player screen. */
data class NowPlaying(
    val active: Boolean = false,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val key: String = "",
    val index: Int = 0,
    val count: Int = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    val sleepAt: Long = 0L,
    val sleepAtEnd: Boolean = false,
    /** True while a video's sound plays here (background listening). */
    val isVideo: Boolean = false,
)

/** One song in the play queue, in the order it plays. */
data class QueueEntry(val index: Int, val key: String, val title: String, val artist: String, val current: Boolean)

/** The app's side of the music player: a controller connected to [PlaybackService]. */
object Music {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var sleepJob: Job? = null
    private var fadeJob: Job? = null

    /** The tracks of the current queue, by key ("chat:message"), for artwork and favourites. */
    private val queueMedia = HashMap<String, TgMedia>()

    private val _state = MutableStateFlow(NowPlaying())
    val state: StateFlow<NowPlaying> = _state

    /** Changes whenever the queue changes (added, removed or moved songs). */
    private val _queueVersion = MutableStateFlow(0)
    val queueVersion: StateFlow<Int> = _queueVersion

    fun current(): TgMedia? = queueMedia[_state.value.key]

    fun media(key: String): TgMedia? = queueMedia[key]

    private var lastRecorded = ""

    /** The volume the song's own replay gain asks for (1 when it asks for none, or the setting is off). */
    private var gainVolume = 1f
    private var lastGainKey = ""

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh(player)
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) _queueVersion.value++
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
            key = key,
            index = p.currentMediaItemIndex,
            count = p.mediaItemCount,
            shuffle = p.shuffleModeEnabled,
            repeat = p.repeatMode,
            speed = p.playbackParameters.speed,
            isVideo = queueMedia[key]?.isVideo == true,
        )
        // Even out the volume: the gain the song's own file asks for.
        if (key.isNotEmpty() && key != lastGainKey) {
            lastGainKey = key
            applyGain(p, key)
        }
        // Recently and Most played: a song counts once each time it starts playing.
        if (key.isNotEmpty() && p.isPlaying && key != lastRecorded) {
            lastRecorded = key
            if (queueMedia[key]?.isAudio == true) scope.launch { withContext(Dispatchers.IO) { runCatching { Db.recordPlay(key) } } }
        }
    }

    /**
     * Evens out the volume: a song whose file asks for a quieter level plays quieter, so a loud
     * master doesn't jump out of a quiet playlist. Only cuts are applied, never boosts, so nothing
     * clips. The gain comes from the file's own tags (REPLAYGAIN_TRACK_GAIN).
     */
    private fun applyGain(p: Player, key: String) {
        val db = if (Prefs.replayGain.value) MusicLib.gainOf(key) else 0f
        gainVolume = if (db < -0.05f) 10f.pow(db / 20f).coerceIn(0.05f, 1f) else 1f
        if (fadeJob?.isActive != true) p.volume = gainVolume
    }

    /** Re-reads the gain, for when the setting is turned on or off. */
    fun refreshVolume() {
        val c = controller ?: return
        applyGain(c, _state.value.key)
    }

    private fun toItem(m: TgMedia): MediaItem {
        val artist = when {
            m.performer.isNotBlank() -> m.performer
            else -> Tg.chatTitle(m.chatId)
        }
        val meta = MediaMetadata.Builder()
            .setTitle(m.displayName)
            .setArtist(artist)
            .setAlbumTitle(Tg.chatTitle(m.chatId))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(Bundle().apply {
                putLong("chatId", m.chatId)
                putString("mime", m.mime.ifBlank { if (m.isVideo) "video/mp4" else "audio/mpeg" })
            })
            .build()
        return MediaItem.Builder()
            .setMediaId("${m.chatId}:${m.messageId}:${m.file.id}")
            .setMediaMetadata(meta)
            .build()
    }

    /** Plays [list] from [index], replacing the queue. */
    fun play(ctx: Context, list: List<TgMedia>, index: Int, shuffle: Boolean = false) {
        val tracks = list.filter { it.isAudio }
        if (tracks.isEmpty()) return
        val start = tracks.indexOfFirst { it.key == list.getOrNull(index)?.key }.coerceAtLeast(0)
        queueMedia.clear()
        tracks.forEach { queueMedia[it.key] = it }
        fadeJob?.cancel()
        withController(ctx) { c ->
            c.volume = gainVolume
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(tracks.map(::toItem), if (shuffle) 0 else start, 0L)
            c.prepare()
            c.play()
        }
    }

    /**
     * Keeps a video's sound going here when the app leaves the screen (background listening).
     * The video player hands over its place; [takeBack] returns it.
     */
    fun playVideoSound(ctx: Context, m: TgMedia, positionMs: Long) {
        queueMedia.clear()
        queueMedia[m.key] = m
        fadeJob?.cancel()
        withController(ctx) { c ->
            c.volume = gainVolume
            c.shuffleModeEnabled = false
            c.setMediaItems(listOf(toItem(m)), 0, positionMs)
            c.prepare()
            c.play()
        }
    }

    /** If [key]'s sound is playing here, stops it and returns where it got to. */
    fun takeBack(key: String): Long? {
        val c = controller ?: return null
        val item = c.currentMediaItem ?: return null
        if (item.mediaId.substringBeforeLast(':') != key) return null
        val pos = c.currentPosition
        c.stop()
        c.clearMediaItems()
        return pos
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) pause() else resume()
    }

    /** Fades out over a moment, then pauses (straight away when fades are off). */
    fun pause() {
        val c = controller ?: return
        fadeJob?.cancel()
        if (!Prefs.fadePlay.value) {
            c.pause()
            return
        }
        fadeJob = scope.launch {
            val from = c.volume
            for (i in 1..8) {
                c.volume = from * (1f - i / 8f)
                delay(28)
            }
            c.pause()
            c.volume = gainVolume
        }
    }

    /** Plays, fading in when fades are on. */
    fun resume() {
        val c = controller ?: return
        fadeJob?.cancel()
        if (!Prefs.fadePlay.value) {
            c.volume = gainVolume
            c.play()
            return
        }
        fadeJob = scope.launch {
            c.volume = 0f
            c.play()
            for (i in 1..10) {
                delay(30)
                c.volume = gainVolume * i / 10f
            }
        }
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
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setSpeed(speed: Float) {
        controller?.setPlaybackSpeed(speed)
    }

    fun stop() {
        val c = controller ?: return
        fadeJob?.cancel()
        c.stop()
        c.clearMediaItems()
        c.volume = gainVolume
        cancelSleep()
    }

    // ---- The queue ----

    /** The songs in the order they play (shuffle order when shuffle is on). */
    fun queue(): List<QueueEntry> {
        val c = controller ?: return emptyList()
        val tl = c.currentTimeline
        if (tl.isEmpty) return emptyList()
        val out = ArrayList<QueueEntry>()
        var i = tl.getFirstWindowIndex(c.shuffleModeEnabled)
        var guard = 0
        while (i != androidx.media3.common.C.INDEX_UNSET && guard++ < 5_000) {
            val item = c.getMediaItemAt(i)
            val key = item.mediaId.substringBeforeLast(':')
            out += QueueEntry(i, key, item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty(), i == c.currentMediaItemIndex)
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        return out
    }

    fun playAt(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) {
            c.seekTo(index, 0L)
            c.play()
        }
    }

    fun removeAt(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    fun move(from: Int, to: Int) {
        val c = controller ?: return
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to)
    }

    /** Puts songs right after the one playing (or starts them when nothing plays). */
    fun playNext(ctx: Context, list: List<TgMedia>) {
        val tracks = list.filter { it.isAudio }
        if (tracks.isEmpty()) return
        if (!_state.value.active) {
            play(ctx, tracks, 0)
            return
        }
        tracks.forEach { queueMedia[it.key] = it }
        withController(ctx) { c -> c.addMediaItems(c.currentMediaItemIndex + 1, tracks.map(::toItem)) }
    }

    /** Adds songs at the end of the queue (or starts them when nothing plays). */
    fun addToQueue(ctx: Context, list: List<TgMedia>) {
        val tracks = list.filter { it.isAudio }
        if (tracks.isEmpty()) return
        if (!_state.value.active) {
            play(ctx, tracks, 0)
            return
        }
        tracks.forEach { queueMedia[it.key] = it }
        withController(ctx) { c -> c.addMediaItems(tracks.map(::toItem)) }
    }

    // ---- Sleep timer ----

    /** Pauses after [minutes] minutes, or at the end of this track when [minutes] is 0. */
    fun sleep(minutes: Int) {
        sleepJob?.cancel()
        if (minutes == 0) {
            _state.value = _state.value.copy(sleepAt = 0L, sleepAtEnd = true)
            val startIndex = controller?.currentMediaItemIndex ?: return
            sleepJob = scope.launch {
                while (true) {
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
            delay(minutes * 60_000L - 8_000L)
            // The last seconds fade out, so sleep doesn't cut a song off sharply.
            val c = controller
            if (c != null && c.isPlaying) {
                for (i in 1..40) {
                    c.volume = 1f - i / 40f
                    delay(200)
                }
                c.pause()
                c.volume = 1f
            } else {
                delay(8_000L)
                controller?.pause()
            }
            _state.value = _state.value.copy(sleepAt = 0L)
        }
    }

    fun cancelSleep() {
        sleepJob?.cancel()
        sleepJob = null
        controller?.let { if (it.volume < 1f && fadeJob?.isActive != true) it.volume = 1f }
        _state.value = _state.value.copy(sleepAt = 0L, sleepAtEnd = false)
    }

    fun isFavourite(key: String) = Prefs.isFavourite(key)

    fun kindOfCurrent(): Kind? = current()?.kind
}
