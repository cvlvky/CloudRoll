package com.cvlvky.cloudroll.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.cvlvky.cloudroll.data.Db
import com.cvlvky.cloudroll.data.Match
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.movies.ReelPulse
import com.cvlvky.cloudroll.movies.TgMovies
import com.cvlvky.cloudroll.player.ActiveVideo
import com.cvlvky.cloudroll.player.CastSupport
import com.cvlvky.cloudroll.player.Music
import com.cvlvky.cloudroll.player.Players
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.tg.guessMime
import com.cvlvky.cloudroll.tg.tdFileUri
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import com.cvlvky.cloudroll.player.PlayerLook

/** The container type for the player, from Telegram's MIME type or the file name. */
fun streamType(m: TgMedia): String? {
    val t = if (m.mime.isBlank() || m.mime == "application/octet-stream") guessMime(m.fileName) else m.mime
    return t.takeIf { it.startsWith("video/") || it.startsWith("audio/") }
}

/** Films and episodes: long enough to count as watched, and to turn the screen for. */
private const val LONG_VIDEO_MS = 10 * 60_000L

fun savePosition(m: TgMedia, player: Player) {
    if (m.kind == Kind.GIF) return
    val pos = player.currentPosition
    val dur = player.duration.takeIf { it > 0 } ?: 0L
    if (pos <= 0) return
    // Songs and clips start from the beginning each time, and stay out of Continue watching.
    if (dur in 1 until LONG_VIDEO_MS) {
        Db.removePosition(m.key)
        return
    }
    if (dur > 0 && pos >= dur * 0.94) {
        Db.removePosition(m.key)
        Db.markWatched(m.key)
        return
    }
    val title = TgMovies.parsedOf(m)?.title ?: m.displayName
    Db.savePosition(m.key, m.chatId, m.messageId, pos, dur, title)
}

/** What the touch layer shows over the video for a moment. */
@Stable
class VideoHud {
    var icon by mutableStateOf<ImageVector?>(null)
    var text by mutableStateOf("")
    /** 0 to 1 for a bar under the text; below 0 for none. */
    var level by mutableFloatStateOf(-1f)
    var shownAt by mutableLongStateOf(0L)
    /** Seconds skipped by double taps in a row (negative: back). */
    var skip by mutableIntStateOf(0)
    var skipAt by mutableLongStateOf(0L)
    /** True while a finger holds the video at double speed. */
    var fast by mutableStateOf(false)

    fun show(icon: ImageVector, text: String, level: Float = -1f) {
        this.icon = icon
        this.text = text
        this.level = level
        shownAt = SystemClock.uptimeMillis()
    }
}

/** Extra loudness above the phone's maximum volume (up to about 2×), for quiet films. */
@OptIn(UnstableApi::class)
private class Boost(private val player: ExoPlayer) {
    private var enhancer: LoudnessEnhancer? = null
    var amount = 0f
        private set

    fun set(a: Float) {
        amount = a.coerceIn(0f, 1f)
        if (amount <= 0f) {
            enhancer?.enabled = false
            return
        }
        val e = enhancer ?: runCatching { LoudnessEnhancer(player.audioSessionId) }.getOrNull()?.also { enhancer = it } ?: return
        runCatching {
            e.setTargetGain((amount * 900).roundToInt())
            e.enabled = true
        }
    }

    fun release() {
        runCatching { enhancer?.release() }
        enhancer = null
    }
}

/**
 * Touches on the video, like the open-source players Next Player and MX: tap shows the controls,
 * double tap at the sides skips back or forward, a swipe up or down on the left changes brightness
 * and on the right the volume (past the maximum it boosts the sound), a swipe sideways seeks (when
 * the screen is sideways), holding plays at 2×, and pinching fills or fits the screen.
 */
@OptIn(UnstableApi::class)
private class VideoTouch(
    context: Context,
    private val view: PlayerView,
    private val player: ExoPlayer,
    private val activity: Activity?,
    private val hud: VideoHud,
    private val boost: Boost,
    private val seekSwipe: () -> Boolean,
    private val onFit: (Int) -> Unit,
    private val onLockedTap: () -> Unit,
) : View.OnTouchListener {
    private enum class Mode { NONE, BRIGHTNESS, VOLUME, SEEK }

    private var mode = Mode.NONE
    private var startValue = 0f
    private var seekFrom = 0L
    private var seekTarget = -1L
    private var speedBefore = 1f
    private var lastSkipAt = 0L
    private var lastSide = 0
    private var pinch = 1f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val audio = context.getSystemService(AudioManager::class.java)

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (view.isControllerFullyVisible) view.hideController() else view.showController()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val w = view.width.toFloat().coerceAtLeast(1f)
            val side = when {
                e.x < w * 0.38f -> -1
                e.x > w * 0.62f -> 1
                else -> 0
            }
            if (side == 0) {
                if (player.isPlaying) player.pause() else player.play()
                hud.show(if (player.playWhenReady) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (player.playWhenReady) "Play" else "Pause")
                return true
            }
            val step = Prefs.seekStep.value.coerceIn(5, 60)
            val now = SystemClock.uptimeMillis()
            val inARow = side == lastSide && now - lastSkipAt < 1_200 && hud.skip * side > 0
            hud.skip = if (inARow) hud.skip + side * step else side * step
            hud.skipAt = now
            lastSide = side
            lastSkipAt = now
            val dur = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            player.seekTo((player.currentPosition + side * step * 1000L).coerceIn(0L, dur))
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (!player.isPlaying || mode != Mode.NONE) return
            speedBefore = player.playbackParameters.speed
            player.setPlaybackSpeed(2f)
            hud.fast = true
            view.parent?.requestDisallowInterceptTouchEvent(true)
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            val start = e1 ?: return false
            if (hud.fast || pinching()) return false
            val gain = PlayerLook.gestureGain(Prefs.gestureSensitivity.value)
            val dx = e2.x - start.x
            val dy = e2.y - start.y
            if (mode == Mode.NONE) {
                when {
                    abs(dy) > slop && abs(dy) > abs(dx) * 1.3f -> {
                        mode = if (start.x < view.width / 2f) Mode.BRIGHTNESS else Mode.VOLUME
                        startValue = if (mode == Mode.BRIGHTNESS) brightness() else volume()
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    abs(dx) > slop && abs(dx) > abs(dy) * 1.3f && seekSwipe() && player.duration > 0 -> {
                        mode = Mode.SEEK
                        seekFrom = player.currentPosition
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    else -> return false
                }
            }
            val h = view.height.toFloat().coerceAtLeast(1f)
            when (mode) {
                Mode.BRIGHTNESS -> {
                    val b = (startValue - dy / h * 1.3f * gain).coerceIn(0.01f, 1f)
                    setBrightness(b)
                    hud.show(Icons.Filled.Brightness6, "Brightness ${(b * 100).roundToInt()}%", b)
                }
                Mode.VOLUME -> {
                    val v = (startValue - dy / h * 1.6f * gain).coerceIn(0f, 2f)
                    setVolume(v)
                    val icon = if (v <= 0f) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp
                    if (v <= 1f) {
                        hud.show(icon, "Volume ${(v * 100).roundToInt()}%", v)
                    } else {
                        hud.show(icon, "Boost ${(100 + (v - 1f) * 100).roundToInt()}%", 1f)
                    }
                }
                Mode.SEEK -> {
                    val dur = player.duration
                    val span = minOf(dur, (3 * 60_000L * gain).toLong()).toFloat()
                    val target = (seekFrom + (dx / view.width.toFloat().coerceAtLeast(1f)) * span).toLong().coerceIn(0L, dur)
                    seekTarget = target
                    val diff = (target - seekFrom) / 1000
                    val sign = if (diff >= 0) "+" else "−"
                    hud.show(
                        if (diff >= 0) Icons.Filled.FastForward else Icons.Filled.FastRewind,
                        "$sign${Fmt.duration(abs(diff).toInt())}  ·  ${Fmt.durationMs(target)} of ${Fmt.durationMs(dur)}",
                        target.toFloat() / dur,
                    )
                }
                Mode.NONE -> Unit
            }
            return true
        }
    })

    private var scaling = false
    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            scaling = true
            pinch = 1f
            view.parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            pinch *= detector.scaleFactor
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            scaling = false
            when {
                pinch > 1.12f -> {
                    onFit(1)
                    hud.show(Icons.Filled.Fullscreen, "Fill the screen")
                }
                pinch < 0.89f -> {
                    onFit(0)
                    hud.show(Icons.Filled.FullscreenExit, "Fit the screen")
                }
            }
        }
    })

    private fun pinching() = scaling || scaler.isInProgress

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, e: MotionEvent): Boolean {
        if (ActiveVideo.locked.value) {
            if (e.actionMasked == MotionEvent.ACTION_UP) onLockedTap()
            return true
        }
        scaler.onTouchEvent(e)
        if (!pinching() || e.actionMasked == MotionEvent.ACTION_DOWN) taps.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) finish()
        return true
    }

    private fun finish() {
        if (hud.fast) {
            player.setPlaybackSpeed(speedBefore)
            hud.fast = false
        }
        if (mode == Mode.SEEK && seekTarget >= 0) player.seekTo(seekTarget)
        mode = Mode.NONE
        seekTarget = -1L
    }

    private fun brightness(): Float {
        val a = activity?.window?.attributes?.screenBrightness ?: -1f
        if (a >= 0f) return a
        return runCatching { Settings.System.getInt(activity?.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
    }

    private fun setBrightness(b: Float) {
        val w = activity?.window ?: return
        val lp = w.attributes
        lp.screenBrightness = b
        w.attributes = lp
    }

    /** 0 to 1 is the phone's volume; above 1 is boost. */
    private fun volume(): Float {
        val am = audio ?: return 0.5f
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val now = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        return if (now >= 1f) 1f + boost.amount else now
    }

    private fun setVolume(v: Float) {
        val am = audio ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (v <= 1f) {
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0) }
            boost.set(0f)
        } else {
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0) }
            boost.set(v - 1f)
        }
    }
}

/** Subtitles as chosen in Settings and in the player: size, colour, box and height. */
@OptIn(UnstableApi::class)
fun styleSubtitles(
    view: PlayerView,
    size: Int = Prefs.subSize.value,
    box: Boolean = Prefs.subBox.value,
    color: Int = Prefs.subColor.value,
    background: Int = Prefs.subBg.value,
    position: Int = Prefs.subPos.value,
) {
    val sv: SubtitleView = view.subtitleView ?: return
    val fill = PlayerLook.subtitleBackground(if (box) background else 0)
    sv.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * PlayerLook.subtitleScale(size))
    sv.setApplyEmbeddedStyles(false)
    sv.setStyle(
        CaptionStyleCompat(
            color,
            fill,
            android.graphics.Color.TRANSPARENT,
            // Without a box the text needs an outline to stay readable over a bright scene.
            if (fill != 0) CaptionStyleCompat.EDGE_TYPE_NONE else CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            android.graphics.Color.BLACK,
            null,
        ),
    )
    sv.setBottomPaddingFraction(PlayerLook.subtitleBottom(position))
}

/** A name for a sound or subtitle format people know ("Dolby Digital", "DTS"). */
fun codecName(mime: String?): String = when (mime) {
    "audio/ac3" -> "Dolby Digital"
    "audio/eac3", "audio/eac3-joc" -> "Dolby Digital Plus"
    "audio/true-hd" -> "Dolby TrueHD"
    "audio/vnd.dts", "audio/vnd.dts.hd", "audio/vnd.dts.uhd;profile=p2" -> "DTS"
    "audio/mp4a-latm" -> "AAC"
    "audio/mpeg" -> "MP3"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/flac" -> "FLAC"
    "audio/alac" -> "ALAC"
    "application/x-subrip" -> "SRT"
    "text/x-ssa" -> "SSA"
    "text/vtt" -> "WebVTT"
    "application/pgs" -> "PGS (picture)"
    "application/vobsub" -> "VobSub (picture)"
    null -> ""
    else -> mime.substringAfter('/').uppercase()
}

/**
 * One video in the viewer: it streams while TDLib downloads it, remembers where you stopped, and
 * has the touch layer, Cast, background listening and "Up next" for series.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPage(
    m: TgMedia,
    active: Boolean,
    showControls: Boolean,
    onControls: (Boolean) -> Unit,
    onEnded: () -> Unit = {},
    next: TgMedia? = null,
    playAll: Boolean = false,
) {
    val endedNow by rememberUpdatedState(onEnded)
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    if (!active) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            TdImage(m.thumb, m.mini, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        return
    }
    var resumedAt by remember(m.key) { mutableLongStateOf(0L) }
    var ended by remember(m.key) { mutableStateOf(false) }
    var film by remember(m.key) { mutableStateOf<Match?>(null) }
    var soundProblem by remember(m.key) { mutableStateOf<String?>(null) }
    var handedOff by remember(m.key) { mutableStateOf(false) }
    var rotated by remember(m.key) { mutableStateOf(false) }
    val player = remember(m.key) {
        Players.video(ctx).apply {
            setMediaItem(MediaItem.fromUri(tdFileUri(m.file.id, streamType(m))))
            repeatMode = if (m.kind == Kind.GIF) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            val saved = if (Prefs.resumeVideos.value && m.kind != Kind.GIF) Db.position(m.key) else null
            if (saved != null && saved.position > 30_000 && (saved.duration <= 0 || saved.position < saved.duration - 60_000)) {
                seekTo(saved.position)
                resumedAt = saved.position
            }
            setPlaybackSpeed(Prefs.videoSpeed.value / 100f)
            prepare()
            playWhenReady = true
        }
    }
    val subDelay by Prefs.subDelay.flow.collectAsState()
    var appliedDelay by remember(m.key) { mutableIntStateOf(subDelay) }
    LaunchedEffect(subDelay) {
        if (subDelay == appliedDelay) return@LaunchedEffect
        // Debounced: a few taps on the delay button reopen the film once.
        delay(400)
        appliedDelay = subDelay
        val at = player.currentPosition
        val playing = player.playWhenReady
        player.setMediaItem(MediaItem.fromUri(tdFileUri(m.file.id, streamType(m))))
        player.seekTo(at)
        player.prepare()
        player.playWhenReady = playing
    }

    val boost = remember(m.key) { Boost(player) }
    val hud = remember(m.key) { VideoHud() }
    var view by remember(m.key) { mutableStateOf<PlayerView?>(null) }
    val fit by ActiveVideo.fit
    val locked by ActiveVideo.locked
    val gestures by Prefs.videoGestures.flow.collectAsState()
    val subSize by Prefs.subSize.flow.collectAsState()
    val subBox by Prefs.subBox.flow.collectAsState()
    val subColor by Prefs.subColor.flow.collectAsState()
    val subBg by Prefs.subBg.flow.collectAsState()
    val subPos by Prefs.subPos.flow.collectAsState()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val seekSwipe by rememberUpdatedState(landscape)
    var lockButton by remember { mutableStateOf(false) }
    val castingKey by CastSupport.castingKey
    val castConnected by CastSupport.connected
    val castingHere = castingKey == m.key

    DisposableEffect(m.key) {
        ActiveVideo.set(player, m.width, m.height, m)
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                ActiveVideo.sync(activity, isPlaying)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    ActiveVideo.set(player, videoSize.width, videoSize.height, m)
                    // Films turn the screen sideways by themselves (once; turning back is yours).
                    val long = m.duration * 1000L >= LONG_VIDEO_MS || player.duration >= LONG_VIDEO_MS
                    if (!rotated && long && videoSize.width > videoSize.height && Prefs.autoRotate.value) {
                        rotated = true
                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && m.kind != Kind.GIF) {
                    Db.removePosition(m.key)
                    if (player.duration >= LONG_VIDEO_MS) Db.markWatched(m.key)
                    ended = true
                    endedNow()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                soundProblem = if (audio.isNotEmpty() && audio.none { g -> (0 until g.length).any { g.isTrackSupported(it) } }) {
                    codecName(audio.first().getTrackFormat(0).sampleMimeType).ifBlank { "this format" }
                } else {
                    null
                }
            }
        }
        player.addListener(listener)
        onDispose {
            savePosition(m, player)
            player.removeListener(listener)
            ActiveVideo.clear(player)
            ActiveVideo.locked.value = false
            // The next video may already be playing (Play all, or screens overlapping as they slide).
            ActiveVideo.sync(activity, ActiveVideo.isPlaying())
            boost.release()
            player.release()
        }
    }
    LaunchedEffect(m.key) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) savePosition(m, player)
        }
    }
    // Background listening: the sound carries on in the music player while the app is away.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        savePosition(m, player)
        // Closing the small picture-in-picture window means stop; the screen going off, or leaving
        // the app without the small window, means listen on.
        val screenOn = ctx.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val leaving = !ActiveVideo.inPip.value || !screenOn
        if (leaving && Prefs.backgroundAudio.value && player.isPlaying && !castingHere && m.kind != Kind.GIF) {
            Music.playVideoSound(ctx, m, player.currentPosition)
            handedOff = true
        }
        player.pause()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (handedOff) {
            handedOff = false
            Music.takeBack(m.key)?.let {
                player.seekTo(it)
                player.play()
            }
        }
    }
    LaunchedEffect(resumedAt) {
        if (resumedAt > 0) {
            delay(6_000)
            resumedAt = 0
        }
    }
    LaunchedEffect(ended) {
        if (ended && ReelPulse.installed(ctx)) film = TgMovies.matchFor(m)
    }
    LaunchedEffect(lockButton) {
        if (lockButton) {
            delay(2_500)
            lockButton = false
        }
    }
    // A TV connected while this video is on screen: it carries on there.
    var lastTvPosition by remember(m.key) { mutableLongStateOf(-1L) }
    LaunchedEffect(castConnected, m.key) {
        // GIFs and short clips stay on the phone.
        val worthCasting = m.kind != Kind.GIF && (m.duration >= 60 || m.duration == 0)
        if (castConnected && worthCasting && CastSupport.castingKey.value != m.key) {
            val title = TgMovies.parsedOf(m)?.title ?: m.displayName
            if (CastSupport.play(ctx, m, title, player.currentPosition)) {
                player.pause()
            } else {
                toast(ctx, "Connect the phone to the same Wi-Fi as the TV")
            }
        }
    }
    LaunchedEffect(castingHere) {
        if (castingHere) {
            while (true) {
                val p = CastSupport.position()
                if (p > 0) lastTvPosition = p
                delay(1_000)
            }
        } else if (lastTvPosition >= 0) {
            // Back from the TV: the phone carries on from there.
            player.seekTo(lastTvPosition)
            lastTvPosition = -1L
            player.play()
        }
    }
    // "Up next" in the last seconds of an episode (Play all: series and video songs).
    var left by remember(m.key) { mutableLongStateOf(Long.MAX_VALUE) }
    var upNextDismissed by remember(m.key) { mutableStateOf(false) }
    LaunchedEffect(m.key, next) {
        if (next == null || !playAll) return@LaunchedEffect
        while (true) {
            val d = player.duration
            left = if (d > 0) d - player.currentPosition else Long.MAX_VALUE
            delay(500)
        }
    }
    val touch = remember(view, player) {
        view?.let { v ->
            VideoTouch(
                ctx, v, player, activity, hud, boost,
                seekSwipe = { seekSwipe },
                onFit = { ActiveVideo.fit.intValue = it },
                onLockedTap = { lockButton = true },
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setShowSubtitleButton(false)
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> onControls(v == View.VISIBLE) })
                    setFullscreenButtonClickListener { full ->
                        activity?.requestedOrientation =
                            if (full) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                    this.player = player
                    styleSubtitles(this)
                    view = this
                }
            },
            update = {
                it.player = player
                it.useController = showControls && !locked && !castingHere
                it.resizeMode = when (fit) {
                    1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                if (locked) it.hideController()
                it.setOnTouchListener(if (showControls && (gestures || locked) && !castingHere) touch else null)
                // Again when changed in the sound and subtitles sheet.
                styleSubtitles(it, subSize, subBox, subColor, subBg, subPos)
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (showControls) VideoHudOverlay(hud)
        if (showControls && !castingHere && !locked) {
            VideoExtrasRow(
                player = player,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 8.dp, end = 12.dp),
            )
        }
        if (locked && showControls) {
            AnimatedVisibility(lockButton, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.CenterStart).padding(24.dp)) {
                FilledTonalButton(onClick = {
                    ActiveVideo.locked.value = false
                    lockButton = false
                    view?.showController()
                }) {
                    Icon(Icons.Filled.LockOpen, null, Modifier.size(18.dp))
                    Text("  Unlock")
                }
            }
            if (!lockButton) {
                Icon(
                    Icons.Filled.Lock,
                    "Locked",
                    tint = Color.White.copy(alpha = 0.5f),
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp).size(20.dp),
                )
            }
        }
        if (resumedAt > 0 && showControls && !castingHere) {
            Card(
                Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Resumed at ${Fmt.durationMs(resumedAt)}")
                    TextButton(onClick = {
                        player.seekTo(0)
                        resumedAt = 0
                    }) { Text("Start over") }
                }
            }
        }
        val problem = soundProblem
        if (problem != null && showControls && !castingHere) {
            Card(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 72.dp, start = 24.dp, end = 24.dp)) {
                Text(
                    "This video's sound is $problem, which this phone can't play. Pick another sound track under Sound and subtitles, or open the video in another app.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        if (next != null && playAll && !upNextDismissed && left in 1..15_000 && showControls && !castingHere) {
            UpNextCard(
                next = next,
                secondsLeft = (left / 1000).toInt(),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 96.dp),
                onPlay = { endedNow() },
                onDismiss = { upNextDismissed = true },
            )
        }
        val f = film
        if (ended && f != null && showControls) {
            Card(Modifier.align(Alignment.Center).padding(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Finished ${f.title}?", style = MaterialTheme.typography.titleMedium)
                    Text("Log it and rate it in your ReelPulse diary.", style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = {
                            ReelPulse.open(ctx, f.tmdbId)
                            film = null
                        }) { Text("Open in ReelPulse") }
                        TextButton(onClick = { film = null }) { Text("Not now") }
                    }
                }
            }
        }
        if (castingHere) CastOverlay(m)
    }
}

/** The brightness, volume, seek and skip feedback over the video ([always] keeps it up, for tests). */
@Composable
fun VideoHudOverlay(hud: VideoHud, always: Boolean = false) {
    var showMain by remember { mutableStateOf(always) }
    var showSkip by remember { mutableStateOf(always) }
    LaunchedEffect(hud.shownAt) {
        if (hud.shownAt == 0L || always) return@LaunchedEffect
        showMain = true
        delay(900)
        showMain = false
    }
    LaunchedEffect(hud.skipAt) {
        if (hud.skipAt == 0L || always) return@LaunchedEffect
        showSkip = true
        delay(800)
        showSkip = false
    }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(showMain && hud.icon != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Column(
                Modifier
                    .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                hud.icon?.let { Icon(it, null, tint = Color.White, modifier = Modifier.size(30.dp)) }
                Spacer(Modifier.height(6.dp))
                Text(hud.text, color = Color.White, fontWeight = FontWeight.Medium)
                if (hud.level >= 0f) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { hud.level.coerceIn(0f, 1f) },
                        modifier = Modifier.width(140.dp),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.25f),
                    )
                }
            }
        }
        AnimatedVisibility(
            showSkip && hud.skip != 0,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(if (hud.skip < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 40.dp),
        ) {
            Column(
                Modifier
                    .size(108.dp)
                    .background(Color.White.copy(alpha = 0.16f), CircleShape),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(if (hud.skip < 0) Icons.Filled.FastRewind else Icons.Filled.FastForward, null, tint = Color.White)
                Text("${abs(hud.skip)} s", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
        AnimatedVisibility(hud.fast, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp)) {
            Row(
                Modifier
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("2× ", color = Color.White, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Filled.FastForward, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** The next episode or video, a few seconds before this one ends. */
@Composable
fun UpNextCard(next: TgMedia, secondsLeft: Int, modifier: Modifier = Modifier, onPlay: () -> Unit, onDismiss: () -> Unit) {
    Card(modifier.width(260.dp)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 72.dp, height = 42.dp).background(Color.Black, RoundedCornerShape(6.dp))) {
                TdImage(next.thumb, next.mini, Modifier.fillMaxSize(), target = 200)
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text("Up next in $secondsLeft s", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(
                    TgMovies.parsedOf(next)?.let { p -> listOfNotNull(p.title, p.season?.let { s -> "S$s" }, p.episode?.let { e -> "E$e" }).joinToString(" ") } ?: next.displayName,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            TextButton(onClick = onPlay) {
                Icon(Icons.Filled.SkipNext, null, Modifier.size(18.dp))
                Text(" Play now")
            }
        }
    }
}

/** Shown on the phone while the video plays on the TV: play, pause, seek and stop. */
@Composable
private fun CastOverlay(m: TgMedia) {
    val ctx = LocalContext.current
    val device by CastSupport.device
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            if (!dragging) {
                position = CastSupport.position()
                duration = CastSupport.duration()
            }
            playing = CastSupport.isPlaying()
            delay(500)
        }
    }
    CastOverlayContent(
        m = m,
        title = TgMovies.parsedOf(m)?.title ?: m.displayName,
        device = device,
        position = position,
        duration = duration,
        playing = playing,
        onDragging = { dragging = it },
        onSeek = {
            CastSupport.seekTo(it)
            position = it
        },
        onBack10 = { CastSupport.seekTo((CastSupport.position() - 10_000).coerceAtLeast(0)) },
        onForward10 = { CastSupport.seekTo(CastSupport.position() + 10_000) },
        onToggle = { CastSupport.toggle() },
        onStop = { CastSupport.stop(ctx) },
    )
}

/** The TV controls from plain values (also drawn in tests). */
@Composable
fun CastOverlayContent(
    m: TgMedia,
    title: String,
    device: String,
    position: Long,
    duration: Long,
    playing: Boolean,
    onDragging: (Boolean) -> Unit,
    onSeek: (Long) -> Unit,
    onBack10: () -> Unit,
    onForward10: () -> Unit,
    onToggle: () -> Unit,
    onStop: () -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        TdImage(m.thumb, m.mini, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)))
        Column(
            Modifier.align(Alignment.Center).fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.Cast, null, tint = Color.White, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(10.dp))
            Text(
                if (device.isNotBlank()) "Playing on $device" else "Playing on your TV",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(title, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(16.dp))
            Slider(
                value = if (dragging) dragValue else if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = {
                    dragging = true
                    onDragging(true)
                    dragValue = it
                },
                onValueChangeFinished = {
                    onSeek((dragValue * duration).toLong())
                    dragging = false
                    onDragging(false)
                },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(Fmt.durationMs(if (dragging) (dragValue * duration).toLong() else position), color = Color.White, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(Fmt.durationMs(duration), color = Color.White, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                IconButton(onClick = onBack10) { Icon(Icons.Filled.FastRewind, "Back 10 seconds", tint = Color.White) }
                IconButton(onClick = onToggle, modifier = Modifier.size(64.dp).background(Color.White.copy(alpha = 0.15f), CircleShape)) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = onForward10) { Icon(Icons.Filled.FastForward, "Forward 10 seconds", tint = Color.White) }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onStop) { Text("Stop casting", color = Color.White) }
        }
    }
}
