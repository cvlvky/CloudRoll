package com.cvlvky.cloudroll.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.data.QueueRow
import com.cvlvky.cloudroll.player.AudioFx
import com.cvlvky.cloudroll.player.FxState
import com.cvlvky.cloudroll.player.LyricLine
import com.cvlvky.cloudroll.player.Lyrics
import com.cvlvky.cloudroll.player.Music
import com.cvlvky.cloudroll.player.NowPlaying
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class PlayerSheet { QUEUE, EFFECTS, LYRICS, SLEEP, SPEED }

private val AccentColor = Color(0xFF7CB6FF)

/**
 * The full player: artwork, title, artist, seeking, transport, shuffle and repeat, with the queue,
 * the equalizer and the lyrics a tap away. Everything it shows comes from [Music]; every button
 * calls a real operation there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen() {
    val ctx = LocalContext.current
    val now by Music.state.collectAsState()
    val queue by Music.queue.collectAsState()
    val favourites by Prefs.favourites.flow.collectAsState()
    val scope = rememberCoroutineScope()

    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var sheet by remember { mutableStateOf<PlayerSheet?>(null) }
    var menu by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var lyricsText by remember { mutableStateOf<String?>(null) }
    var lyricsLoading by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }

    val art = Music.current()
    val key = now.key

    LaunchedEffect(Unit) {
        while (true) {
            if (!dragging) {
                position = Music.position()
                duration = Music.duration()
            }
            delay(400)
        }
    }
    LaunchedEffect(now.active) { if (!now.active) Nav.back() }
    LaunchedEffect(key) {
        lyricsText = key.takeIf { it.isNotBlank() }?.let { Lyrics.load(it)?.first }
        showLyrics = lyricsText != null
        // Keep the saved queue current when the app is closed from the player.
        if (key.isNotBlank()) Music.persistNow()
    }

    val lines = remember(lyricsText) { lyricsText?.let { Lyrics.parse(it) } ?: emptyList() }
    val synced = remember(lines) { Lyrics.isSynced(lines) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // The artwork itself, heavily darkened, makes the room the music is playing in.
        ArtworkFill(art)

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { Nav.back() }) {
                    Icon(Icons.Filled.KeyboardArrowDown, "Close the player", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Playing from",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        now.album.ifBlank { "Telegram" },
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, "More", tint = Color.White)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        Item("Sleep timer", Icons.Filled.Bedtime) { menu = false; sheet = PlayerSheet.SLEEP }
                        Item("Playback speed", Icons.Filled.Speed) { menu = false; sheet = PlayerSheet.SPEED }
                        Item("Equalizer", Icons.Filled.GraphicEq) { menu = false; sheet = PlayerSheet.EFFECTS }
                        Item("Edit lyrics", Icons.Filled.Edit) {
                            menu = false
                            draft = lyricsText.orEmpty()
                            editing = true
                        }
                        Item("Stop and clear queue", Icons.Filled.ClearAll) { menu = false; Music.stop() }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Artwork, or the lyrics in its place.
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp)
                    .aspectRatio(1f),
                contentAlignment = Alignment.Center,
            ) {
                if (showLyrics) {
                    LyricsView(
                        lines = lines,
                        synced = synced,
                        positionMs = position,
                        loading = lyricsLoading,
                        onSeek = { Music.seekTo(it) },
                        onSearch = {
                            scope.launch {
                                lyricsLoading = true
                                val found = Lyrics.searchOnline(now.title, now.artist, (duration / 1000).toInt())
                                lyricsLoading = false
                                if (found != null) {
                                    Lyrics.save(key, found, "lrclib")
                                    lyricsText = found
                                } else {
                                    toast(ctx, "No lyrics found for this song")
                                }
                            }
                        },
                        onEdit = {
                            draft = lyricsText.orEmpty()
                            editing = true
                        },
                    )
                } else {
                    ArtworkCard(art, key)
                }
            }

            Spacer(Modifier.height(20.dp))

            Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            now.title.ifBlank { "Nothing playing" },
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            now.artist.ifBlank { "Unknown artist" },
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { if (key.isNotBlank()) Prefs.toggleFavourite(key) }) {
                        Icon(
                            if (key in favourites) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            if (key in favourites) "Remove from favourites" else "Add to favourites",
                            tint = if (key in favourites) Color(0xFFFF7A8A) else Color.White.copy(alpha = 0.8f),
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                SeekRow(
                    positionMs = if (dragging) (dragValue * duration).toLong() else position,
                    durationMs = duration,
                    dragging = dragging,
                    onDrag = { dragging = true; dragValue = it },
                    onCommit = {
                        dragging = false
                        Music.seekTo((dragValue * duration).toLong())
                    },
                )

                Spacer(Modifier.height(2.dp))

                Row(Modifier.fillMaxWidth()) {
                    Text(Fmt.durationMs(if (dragging) (dragValue * duration).toLong() else position), color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                    Spacer(Modifier.weight(1f))
                    Text(Fmt.durationMs(duration), color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { Music.toggleShuffle() }) {
                        Icon(
                            Icons.Filled.Shuffle,
                            "Shuffle",
                            tint = if (now.shuffle) AccentColor else Color.White.copy(alpha = 0.65f),
                        )
                    }
                    IconButton(onClick = { Music.previous() }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Filled.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    FilledIconButton(
                        onClick = { Music.toggle() },
                        modifier = Modifier.size(74.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black),
                    ) {
                        if (now.buffering && !now.playing) {
                            CircularProgressIndicator(Modifier.size(26.dp), color = Color.Black, strokeWidth = 2.dp)
                        } else {
                            Icon(
                                if (now.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                if (now.playing) "Pause" else "Play",
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }
                    IconButton(onClick = { Music.next() }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Filled.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = { Music.cycleRepeat() }) {
                        Icon(
                            when (now.repeat) {
                                Player.REPEAT_MODE_ONE -> Icons.Filled.RepeatOne
                                else -> Icons.Filled.Repeat
                            },
                            "Repeat",
                            tint = if (now.repeat != Player.REPEAT_MODE_OFF) AccentColor else Color.White.copy(alpha = 0.65f),
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    BottomAction(Icons.Filled.QueueMusic, "Queue", "${queue.size}", active = sheet == PlayerSheet.QUEUE) { sheet = PlayerSheet.QUEUE }
                    BottomAction(Icons.Filled.Lyrics, "Lyrics", null, active = showLyrics) {
                        if (lyricsText == null) {
                            showLyrics = true
                            scope.launch {
                                lyricsLoading = true
                                val found = Lyrics.searchOnline(now.title, now.artist, (duration / 1000).toInt())
                                lyricsLoading = false
                                if (found != null) {
                                    Lyrics.save(key, found, "lrclib")
                                    lyricsText = found
                                }
                            }
                        } else {
                            showLyrics = !showLyrics
                        }
                    }
                    BottomAction(Icons.Filled.GraphicEq, "Effects", null, active = sheet == PlayerSheet.EFFECTS) { sheet = PlayerSheet.EFFECTS }
                    BottomAction(Icons.Filled.Bedtime, "Sleep", null, active = now.sleepAt > 0 || now.sleepAtEnd) { sheet = PlayerSheet.SLEEP }
                }
            }
        }
    }

    if (sheet != null) {
        ModalBottomSheet(
            onDismissRequest = { sheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                when (sheet) {
                    PlayerSheet.QUEUE -> QueueSheet(queue, now.index) { sheet = null }
                    PlayerSheet.EFFECTS -> EffectsSheet()
                    PlayerSheet.LYRICS -> LyricsSheet(
                        text = lyricsText,
                        onEdit = { draft = lyricsText.orEmpty(); sheet = null; editing = true },
                        onRemove = {
                            Lyrics.delete(key)
                            lyricsText = null
                            showLyrics = false
                            sheet = null
                        },
                        onSearch = {
                            scope.launch {
                                val found = Lyrics.searchOnline(now.title, now.artist, (duration / 1000).toInt())
                                if (found != null) {
                                    Lyrics.save(key, found, "lrclib")
                                    lyricsText = found
                                } else {
                                    toast(ctx, "No lyrics found for this song")
                                }
                            }
                        },
                    )
                    PlayerSheet.SLEEP -> SleepSheet(now) { sheet = null }
                    PlayerSheet.SPEED -> SpeedSheet(now.speed)
                    null -> Unit
                }
            }
        }
    }

    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Lyrics") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    minLines = 8,
                    maxLines = 14,
                    placeholder = { Text("[00:12.00] First line\n[00:18.40] Second line") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Lyrics.save(key, draft, "typed")
                    lyricsText = draft.ifBlank { null }
                    showLyrics = draft.isNotBlank()
                    editing = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ArtworkFill(art: TgMedia?) {
    Box(Modifier.fillMaxSize()) {
        if (art != null && (art.thumb != null || art.mini != null)) {
            TdImage(art.thumb, art.mini, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, target = 640)
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.background.copy(alpha = 0.95f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.9f),
                            MaterialTheme.colorScheme.background,
                        ),
                    ),
                ),
        )
    }
}

@Composable
private fun ArtworkCard(art: TgMedia?, key: String) {
    AnimatedContent(
        targetState = art,
        contentKey = { it?.key ?: key },
        transitionSpec = {
            (fadeIn(tween(420)) + scaleIn(tween(420), initialScale = 0.9f)) togetherWith
                (fadeOut(tween(260)) + scaleOut(tween(260), targetScale = 1.06f))
        },
        label = "artwork",
    ) { shown ->
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            if (shown != null && (shown.thumb != null || shown.mini != null)) {
                TdImage(shown.thumb, shown.mini, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, target = 720)
            } else {
                Icon(Icons.Filled.MusicNote, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(72.dp))
            }
        }
    }
}

@Composable
private fun SeekRow(
    positionMs: Long,
    durationMs: Long,
    dragging: Boolean,
    onDrag: (Float) -> Unit,
    onCommit: () -> Unit,
) {
    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Slider(
        value = fraction,
        onValueChange = onDrag,
        onValueChangeFinished = onCommit,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = AccentColor,
            inactiveTrackColor = Color.White.copy(alpha = 0.22f),
        ),
    )
}

@Composable
private fun LyricsView(
    lines: List<LyricLine>,
    synced: Boolean,
    positionMs: Long,
    loading: Boolean,
    onSeek: (Long) -> Unit,
    onSearch: () -> Unit,
    onEdit: () -> Unit,
) {
    val listState = rememberLazyListState()
    val current = remember(lines, positionMs) { if (synced) Lyrics.lineAt(lines, positionMs) else -1 }
    LaunchedEffect(current) {
        if (current >= 0) runCatching { listState.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    }
    Box(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White.copy(alpha = 0.05f)),
    ) {
        when {
            loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = AccentColor)
            lines.isEmpty() -> Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.Lyrics, null, tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(8.dp))
                Text("No lyrics for this song", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onSearch) { Icon(Icons.Filled.Search, null, tint = AccentColor, modifier = Modifier.size(16.dp)); Text("  Search online", color = AccentColor, fontSize = 13.sp) }
                    TextButton(onClick = onEdit) { Icon(Icons.Filled.Edit, null, tint = Color.White, modifier = Modifier.size(16.dp)); Text("  Write", color = Color.White, fontSize = 13.sp) }
                }
            }
            else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(vertical = 20.dp)) {
                itemsIndexed(lines) { index, line ->
                    val active = index == current
                    Text(
                        line.text.ifBlank { "♪" },
                        color = if (active) Color.White else Color.White.copy(alpha = 0.45f),
                        fontSize = if (active) 17.sp else 15.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = synced && line.timeMs > 0) { onSeek(line.timeMs) }
                            .padding(horizontal = 20.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueSheet(rows: List<QueueRow>, currentIndex: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val rowHeight = 56.dp
    val rowHeightPx = with(density) { rowHeight.toPx() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Queue", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("Hold a track to move it", fontSize = 11.sp, color = Color.White.copy(alpha = 0.55f))
        }
        TextButton(onClick = { Music.clearQueue(); onDismiss() }) {
            Text("Clear", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        }
    }

    if (rows.isEmpty()) {
        Text("The queue is empty.", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.padding(20.dp))
        return
    }

    LazyColumn(Modifier.fillMaxWidth().height(360.dp)) {
        itemsIndexed(rows, key = { _, r -> r.key }) { index, row ->
            val liveIndex by rememberUpdatedState(index)
            val dragging = dragKey == row.key
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .offset { IntOffset(0, if (dragging) dragOffset.roundToInt() else 0) }
                    .zIndex(if (dragging) 1f else 0f)
                    .background(if (dragging) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                    .pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragKey = row.key; dragOffset = 0f },
                            onDragEnd = { dragKey = null; dragOffset = 0f },
                            onDragCancel = { dragKey = null; dragOffset = 0f },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val shift = (dragOffset / rowHeightPx).roundToInt()
                                if (shift != 0) {
                                    val from = liveIndex
                                    val to = (from + shift).coerceIn(0, rows.lastIndex)
                                    if (to != from) {
                                        Music.moveItem(from, to)
                                        dragOffset -= shift * rowHeightPx
                                    }
                                }
                            },
                        )
                    }
                    .clickable { Music.playRows(ctx, rows, index) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.DragHandle,
                    null,
                    tint = Color.White.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        row.title.ifBlank { "Track" },
                        color = if (index == currentIndex) AccentColor else Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        row.artist,
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { Music.removeItem(index) }) {
                    Icon(Icons.Filled.Close, "Remove from queue", tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun EffectsSheet() {
    val state by AudioFx.state.collectAsState()
    val support by AudioFx.support.collectAsState()
    val custom by AudioFx.customPresets.collectAsState()
    var saving by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Equalizer", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    !support.equalizer && !support.bassBoost && !support.loudness -> "Not available on this phone"
                    else -> "Applied to the music player's audio session"
                },
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.55f),
            )
        }
        Switch(
            checked = state.enabled,
            onCheckedChange = { AudioFx.toggle() },
            enabled = support.equalizer || support.bassBoost || support.loudness,
            colors = SwitchDefaults.colors(checkedTrackColor = AccentColor),
        )
    }

    if (!support.equalizer && !support.bassBoost && !support.loudness) {
        Text(
            support.reason ?: "This phone does not expose its audio effects to apps.",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
        return
    }

    LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
        if (support.presets.isNotEmpty()) {
            item {
                Text("Presets", fontSize = 12.sp, color = Color.White.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // The phone's own presets, the first few that matter.
                    support.presets.take(4).forEachIndexed { index, preset ->
                        Chip(preset, state.presetIndex == index) { AudioFx.usePreset(index) }
                    }
                }
            }
        }
        if (custom.isNotEmpty()) {
            item {
                Text("My presets", fontSize = 12.sp, color = Color.White.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    custom.keys.take(3).forEach { preset ->
                        Chip(preset, false) { AudioFx.applyCustom(preset) }
                    }
                }
            }
        }

        if (support.equalizer) {
            itemsIndexed(state.bands) { index, level ->
                BandSlider(
                    index = index,
                    level = level,
                    frequency = support.bandFrequencies.getOrElse(index) { 0 },
                    min = support.minLevel,
                    max = support.maxLevel,
                    onChange = { AudioFx.setBand(index, it) },
                )
            }
        }

        if (support.bassBoost) {
            item {
                LabeledSlider("Bass boost", state.bass, 0f..1000f) { AudioFx.setBass(it.toInt()) }
            }
        }
        if (support.loudness) {
            item {
                LabeledSlider("Loudness", state.loudness, 0f..1200f) { AudioFx.setLoudness(it.toInt()) }
            }
        }

        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                TextButton(onClick = { AudioFx.reset() }) { Text("Reset", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { saving = true; name = "My preset" }) { Text("Save as preset", color = AccentColor, fontSize = 12.sp) }
            }
        }
    }

    if (saving) {
        AlertDialog(
            onDismissRequest = { saving = false },
            title = { Text("Save preset") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { AudioFx.savePreset(name); saving = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { saving = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BandSlider(index: Int, level: Int, frequency: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (frequency >= 1000) "${frequency / 1000} kHz" else "$frequency Hz",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.width(58.dp),
            )
            Slider(
                value = level.toFloat(),
                onValueChange = { onChange(it.toInt()) },
                valueRange = min.toFloat()..max.toFloat(),
                colors = SliderDefaults.colors(thumbColor = AccentColor, activeTrackColor = AccentColor),
                modifier = Modifier.weight(1f),
            )
            Text(
                String.format(java.util.Locale.US, "%+.1f", level / 100f),
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.width(40.dp),
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Int, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text(label, fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
        Slider(
            value = value.toFloat(),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = AccentColor, activeTrackColor = AccentColor),
        )
    }
}

@Composable
private fun LyricsSheet(text: String?, onEdit: () -> Unit, onRemove: () -> Unit, onSearch: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text("Lyrics", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            if (text == null) "No lyrics saved for this song. Write them, or look them up." else "Saved on this phone.",
            fontSize = 12.sp,
            color = Color.White.copy(alpha = 0.6f),
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onEdit) { Text("Write or paste", color = Color.White) }
            TextButton(onClick = onSearch) { Text("Search online", color = AccentColor) }
            if (text != null) TextButton(onClick = onRemove) { Text("Remove", color = Color.White.copy(alpha = 0.7f)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Searching sends the song's title, artist and length only, never the audio file.",
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.45f),
        )
    }
}

@Composable
private fun SleepSheet(now: NowPlaying, onDismiss: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text("Sleep timer", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        listOf(0 to "End of this track", 5 to "5 minutes", 10 to "10 minutes", 15 to "15 minutes", 30 to "30 minutes", 45 to "45 minutes", 60 to "1 hour").forEach { (minutes, label) ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    if (now.sleepAt > 0 || now.sleepAtEnd) Music.cancelSleep()
                    Music.sleep(minutes)
                    onDismiss()
                }.padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
            }
        }
        if (now.sleepAt > 0 || now.sleepAtEnd) {
            TextButton(onClick = { Music.cancelSleep(); onDismiss() }) {
                Text("Turn the timer off", color = AccentColor)
            }
        }
    }
}

@Composable
private fun SpeedSheet(speed: Float) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text("Playback speed", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f).forEach { value ->
            Row(
                Modifier.fillMaxWidth().clickable { Music.setSpeed(value) }.padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (value == 1f) "Normal (1×)" else "${if (value == value.toInt().toFloat()) value.toInt() else value}×",
                    color = Color.White,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f),
                )
                if (kotlin.math.abs(speed - value) < 0.01f) Icon(Icons.Filled.Check, "Chosen", tint = AccentColor, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun Chip(label: String, chosen: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (chosen) AccentColor else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            color = if (chosen) Color.Black else Color.White,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BottomAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    badge: String?,
    active: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, label, tint = if (active) AccentColor else Color.White.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
            if (badge != null) {
                Spacer(Modifier.width(4.dp))
                Text(badge, color = if (active) AccentColor else Color.White.copy(alpha = 0.7f), fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(label, color = if (active) AccentColor else Color.White.copy(alpha = 0.7f), fontSize = 10.sp)
    }
}

@Composable
private fun Item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, null, modifier = Modifier.size(18.dp)) },
        onClick = onClick,
    )
}
