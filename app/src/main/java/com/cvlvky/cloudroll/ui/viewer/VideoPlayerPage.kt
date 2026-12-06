package com.cvlvky.cloudroll.ui.viewer

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.player.ActiveVideo
import com.cvlvky.cloudroll.player.Aspect
import com.cvlvky.cloudroll.player.Subtitles
import com.cvlvky.cloudroll.player.VideoPlayback
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.ui.TdImage
import kotlinx.coroutines.delay

/** The subtitle colours offered in the player, in the same order as the setting. */
val SubtitleColors = listOf(Color.White, Color(0xFFFFE24B), Color(0xFF8CF3A6), Color(0xFF7FE7FF), Color(0xFF101010))

/**
 * One video in the viewer: the surface, the gestures, the controls and the sheets.
 *
 * It draws nothing of its own about the film; [VideoPlayback] owns the player so that rotation,
 * picture-in-picture and the lock screen all see the same session.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerPage(
    m: TgMedia,
    active: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onEnded: () -> Unit,
    onBack: () -> Unit,
    onFindSubtitle: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit,
    onChat: () -> Unit,
    onTelegram: () -> Unit,
    onChrome: (Boolean) -> Unit,
) {
    if (!active) {
        // A page either side of the one on screen: its picture, nothing running.
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            TdImage(m.thumb, m.mini, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        return
    }

    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val state by VideoPlayback.state.collectAsState()
    val inPip by ActiveVideo.inPip
    val seekStep by Prefs.seekStepSec.flow.collectAsState()
    val sensitivity by Prefs.gestureSensitivity.flow.collectAsState()

    // Subtitle look, read here so the surface updates as the sliders move.
    val subSize by Prefs.subSizePct.flow.collectAsState()
    val subColor by Prefs.subColor.flow.collectAsState()
    val subBg by Prefs.subBgPct.flow.collectAsState()
    val subPos by Prefs.subPosPct.flow.collectAsState()

    var chrome by remember(m.key) { mutableStateOf(true) }
    var remaining by remember(m.key) { mutableStateOf(true) }
    var sheet by remember(m.key) { mutableStateOf<PlayerSheet?>(null) }
    var poke by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(m.key) { VideoPlayback.open(ctx, m) }
    LaunchedEffect(m.key, hasPrev, hasNext) { VideoPlayback.setNeighbours(hasPrev, hasNext) }
    LaunchedEffect(state.playing) { ActiveVideo.sync(activity, state.playing) }
    LaunchedEffect(chrome) { onChrome(chrome) }
    LaunchedEffect(state.ended) { if (state.ended) onEnded() }

    // The controls go away on their own while the film plays; any touch brings them back.
    LaunchedEffect(chrome, poke, state.playing, state.locked) {
        if (chrome && state.playing && !state.locked) {
            delay(3_500)
            chrome = false
        }
    }

    DisposableEffect(m.key) {
        onDispose {
            VideoPlayback.release()
            // The brightness was changed on the app's window: put it back for every other screen.
            activity?.window?.let { window ->
                val attributes = window.attributes
                attributes.screenBrightness = -1f
                window.attributes = attributes
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        // Picture-in-picture is the one case where leaving the app should keep the film going.
        if (!inPip) VideoPlayback.pause()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    keepScreenOn = true
                    resizeMode = resizeModeOf(state.aspect)
                    player = VideoPlayback.player()
                    subtitleView?.let { view ->
                        view.setApplyEmbeddedStyles(false)
                        view.setApplyEmbeddedFontSizes(false)
                    }
                    applySubtitleStyle(this, subSize, subColor, subBg, subPos)
                }
            },
            update = { view ->
                view.player = VideoPlayback.player()
                view.resizeMode = resizeModeOf(state.aspect)
                applySubtitleStyle(view, subSize, subColor, subBg, subPos)
            },
            modifier = Modifier.fillMaxSize(),
        )

        PlayerGestureLayer(
            enabled = !state.locked && state.error == null && !inPip,
            durationMs = state.durationMs,
            positionMs = state.positionMs,
            seekStepMs = seekStep * 1000L,
            sensitivity = sensitivity,
            onTap = {
                chrome = !chrome
                poke++
            },
            onSeekPreview = { preview = it },
            onSeekCommit = { VideoPlayback.seekTo(it) },
            onDoubleTapSeek = { forward ->
                VideoPlayback.seekBy(if (forward) seekStep * 1000L else -seekStep * 1000L)
                chrome = true
                poke++
            },
        )

        PlayerControls(
            state = state.copy(positionMs = preview ?: state.positionMs),
            visible = chrome && !inPip,
            remaining = remaining,
            seekStepSec = seekStep,
            onToggleRemaining = { remaining = !remaining },
            onBack = onBack,
            onPlayPause = {
                VideoPlayback.togglePlayPause()
                poke++
            },
            onSeekTo = { VideoPlayback.seekTo(it) },
            onSeekBy = {
                VideoPlayback.seekBy(it)
                poke++
            },
            onPrev = onPrev,
            onNext = onNext,
            onLock = {
                VideoPlayback.setLocked(!state.locked)
                chrome = !state.locked
            },
            onSpeed = { sheet = PlayerSheet.SPEED },
            onAspect = { sheet = PlayerSheet.ASPECT },
            onSubtitles = { sheet = PlayerSheet.SUBTITLES },
            onAudio = { sheet = PlayerSheet.AUDIO },
            onSettings = { sheet = PlayerSheet.SETTINGS },
            onRotate = {
                activity?.requestedOrientation = when (activity?.requestedOrientation) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                    -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
                poke++
            },
            onPip = {
                runCatching { activity?.enterPictureInPictureMode(ActiveVideo.params(false)) }
            },
            onRetry = { VideoPlayback.retry() },
            onOpenExternal = onShare,
            onSave = onSave,
            onShare = onShare,
            onInfo = onInfo,
            onChat = onChat,
            onTelegram = onTelegram,
        )

        PlayerSheetHost(
            sheet = sheet,
            state = state,
            onDismiss = {
                sheet = null
                poke++
            },
            onSpeed = { VideoPlayback.setSpeed(it) },
            onAspect = { VideoPlayback.setAspect(it) },
            onAudio = { VideoPlayback.selectAudio(it) },
            onText = { VideoPlayback.selectText(it) },
            onTextOff = { VideoPlayback.textOff() },
            onFindSubtitle = {
                sheet = null
                onFindSubtitle()
            },
            onClearSubtitle = { VideoPlayback.clearSubtitle(m) },
        )
    }
}

private fun resizeModeOf(aspect: Aspect): Int = when (aspect) {
    Aspect.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    Aspect.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    Aspect.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    Aspect.WIDE -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
}

/** Puts the chosen size, colour, background and height on the subtitle renderer. */
@OptIn(UnstableApi::class)
private fun applySubtitleStyle(view: PlayerView, sizePct: Int, colorIndex: Int, bgPct: Int, positionPct: Int) {
    val sub = view.subtitleView ?: return
    val foreground = SubtitleColors.getOrElse(colorIndex) { Color.White }.toArgb()
    val background = android.graphics.Color.argb((bgPct * 255 / 100).coerceIn(0, 255), 0, 0, 0)
    sub.setStyle(
        CaptionStyleCompat(
            foreground,
            background,
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            android.graphics.Color.BLACK,
            null,
        ),
    )
    sub.setFractionalTextSize(0.0533f * (sizePct / 100f))
    sub.setBottomPaddingFraction((positionPct / 100f).coerceIn(0f, 0.45f))
}

/** The subtitle a video already has, for the viewer's dialog to show as chosen. */
fun storedSubtitleName(m: TgMedia): String? = Subtitles.find(m.key)?.name
