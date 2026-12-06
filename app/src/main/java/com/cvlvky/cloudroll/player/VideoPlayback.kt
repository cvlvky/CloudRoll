package com.cvlvky.cloudroll.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.cvlvky.cloudroll.MainActivity
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.movies.TgMovies
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.Repo
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * The one video playing in the app.
 *
 * Everything that used to live inside the page composable now lives here: the player, its session,
 * the resume point, the track lists, the error retry. A page only opens, draws and closes it, which
 * is what makes rotation, picture-in-picture and lock-screen controls behave the same everywhere.
 *
 * Streaming is unchanged: the player still reads a `tdfile://` address and [com.cvlvky.cloudroll.tg.TdDataSource]
 * asks TDLib for the bytes at the position it needs.
 */
@OptIn(UnstableApi::class)
object VideoPlayback {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var built: VideoPlayerFactory.Built? = null
    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private var media: TgMedia? = null
    private var appContext: Context? = null
    private var ticker: Job? = null
    private var subtitleJob: Job? = null
    private var lastSaveAt = 0L
    private var retried = false
    private var currentSubs: List<MediaItem.SubtitleConfiguration> = emptyList()
    private var trackRefs = HashMap<String, Pair<TrackGroup, Int>>()

    private val _state = MutableStateFlow(VideoUiState())
    val state: StateFlow<VideoUiState> = _state

    /** The live player, for the surface that draws it. */
    fun player(): Player? = player

    // ---- Opening and closing ----

    /** Opens [m], continuing where it was left when the viewer asks for that. */
    suspend fun open(ctx: Context, m: TgMedia) {
        val app = ctx.applicationContext
        appContext = app
        if (media?.key == m.key && player != null) return
        releasePlayer()
        media = m
        retried = false
        currentSubs = emptyList()
        trackRefs = HashMap()
        lastSaveAt = 0L

        val start = if (Prefs.resumeVideos.value && m.kind != Kind.GIF) {
            withContext(Dispatchers.IO) { Positions.resumeAt(m.key) }
        } else {
            0L
        }
        val title = TgMovies.parsedOf(m)?.title ?: m.displayName
        _state.value = VideoUiState(
            title = title,
            chat = Tg.chatTitle(m.chatId),
            aspect = Aspect.of(Prefs.videoAspect.value),
            speed = Prefs.videoSpeedPct.value / 100f,
            durationMs = m.duration * 1000L,
        )

        val b = VideoPlayerFactory.build(app)
        built = b
        player = b.player
        b.player.repeatMode = VideoPlayerFactory.repeatModeFor(m)
        b.player.addListener(listener)
        b.player.setPlaybackSpeed(Prefs.videoSpeedPct.value / 100f)
        b.player.setMediaItem(videoItem(m, emptyList()), start.coerceAtLeast(0L))
        b.player.prepare()
        b.player.playWhenReady = true

        buildSession(app)
        ActiveVideo.set(b.player, m.width, m.height)
        startTicker()
        if (Subtitles.find(m.key) != null) loadStoredSubtitle(m)
    }

    /** Stops the video and remembers where it was. */
    fun release() {
        val m = media
        val p = player
        if (m != null && p != null) {
            val position = runCatching { p.currentPosition }.getOrDefault(0L)
            val duration = runCatching { p.duration }.getOrDefault(0L).coerceAtLeast(0L)
            Positions.save(m, position, duration, _state.value.title)
            Positions.flush()
        }
        releasePlayer()
        media = null
        _state.value = VideoUiState()
    }

    private fun releasePlayer() {
        ticker?.cancel()
        ticker = null
        subtitleJob?.cancel()
        subtitleJob = null
        session?.runCatching { release() }
        session = null
        player?.let {
            ActiveVideo.clear(it)
            it.removeListener(listener)
            runCatching { it.release() }
        }
        player = null
        built = null
    }

    private fun buildSession(ctx: Context) {
        val p = player ?: return
        val open = PendingIntent.getActivity(
            ctx,
            0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = runCatching { MediaSession.Builder(ctx, p).setSessionActivity(open).build() }.getOrNull()
    }

    // ---- Playback ----

    fun togglePlayPause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            p.play()
        }
    }

    fun play() {
        player?.play()
    }

    fun pause() {
        player?.pause()
    }

    fun seekTo(ms: Long) {
        val p = player ?: return
        val duration = p.duration.takeIf { it > 0 } ?: 0L
        p.seekTo(SeekMath.clamp(ms, duration))
        _state.update { it.copy(positionMs = SeekMath.clamp(ms, duration)) }
    }

    fun seekBy(deltaMs: Long) {
        val p = player ?: return
        seekTo(p.currentPosition + deltaMs)
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3f)
        player?.setPlaybackSpeed(clamped)
        Prefs.videoSpeedPct.value = (clamped * 100).toInt()
        _state.update { it.copy(speed = clamped) }
    }

    fun setAspect(aspect: Aspect) {
        Prefs.videoAspect.value = aspect.ordinal
        _state.update { it.copy(aspect = aspect) }
    }

    fun setLocked(locked: Boolean) {
        _state.update { it.copy(locked = locked) }
    }

    fun setNeighbours(hasPrev: Boolean, hasNext: Boolean) {
        if (_state.value.hasPrev != hasPrev || _state.value.hasNext != hasNext) {
            _state.update { it.copy(hasPrev = hasPrev, hasNext = hasNext) }
        }
    }

    // ---- Audio and subtitle tracks ----

    fun selectAudio(id: String) {
        val (group, index) = trackRefs[id] ?: return
        val selector = built?.selector ?: return
        selector.setParameters(
            selector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(TrackSelectionOverride(group, index)),
        )
        group.getFormat(index).language?.takeIf { it.isNotBlank() }?.let { Prefs.audioLang.value = it }
    }

    fun selectText(id: String) {
        val (group, index) = trackRefs[id] ?: return
        val selector = built?.selector ?: return
        selector.setParameters(
            selector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group, index)),
        )
        group.getFormat(index).language?.takeIf { it.isNotBlank() }?.let { Prefs.textLang.value = it }
    }

    /** Turns every subtitle track off, embedded and external alike. */
    fun textOff() {
        val selector = built?.selector ?: return
        selector.setParameters(
            selector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT),
        )
        Prefs.textLang.value = ""
    }

    /** Uses a subtitle file from the chat, now and next time this video opens. */
    fun useSubtitle(m: TgMedia, entry: Subtitles.Entry) {
        Subtitles.remember(entry)
        if (media?.key != m.key) return
        subtitleJob?.cancel()
        subtitleJob = scope.launch {
            val config = subtitleConfig(entry) ?: return@launch
            applySubtitle(listOf(config), entry.name)
        }
    }

    /** Forgets the subtitle file chosen for this video. */
    fun clearSubtitle(m: TgMedia) {
        Subtitles.forget(m.key)
        if (media?.key != m.key) return
        applySubtitle(emptyList(), null)
    }

    /** Moves the text earlier or later; applied by re-reading the same subtitle track. */
    fun setSubtitleDelay(ms: Int) {
        val clamped = ms.coerceIn(-30_000, 30_000)
        Prefs.subDelayMs.value = clamped
        val m = media ?: return
        if (currentSubs.isNotEmpty()) applySubtitle(currentSubs, _state.value.externalSubtitle)
        else if (_state.value.hasTextTracks) {
            // Embedded tracks are parsed again with the new delay.
            val p = player ?: return
            val at = p.currentPosition
            val playing = p.playWhenReady
            p.setMediaItem(videoItem(m, emptyList()), at)
            p.prepare()
            p.playWhenReady = playing
        }
    }

    private fun loadStoredSubtitle(m: TgMedia) {
        val entry = Subtitles.find(m.key) ?: return
        subtitleJob?.cancel()
        subtitleJob = scope.launch {
            val config = subtitleConfig(entry) ?: return@launch
            applySubtitle(listOf(config), entry.name)
        }
    }

    private suspend fun subtitleConfig(entry: Subtitles.Entry): MediaItem.SubtitleConfiguration? {
        val path = withContext(Dispatchers.IO) {
            val found = Repo.media(entry.chatId, entry.messageId) ?: return@withContext null
            Tg.localPath(found.file, 24)
        } ?: return null
        val file = File(path)
        if (!file.exists()) return null
        return MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(file))
            .setMimeType(entry.mime)
            .setLanguage("und")
            .setLabel(entry.name)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
    }

    private fun applySubtitle(configs: List<MediaItem.SubtitleConfiguration>, label: String?) {
        val p = player ?: return
        val m = media ?: return
        currentSubs = configs
        val at = runCatching { p.currentPosition }.getOrDefault(0L)
        val playing = p.playWhenReady
        p.setMediaItem(videoItem(m, configs), at)
        p.prepare()
        p.playWhenReady = playing
        _state.update { it.copy(externalSubtitle = label) }
    }

    // ---- Errors ----

    fun retry() {
        val p = player ?: return
        val m = media ?: return
        val at = _state.value.positionMs
        retried = false
        _state.update { it.copy(error = null, canRetry = false, recovering = true) }
        p.setMediaItem(videoItem(m, currentSubs), at)
        p.prepare()
        p.playWhenReady = true
        _state.update { it.copy(recovering = false) }
    }

    private fun onError(e: PlaybackException) {
        val m = media ?: return
        val p = player ?: return
        if (!retried) {
            // One silent recovery: reopen at the same place, which restarts TDLib's window.
            retried = true
            val at = runCatching { p.currentPosition }.getOrDefault(_state.value.positionMs)
            _state.update { it.copy(recovering = true, error = null, canRetry = false) }
            p.setMediaItem(videoItem(m, currentSubs), at)
            p.prepare()
            p.playWhenReady = true
            _state.update { it.copy(recovering = false) }
            return
        }
        _state.update {
            it.copy(
                error = readable(e),
                canRetry = true,
                playing = false,
                buffering = false,
                recovering = false,
            )
        }
    }

    private fun readable(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        -> "This phone has no decoder for this video's format."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> "The connection to Telegram dropped."
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        -> "Telegram would not send this file."
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        -> "Telegram stopped sending this file."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        -> "The file is damaged and cannot be read."
        else -> "Playback stopped unexpectedly."
    }

    // ---- Live state ----

    private val listener = object : Player.Listener {
        override fun onEvents(p: Player, events: Player.Events) = push(p)

        override fun onTracksChanged(tracks: Tracks) = pushTracks(tracks)

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _state.update { it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height) }
            ActiveVideo.set(player, videoSize.width, videoSize.height)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                val m = media ?: return
                if (m.kind != Kind.GIF) Positions.forget(m.key)
                _state.update { it.copy(ended = true, playing = false, buffering = false) }
            }
        }

        override fun onPlayerError(error: PlaybackException) = onError(error)
    }

    private fun push(p: Player) {
        val duration = p.duration.takeIf { it > 0 } ?: _state.value.durationMs
        _state.update {
            it.copy(
                playing = p.isPlaying,
                buffering = p.playbackState == Player.STATE_BUFFERING,
                ended = p.playbackState == Player.STATE_ENDED,
                positionMs = p.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                bufferedMs = p.bufferedPosition.coerceAtLeast(0L),
                speed = p.playbackParameters.speed,
            )
        }
    }

    private fun pushTracks(tracks: Tracks) {
        val refs = HashMap<String, Pair<TrackGroup, Int>>()
        val audio = ArrayList<TrackChoice>()
        val text = ArrayList<TrackChoice>()

        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO && group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val id = "${group.type}:${System.identityHashCode(group.mediaTrackGroup)}:$i"
                refs[id] = group.mediaTrackGroup to i
                val (name, detail) = describe(format)
                val choice = TrackChoice(
                    id = id,
                    label = name,
                    detail = detail,
                    selected = group.isTrackSelected(i),
                    supported = group.isTrackSupported(i),
                )
                if (group.type == C.TRACK_TYPE_AUDIO) audio += choice else text += choice
            }
        }
        trackRefs = refs
        _state.update { it.copy(audioTracks = audio, textTracks = text) }
    }

    /** "Malayalam · eac3 · 6ch" for a track, in the words a viewer recognises. */
    private fun describe(format: Format): Pair<String, String> {
        val lang = format.language?.takeIf { it.isNotBlank() && it != "und" }
        val name = lang?.let { tag ->
            runCatching { Locale.forLanguageTag(tag).displayLanguage }.getOrNull()
                ?.takeIf { it.isNotBlank() && !it.equals(tag, ignoreCase = true) }
                ?: tag.uppercase(Locale.ROOT)
        } ?: "Default"

        val bits = ArrayList<String>()
        format.label?.takeIf { it.isNotBlank() }?.let(bits::add)
        format.codecs?.takeIf { it.isNotBlank() }?.let(bits::add)
        if (format.channelCount in 2..16) bits += "${format.channelCount}ch"
        if (format.roleFlags and C.ROLE_FLAG_COMMENTARY != 0) bits += "commentary"
        if (format.roleFlags and C.ROLE_FLAG_CAPTION != 0) bits += "for captions"
        if (format.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0) bits += "describes video"
        return name to bits.joinToString(" · ")
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val p = player ?: break
                val m = media
                if (p.isPlaying && m != null) {
                    val duration = p.duration.takeIf { it > 0 } ?: 0L
                    val position = p.currentPosition
                    _state.update {
                        it.copy(
                            positionMs = position.coerceAtLeast(0L),
                            durationMs = if (duration > 0) duration else it.durationMs,
                            bufferedMs = p.bufferedPosition.coerceAtLeast(0L),
                        )
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastSaveAt > 5_000) {
                        lastSaveAt = now
                        Positions.save(m, position, duration, _state.value.title)
                    }
                }
                delay(200)
            }
        }
    }
}
