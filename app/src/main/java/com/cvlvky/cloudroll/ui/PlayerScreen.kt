package com.cvlvky.cloudroll.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.music.LyricSource
import com.cvlvky.cloudroll.player.Music
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The song's colour, from its artwork: the most colourful pixels count most, so a cover with a red
 * title on black gives red rather than grey. Null for grey covers.
 */
fun artColour(path: String): Int? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 48) sample *= 2
    val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    var r = 0.0
    var g = 0.0
    var b = 0.0
    var weight = 0.0
    val hsv = FloatArray(3)
    for (y in 0 until bmp.height) {
        for (x in 0 until bmp.width) {
            val p = bmp.getPixel(x, y)
            android.graphics.Color.colorToHSV(p, hsv)
            val w = (hsv[1] * hsv[2]).toDouble().let { it * it } + 0.002
            r += android.graphics.Color.red(p) * w
            g += android.graphics.Color.green(p) * w
            b += android.graphics.Color.blue(p) * w
            weight += w
        }
    }
    bmp.recycle()
    if (weight <= 0.0) return null
    val out = android.graphics.Color.rgb((r / weight).toInt(), (g / weight).toInt(), (b / weight).toInt())
    android.graphics.Color.colorToHSV(out, hsv)
    return if (hsv[1] < 0.12f) null else out
}

@Composable
private fun rememberArtColour(m: TgMedia?): Color? {
    val c by produceState<Color?>(null, m?.key) {
        val thumb = m?.thumb
        if (thumb == null) {
            value = null
            return@produceState
        }
        val path = Tg.localPath(thumb, 8) ?: return@produceState
        value = withContext(Dispatchers.Default) { runCatching { artColour(path) }.getOrNull() }?.let { Color(it) }
    }
    return c
}

/** The full music player. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen() {
    val now by Music.state.collectAsState()
    val favourites by Prefs.favourites.flow.collectAsState()
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var speedMenu by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }
    var addTo by remember { mutableStateOf(false) }
    var swipe by remember { mutableFloatStateOf(0f) }
    var lyricsOn by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val lyricState by LyricSource.state.collectAsState()
    LaunchedEffect(now.active) {
        while (now.active) {
            if (!dragging) {
                position = Music.position()
                duration = Music.duration()
            }
            delay(400)
        }
    }
    LaunchedEffect(now.active) { if (!now.active) Nav.back() }
    val cur = Music.current()
    LaunchedEffect(lyricsOn, cur?.key) {
        val song = cur
        if (lyricsOn && song != null) LyricSource.load(ctx, song) else LyricSource.forget()
    }
    val art = rememberArtColour(cur)
    val tint by animateColorAsState(art ?: MaterialTheme.colorScheme.primaryContainer, tween(600), label = "art")
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.55f), MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background))),
    ) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    Column {
                        Text("Now playing")
                        if (now.count > 1) {
                            Text("${now.index + 1} of ${now.count}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { Nav.go(Screen.Queue) }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Up next") }
                    IconButton(onClick = {
                        lyricsOn = !lyricsOn
                        if (!lyricsOn) LyricSource.forget()
                    }) {
                        Icon(
                            Icons.Filled.TextSnippet,
                            "Lyrics",
                            tint = if (lyricsOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { Nav.go(Screen.Equalizer) }) { Icon(Icons.Filled.GraphicEq, "Equalizer") }
                    IconButton(onClick = { Music.stop() }) { Icon(Icons.Filled.Close, "Stop and close") }
                },
            )
            Column(
                Modifier.fillMaxSize().padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(12.dp))
                // Swipe the artwork sideways for the next or previous song.
                Box(
                    Modifier
                        .fillMaxWidth(0.82f)
                        .aspectRatio(1f)
                        .graphicsLayer {
                            translationX = swipe
                            alpha = 1f - (abs(swipe) / 900f).coerceIn(0f, 0.5f)
                        }
                        .draggable(
                            orientation = Orientation.Horizontal,
                            state = rememberDraggableState { d -> swipe += d },
                            onDragStopped = {
                                when {
                                    swipe < -160f -> Music.next()
                                    swipe > 160f -> Music.previous()
                                }
                                swipe = 0f
                            },
                        )
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (lyricsOn) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (lyricsOn) {
                        LyricsPanel(lyricState, position, Modifier.fillMaxSize().padding(12.dp))
                    } else if (cur?.thumb != null || cur?.mini != null) {
                        TdImage(cur.thumb, cur.mini, Modifier.fillMaxSize(), target = 600)
                    } else {
                        Icon(Icons.Filled.MusicNote, null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text(
                    now.title.ifBlank { "Playing" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = when {
                    now.isVideo -> "A video's sound, playing in the background"
                    else -> now.artist
                }
                if (sub.isNotBlank()) {
                    Text(sub, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(16.dp))
                Slider(
                    value = if (dragging) dragValue else if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    onValueChange = {
                        dragging = true
                        dragValue = it
                    },
                    onValueChangeFinished = {
                        Music.seekTo((dragValue * duration).toLong())
                        position = (dragValue * duration).toLong()
                        dragging = false
                    },
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(Fmt.durationMs(if (dragging) (dragValue * duration).toLong() else position), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.weight(1f))
                    Text(Fmt.durationMs(duration), style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { Music.toggleShuffle() }) {
                        Icon(Icons.Filled.Shuffle, "Shuffle", tint = if (now.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { Music.previous() }) { Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(36.dp)) }
                    FilledIconButton(
                        onClick = { Music.toggle() },
                        modifier = Modifier.size(72.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(),
                    ) {
                        Icon(if (now.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (now.playing) "Pause" else "Play", Modifier.size(40.dp))
                    }
                    IconButton(onClick = { Music.next() }) { Icon(Icons.Filled.SkipNext, "Next", Modifier.size(36.dp)) }
                    IconButton(onClick = { Music.cycleRepeat() }) {
                        Icon(
                            if (now.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            "Repeat",
                            tint = if (now.repeat != androidx.media3.common.Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    val fav = now.key.isNotBlank() && now.key in favourites
                    IconButton(onClick = { if (now.key.isNotBlank()) Prefs.toggleFavourite(now.key) }) {
                        Icon(
                            if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            "Favourite",
                            tint = if (fav) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(enabled = cur?.isAudio == true, onClick = { addTo = true }) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to a playlist")
                    }
                    Box {
                        OutlinedButton(onClick = { speedMenu = true }) {
                            SmallIcon(Icons.Filled.Speed)
                            Text("  ${now.speed}×")
                        }
                        DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                                DropdownMenuItem(text = { Text("$s×") }, onClick = {
                                    Music.setSpeed(s)
                                    speedMenu = false
                                })
                            }
                        }
                    }
                    Box {
                        val sleepLabel = when {
                            now.sleepAtEnd -> "End of track"
                            now.sleepAt > 0 -> "${((now.sleepAt - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) + 1} min"
                            else -> "Sleep"
                        }
                        OutlinedButton(onClick = { sleepMenu = true }) {
                            SmallIcon(Icons.Filled.Bedtime)
                            Text("  $sleepLabel")
                        }
                        DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                            listOf(15, 30, 45, 60, 90).forEach { m ->
                                DropdownMenuItem(text = { Text("$m minutes") }, onClick = {
                                    Music.sleep(m)
                                    sleepMenu = false
                                })
                            }
                            DropdownMenuItem(text = { Text("End of this track") }, onClick = {
                                Music.sleep(0)
                                sleepMenu = false
                            })
                            if (now.sleepAt > 0 || now.sleepAtEnd) {
                                DropdownMenuItem(text = { Text("Turn off the sleep timer") }, onClick = {
                                    Music.cancelSleep()
                                    sleepMenu = false
                                })
                            }
                        }
                    }
                }
            }
        }
    }
    if (addTo && cur != null) AddToPlaylistDialog(listOf(cur)) { addTo = false }
}
