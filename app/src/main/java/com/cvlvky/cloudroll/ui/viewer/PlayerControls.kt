package com.cvlvky.cloudroll.ui.viewer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cvlvky.cloudroll.player.VideoUiState
import com.cvlvky.cloudroll.util.Fmt

/** The player's accent, the same in light and dark: the picture underneath is always dark. */
val PlayerAccent = Color(0xFF7CB6FF)

/**
 * The controls over a video: a top bar, a centre row and a seek bar with the times.
 *
 * The composable only draws [VideoUiState] and reports taps upwards, so it can be rendered in a
 * screenshot test without a player, and every button on it does something real.
 */
@Composable
fun PlayerControls(
    state: VideoUiState,
    visible: Boolean,
    remaining: Boolean,
    seekStepSec: Int,
    onToggleRemaining: () -> Unit,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onLock: () -> Unit,
    onSpeed: () -> Unit,
    onAspect: () -> Unit,
    onSubtitles: () -> Unit,
    onAudio: () -> Unit,
    onSettings: () -> Unit,
    onRotate: () -> Unit,
    onPip: () -> Unit,
    onRetry: () -> Unit,
    onOpenExternal: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit,
    onChat: () -> Unit,
    onTelegram: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        // The picture is clean when the controls are away: only a hairline of progress stays.
        AnimatedVisibility(
            visible = !visible && !state.locked && state.error == null,
            enter = fadeIn(tween(400)),
            exit = fadeOut(tween(150)),
        ) {
            IdleProgress(state)
        }

        AnimatedVisibility(
            visible = visible && !state.locked && state.error == null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it / 12 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 12 },
        ) {
            Chrome(
                state = state,
                remaining = remaining,
                seekStepSec = seekStepSec,
                onToggleRemaining = onToggleRemaining,
                onBack = onBack,
                onPlayPause = onPlayPause,
                onSeekTo = onSeekTo,
                onSeekBy = onSeekBy,
                onPrev = onPrev,
                onNext = onNext,
                onLock = onLock,
                onSpeed = onSpeed,
                onAspect = onAspect,
                onSubtitles = onSubtitles,
                onAudio = onAudio,
                onSettings = onSettings,
                onRotate = onRotate,
                onPip = onPip,
                onSave = onSave,
                onShare = onShare,
                onInfo = onInfo,
                onChat = onChat,
                onTelegram = onTelegram,
            )
        }

        // Locked: one small button brings the controls back, nothing else responds.
        AnimatedVisibility(
            visible = state.locked,
            enter = fadeIn(tween(200)) + scaleIn(tween(200)),
            exit = fadeOut(tween(150)) + scaleOut(tween(150)),
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Box(
                Modifier
                    .statusBarsPadding()
                    .padding(16.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = onLock)
                    .padding(12.dp),
            ) {
                Icon(Icons.Filled.Lock, "Unlock the controls", tint = Color.White)
            }
        }

        if (state.recovering) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 24.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Reconnecting…", color = Color.White, fontSize = 12.sp)
            }
        }

        state.error?.let { message ->
            ErrorCard(
                message = message,
                canRetry = state.canRetry,
                onRetry = onRetry,
                onOpenExternal = onOpenExternal,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun IdleProgress(state: VideoUiState) {
    Box(
        Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val fraction = if (state.durationMs > 0) state.progress else 0f
        Canvas(Modifier.fillMaxWidth().height(2.dp)) {
            drawRect(Color.White.copy(alpha = 0.18f))
            drawRect(PlayerAccent, size = Size(size.width * fraction, size.height))
        }
    }
}

@Composable
private fun Chrome(
    state: VideoUiState,
    remaining: Boolean,
    seekStepSec: Int,
    onToggleRemaining: () -> Unit,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onLock: () -> Unit,
    onSpeed: () -> Unit,
    onAspect: () -> Unit,
    onSubtitles: () -> Unit,
    onAudio: () -> Unit,
    onSettings: () -> Unit,
    onRotate: () -> Unit,
    onPip: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit,
    onChat: () -> Unit,
    onTelegram: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent))),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(
                        state.title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val sub = buildString {
                        if (state.chat.isNotBlank()) append(state.chat)
                        if (state.videoWidth > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("${state.videoWidth}×${state.videoHeight}")
                        }
                    }
                    if (sub.isNotBlank()) {
                        Text(sub, color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onClick = onPip) { Icon(Icons.Filled.PictureInPictureAlt, "Play in a small window", tint = Color.White) }
                IconButton(onClick = onRotate) { Icon(Icons.Filled.ScreenRotation, "Turn the screen", tint = Color.White) }
                IconButton(onClick = onLock) { Icon(Icons.Filled.LockOpen, "Lock the controls", tint = Color.White) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More", tint = Color.White) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        MenuRow("Save to phone", Icons.Filled.Download) { menu = false; onSave() }
                        MenuRow("Share", Icons.Filled.Share) { menu = false; onShare() }
                        MenuRow("Details", Icons.Filled.Info) { menu = false; onInfo() }
                        MenuRow("Open chat", Icons.Filled.Chat) { menu = false; onChat() }
                        MenuRow("Open in Telegram", Icons.Filled.OpenInNew) { menu = false; onTelegram() }
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.hasPrev) {
                IconButton(onClick = onPrev) {
                    Icon(Icons.Filled.SkipPrevious, "Previous video", tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }
            Spacer(Modifier.width(if (state.hasPrev) 0.dp else 48.dp))
            StepButton(icon = Icons.Filled.Replay10, label = "${seekStepSec}s back") { onSeekBy(-seekStepSec * 1000L) }
            Spacer(Modifier.width(18.dp))
            PlayPause(state.playing, state.buffering, onPlayPause)
            Spacer(Modifier.width(18.dp))
            StepButton(icon = Icons.Filled.Forward10, label = "${seekStepSec}s forward") { onSeekBy(seekStepSec * 1000L) }
            Spacer(Modifier.width(if (state.hasNext) 0.dp else 48.dp))
            if (state.hasNext) {
                IconButton(onClick = onNext) {
                    Icon(Icons.Filled.SkipNext, "Next video", tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))))
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 8.dp),
        ) {
            PlayerSeekBar(
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                bufferedMs = state.bufferedMs,
                enabled = state.hasDuration,
                onSeek = onSeekTo,
            )
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Fmt.durationMs(state.positionMs),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (remaining && state.hasDuration) "-" + Fmt.durationMs(state.remainingMs) else Fmt.durationMs(state.durationMs),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleRemaining)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Action(
                    icon = Icons.Filled.Speed,
                    label = if (state.speed == 1f) "Speed" else "${trimSpeed(state.speed)}×",
                    onClick = onSpeed,
                )
                Action(
                    icon = Icons.Filled.AspectRatio,
                    label = state.aspect.label,
                    onClick = onAspect,
                )
                Action(
                    icon = Icons.Filled.ClosedCaption,
                    label = "Subtitles",
                    active = state.subtitleOn,
                    onClick = onSubtitles,
                )
                if (state.hasAudioChoices) {
                    Action(icon = Icons.Filled.Audiotrack, label = "Audio", onClick = onAudio)
                }
                Action(icon = Icons.Filled.Tune, label = "Settings", onClick = onSettings)
            }
        }
    }
}

private fun trimSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) speed.toInt().toString() else String.format(java.util.Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')

@Composable
private fun PlayPause(playing: Boolean, buffering: Boolean, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (playing) 1f else 1.04f, tween(220), label = "playScale")
    Box(contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(72.dp).clip(CircleShape),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black),
        ) {
            AnimatedContent(
                targetState = playing,
                transitionSpec = { (fadeIn(tween(120)) + scaleIn(tween(160), initialScale = 0.8f)) togetherWith (fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.8f)) },
                label = "playIcon",
            ) { isPlaying ->
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size((34 * scale).dp),
                )
            }
        }
        if (buffering) {
            CircularProgressIndicator(
                Modifier.size(80.dp),
                color = PlayerAccent,
                strokeWidth = 2.dp,
            )
        }
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(52.dp)) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(34.dp))
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Icon(icon, label, tint = if (active) PlayerAccent else Color.White, modifier = Modifier.size(22.dp))
        Text(
            label,
            color = if (active) PlayerAccent else Color.White.copy(alpha = 0.85f),
            fontSize = 10.sp,
            maxLines = 1,
        )
    }
}

/**
 * The seek bar: played part, downloaded part, and a thumb that follows the finger.
 * Dragging shows the time it will land on instead of jumping the video around.
 */
@Composable
private fun PlayerSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    var widthPx by remember { mutableStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragMs by remember { mutableLongStateOf(0L) }
    val shown = if (dragging) dragMs else positionMs
    val fraction = if (durationMs > 0) (shown.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val buffered = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val density = LocalDensity.current
    val thumbRadius = with(density) { 7.dp.toPx() }

    Box(Modifier.fillMaxWidth().height(34.dp), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .onSizeChanged { widthPx = it.width }
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        fun at(x: Float): Long =
                            if (widthPx <= 0) 0L else ((x / widthPx).coerceIn(0f, 1f) * durationMs).toLong()
                        dragging = true
                        dragMs = at(down.position.x)
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            dragMs = at(change.position.x)
                            change.consume()
                        }
                        val target = dragMs
                        dragging = false
                        onSeek(target)
                    }
                },
        ) {
            val cy = size.height / 2f
            val trackHeight = 4.dp.toPx()
            drawLine(
                Color.White.copy(alpha = 0.28f),
                Offset(thumbRadius, cy),
                Offset(size.width - thumbRadius, cy),
                strokeWidth = trackHeight,
                cap = StrokeCap.Round,
            )
            if (buffered > 0f) {
                drawLine(
                    Color.White.copy(alpha = 0.45f),
                    Offset(thumbRadius, cy),
                    Offset(thumbRadius + (size.width - 2 * thumbRadius) * buffered, cy),
                    strokeWidth = trackHeight,
                    cap = StrokeCap.Round,
                )
            }
            if (fraction > 0f) {
                drawLine(
                    PlayerAccent,
                    Offset(thumbRadius, cy),
                    Offset(thumbRadius + (size.width - 2 * thumbRadius) * fraction, cy),
                    strokeWidth = trackHeight,
                    cap = StrokeCap.Round,
                )
            }
            drawCircle(
                Color.White,
                radius = if (dragging) thumbRadius * 1.45f else thumbRadius,
                center = Offset(thumbRadius + (size.width - 2 * thumbRadius) * fraction, cy),
            )
        }
        if (dragging) {
            val bubbleWidth = 64.dp
            val x = with(density) { (widthPx * fraction).toDp() } - bubbleWidth / 2
            Text(
                Fmt.durationMs(dragMs),
                color = Color.Black,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(x = x.coerceIn((-8).dp, with(density) { widthPx.toDp() } - bubbleWidth + 8.dp), y = (-16).dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(PlayerAccent)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ErrorCard(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onOpenExternal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .padding(24.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.78f))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("This video can't play", color = Color.White, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            message,
            color = Color.White.copy(alpha = 0.78f),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canRetry) {
                TextButton(onClick = onRetry) {
                    Icon(Icons.Filled.Refresh, null, tint = PlayerAccent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Try again", color = PlayerAccent)
                }
            }
            TextButton(onClick = onOpenExternal) {
                Icon(Icons.Filled.OpenInNew, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open with another app", color = Color.White)
            }
        }
    }
}

/** The label shown in a corner when a gesture changes brightness or volume. */
@Composable
fun GestureBadge(icon: ImageVector, text: String, modifier: Modifier = Modifier, width: Dp = 160.dp) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.66f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .width(width)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.25f)),
        )
    }
}

@Composable
private fun MenuRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, null, modifier = Modifier.size(20.dp)) },
        onClick = onClick,
    )
}
