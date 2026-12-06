package com.cvlvky.cloudroll.ui.viewer

import android.app.Activity
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cvlvky.cloudroll.player.SeekMath
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** What a gesture is currently changing, drawn in the middle of the screen. */
private sealed interface Hud {
    data class Seek(val target: Long, val deltaMs: Long) : Hud
    data class Level(val icon: ImageVector, val title: String, val fraction: Float) : Hud
    data class Step(val forward: Boolean, val seconds: Int) : Hud
}

/**
 * The touch layer over a video.
 *
 * Left side up and down is brightness, right side is volume, across is a seek that only happens
 * when the finger lifts, and a double tap on either side jumps by the chosen step. A swipe that
 * starts within [EDGE_DP] of a screen edge is left alone, so the gallery can still page between
 * videos without fighting the seek gesture.
 */
@Composable
fun PlayerGestureLayer(
    enabled: Boolean,
    durationMs: Long,
    positionMs: Long,
    seekStepMs: Long,
    sensitivity: Int,
    onTap: () -> Unit,
    onSeekPreview: (Long?) -> Unit,
    onSeekCommit: (Long) -> Unit,
    onDoubleTapSeek: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    var hud by remember { mutableStateOf<Hud?>(null) }
    var hudToken by remember { mutableStateOf(0) }
    val ripple = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var rippleSide by remember { mutableStateOf(0) }

    LaunchedEffect(hudToken) {
        if (hud != null) {
            delay(900)
            hud = null
        }
    }

    fun windowBrightness(): Float {
        val b = activity?.window?.attributes?.screenBrightness ?: -1f
        return if (b in 0f..1f) b else 0.5f
    }

    fun setWindowBrightness(value: Float) {
        val window = activity?.window ?: return
        val attributes = window.attributes
        attributes.screenBrightness = value.coerceIn(0.02f, 1f)
        window.attributes = attributes
    }

    fun volumeFraction(): Float {
        val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: return 0f
        if (max <= 0) return 0f
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    fun setVolumeFraction(value: Float) {
        val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: return
        if (max <= 0) return
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * max).roundToInt().coerceIn(0, max), 0)
    }

    Box(
        modifier
            .fillMaxSize()
            .pointerInput(enabled, seekStepMs) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { offset ->
                        val third = size.width / 3f
                        when {
                            offset.x < third -> {
                                onDoubleTapSeek(false)
                                rippleSide = -1
                                hud = Hud.Step(false, (seekStepMs / 1000).toInt())
                            }
                            offset.x > size.width - third -> {
                                onDoubleTapSeek(true)
                                rippleSide = 1
                                hud = Hud.Step(true, (seekStepMs / 1000).toInt())
                            }
                            else -> onTap()
                        }
                        hudToken++
                        if (rippleSide != 0) {
                            scope.launch {
                                ripple.snapTo(0f)
                                ripple.animateTo(1f, tween(420))
                            }
                        }
                    },
                )
            }
            .pointerInput(enabled, durationMs, positionMs, seekStepMs, sensitivity) {
                if (!enabled) return@pointerInput
                val edge = EDGE_DP.dp.toPx()
                val slop = 8.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startX = down.position.x
                    val startY = down.position.y
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    var mode = 0 // 1 seek, 2 brightness, 3 volume
                    var target = positionMs
                    var startBrightness = 0f
                    var startVolume = 0f
                    var moved = false
                    val window = SeekMath.windowMs(durationMs, sensitivity)

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val dx = change.position.x - startX
                        val dy = change.position.y - startY
                        if (mode == 0) {
                            if (abs(dx) < slop && abs(dy) < slop) continue
                            mode = if (abs(dx) > abs(dy)) {
                                // Near an edge the gallery keeps its swipe: paging still works.
                                if (startX < edge || startX > width - edge) return@awaitEachGesture
                                1
                            } else {
                                if (startX < width / 2f) {
                                    startBrightness = windowBrightness()
                                    2
                                } else {
                                    startVolume = volumeFraction()
                                    3
                                }
                            }
                        }
                        moved = true
                        when (mode) {
                            1 -> {
                                target = SeekMath.fromDrag(positionMs, dx, width.toInt(), window, durationMs)
                                onSeekPreview(target)
                                hud = Hud.Seek(target, target - positionMs)
                            }
                            2 -> {
                                val value = (startBrightness + (startY - change.position.y) / (height * 0.85f)).coerceIn(0f, 1f)
                                setWindowBrightness(value)
                                hud = Hud.Level(Icons.Filled.Brightness6, "${(value * 100).roundToInt()}%", value)
                            }
                            3 -> {
                                val value = (startVolume + (startY - change.position.y) / (height * 0.85f)).coerceIn(0f, 1f)
                                setVolumeFraction(value)
                                hud = Hud.Level(Icons.Filled.VolumeUp, "${(value * 100).roundToInt()}%", value)
                            }
                        }
                        hudToken++
                        change.consume()
                    }
                    if (mode == 1 && moved) onSeekCommit(target)
                    onSeekPreview(null)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Double-tap ripple, growing from the side that was tapped.
        if (rippleSide != 0 && ripple.value > 0f && ripple.value < 1f) {
            val alpha = (1f - ripple.value).coerceIn(0f, 1f)
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val cx = if (rippleSide < 0) size.width * 0.16f else size.width * 0.84f
                drawCircle(
                    color = Color.White.copy(alpha = alpha * 0.22f),
                    radius = size.minDimension * 0.42f * (0.6f + ripple.value),
                    center = Offset(cx, size.height / 2f),
                )
            }
        }

        AnimatedVisibility(
            visible = hud != null,
            enter = fadeIn(tween(120)) + scaleIn(tween(160), initialScale = 0.9f),
            exit = fadeOut(tween(220)),
        ) {
            when (val current = hud) {
                is Hud.Seek -> SeekHud(current)
                is Hud.Level -> LevelHud(current)
                is Hud.Step -> StepHud(current)
                null -> Spacer(Modifier.size(1.dp))
            }
        }
    }
}

private const val EDGE_DP = 26

@Composable
private fun SeekHud(hud: Hud.Seek) {
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.7f))
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (hud.deltaMs >= 0) Icons.Filled.FastForward else Icons.Filled.FastRewind,
                null,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                Fmt.durationMs(hud.target),
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(2.dp))
        val seconds = (hud.deltaMs / 1000).toInt()
        Text(
            (if (seconds >= 0) "+" else "−") + kotlin.math.abs(seconds) + "s",
            color = PlayerAccent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun LevelHud(hud: Hud.Level) {
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.7f))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(hud.icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(hud.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .width(140.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.22f)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(hud.fraction.coerceIn(0f, 1f))
                    .height(4.dp)
                    .background(PlayerAccent),
            )
        }
    }
}

@Composable
private fun StepHud(hud: Hud.Step) {
    Row(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            if (hud.forward) Icons.Filled.FastForward else Icons.Filled.FastRewind,
            null,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
        Text("${hud.seconds}s", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Not used yet, kept private to the file: a small helper for drawing gesture trails. */
private fun DrawScope.trail(from: Offset, to: Offset) {
    drawCircle(Color.White.copy(alpha = 0.2f), radius = 2f, center = from)
    drawCircle(Color.White.copy(alpha = 0.2f), radius = 2f, center = to)
}
