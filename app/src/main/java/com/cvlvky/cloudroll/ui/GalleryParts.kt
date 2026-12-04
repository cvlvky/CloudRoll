package com.cvlvky.cloudroll.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LeadingIconTab
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cvlvky.cloudroll.gallery.AlbumRow
import com.cvlvky.cloudroll.gallery.BestCount
import com.cvlvky.cloudroll.gallery.ChatCount
import com.cvlvky.cloudroll.gallery.Formats
import com.cvlvky.cloudroll.gallery.GType
import com.cvlvky.cloudroll.gallery.GalleryWords
import com.cvlvky.cloudroll.gallery.GridLayout
import com.cvlvky.cloudroll.gallery.Group
import com.cvlvky.cloudroll.gallery.Header
import com.cvlvky.cloudroll.gallery.IndexSync
import com.cvlvky.cloudroll.gallery.KindCount
import com.cvlvky.cloudroll.gallery.RowSet
import com.cvlvky.cloudroll.gallery.Sort
import com.cvlvky.cloudroll.tg.ChatInfo
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/*
 * The pieces of the gallery, drawn only from the values they are given. GalleryScreen and
 * AlbumScreen wire them to the index and Telegram; the screenshot tests feed them made-up values.
 */

enum class GalleryTab(val label: String, val icon: ImageVector) {
    PHOTOS("Photos", Icons.Filled.Photo),
    VIDEOS("Videos", Icons.Filled.VideoLibrary),
    PEOPLE("People", Icons.Filled.Face),
    ALBUMS("Albums", Icons.Filled.PhotoAlbum),
    STARRED("Starred", Icons.Filled.Star),
}

/** How the grid looks; kept in Settings. */
data class GalleryOptions(
    val sort: Sort = Sort.NEWEST,
    val group: Group = Group.DAY,
    val originals: Boolean = true,
    val chatBadges: Boolean = false,
    val columns: Int = 4,
    /** A photo or video sent to several chats shows once. */
    val once: Boolean = false,
)

data class ChatChipData(val chatId: Long, val title: String, val info: ChatInfo?)

data class AlbumData(
    val chatId: Long,
    val title: String,
    val info: ChatInfo?,
    val photos: Int,
    val videos: Int,
    val lastDate: Int,
    val coverChat: Long,
    val coverMsg: Long,
) {
    val coverKey get() = "$coverChat:$coverMsg"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryTabs(tab: GalleryTab, onTab: (GalleryTab) -> Unit) {
    // Text only: with icons, four labels do not fit a phone's width ("Starred" was cut off).
    PrimaryTabRow(selectedTabIndex = tab.ordinal) {
        GalleryTab.entries.forEach { t ->
            Tab(
                selected = t == tab,
                onClick = { onTab(t) },
                text = { Text(t.label, maxLines = 1, softWrap = false) },
            )
        }
    }
}

/** A chat's round picture or its first letter, small enough for chips and tiles. */
@Composable
fun MiniAvatar(title: String, info: ChatInfo?, size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title.trim().take(1).uppercase(Locale.getDefault()).ifBlank { "#" },
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontSize = (size.value * 0.45f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        if (info?.photo != null) TdImage(info.photo, info.mini, Modifier.fillMaxSize(), target = 120, priority = 1)
    }
}

/** "All chats", the chats with the newest photos, and "Choose chats". */
@Composable
fun ChatStrip(
    chips: List<ChatChipData>,
    selected: Long?,
    chosenCount: Int,
    onSelect: (Long?) -> Unit,
    onChoose: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = selected == null,
                onClick = { onSelect(null) },
                label = { Text(if (chosenCount > 0) "My chats · $chosenCount" else "All chats") },
                leadingIcon = { Icon(Icons.Filled.Forum, null, Modifier.size(18.dp)) },
            )
        }
        items(chips, key = { it.chatId }) { c ->
            FilterChip(
                selected = selected == c.chatId,
                onClick = { onSelect(if (selected == c.chatId) null else c.chatId) },
                label = { Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp)) },
                leadingIcon = { MiniAvatar(c.title, c.info, 22.dp) },
            )
        }
        item(key = "choose") {
            AssistChip(
                onClick = onChoose,
                label = { Text("Choose chats") },
                leadingIcon = { Icon(Icons.Filled.Tune, null, Modifier.size(18.dp)) },
            )
        }
    }
}

/** What a tile shows for a Telegram item: its thumbnail, or for small originals the file itself. */
fun tilePicture(m: TgMedia): dev.g000sha256.tdl.dto.File? {
    m.thumb?.let { return it }
    if (m.isImage && m.size in 1..3_000_000 && Formats.isDecodable(m.format, android.os.Build.VERSION.SDK_INT)) return m.file
    return null
}

@Composable
private fun TileBadge(text: String?, icon: ImageVector?, modifier: Modifier) {
    Row(
        modifier
            .padding(4.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(13.dp))
        if (text != null) Text(text, color = Color.White, fontSize = 10.sp, maxLines = 1, fontWeight = FontWeight.Medium)
    }
}

/** One square in the grid. Draws at once from the index row; the picture fills in when Telegram's message arrives. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IndexTile(
    rows: RowSet,
    i: Int,
    media: TgMedia?,
    selected: Boolean,
    selecting: Boolean,
    starred: Boolean,
    chatTitle: String?,
    chatInfo: ChatInfo?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val type = rows.types[i].toInt()
    Box(
        Modifier
            .aspectRatio(1f)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        val pic = media?.let(::tilePicture)
        if (media != null && (pic != null || media.mini != null)) {
            TdImage(pic, media.mini, Modifier.fillMaxSize(), target = 320, priority = 16)
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (media != null) {
                    Icon(if (GType.isVideo(type)) Icons.Filled.Movie else Icons.Filled.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val format = rows.formats[i]
        when {
            GType.isVideo(type) -> TileBadge(
                (if (rows.durations[i] > 0) Fmt.duration(rows.durations[i]) else Fmt.size(rows.sizes[i])) +
                    (if (type == GType.VIDEO_FILE && format.isNotEmpty()) " · " + Formats.badge(format) else ""),
                Icons.Filled.PlayCircle,
                Modifier.align(Alignment.BottomStart),
            )
            type == GType.IMAGE_FILE && format.isNotEmpty() -> TileBadge(Formats.badge(format), null, Modifier.align(Alignment.BottomStart))
        }
        if (starred) {
            Icon(Icons.Filled.Star, "Starred", tint = Color(0xFFFFC107), modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp))
        }
        if (chatTitle != null) {
            Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).border(1.dp, Color.White, CircleShape)) {
                MiniAvatar(chatTitle, chatInfo, 18.dp)
            }
        }
        if (selecting) {
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                null,
                tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .size(22.dp)
                    .background(if (selected) Color.White else Color.Black.copy(alpha = 0.25f), CircleShape),
            )
        }
    }
}

@Composable
fun GridHeaderRow(header: Header, selecting: Boolean, onTap: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
            .padding(start = 10.dp, top = 14.dp, bottom = 6.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(header.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
        if (selecting) Text("Select all", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * The grid of an index view. [lead] is drawn above the first header (On this day, notes) and
 * [footer] after the last tile. [mediaFor] gives Telegram's message for a row key once it is loaded.
 */
@Composable
fun IndexGridContent(
    rows: RowSet,
    layout: GridLayout,
    columns: Int,
    state: LazyGridState,
    selection: Collection<String>?,
    starred: Set<String>,
    showChat: Boolean,
    mediaFor: (String) -> TgMedia?,
    chatTitle: (Long) -> String,
    chatInfo: (Long) -> ChatInfo?,
    onOpen: (Int) -> Unit,
    onToggle: (Int) -> Unit,
    onHeader: ((Header) -> Unit)?,
    lead: (@Composable () -> Unit)?,
    footer: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selecting = !selection.isNullOrEmpty()
    Box(modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns.coerceIn(2, 7)),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (lead != null) item(key = "lead", span = { GridItemSpan(maxLineSpan) }, contentType = "lead") { lead() }
            items(
                count = layout.size,
                key = { e -> if (layout.isHeader(e)) "h:${layout.headerAt(e).firstRow}:${layout.headerAt(e).label}" else rows.key(layout.rowAt(e)) },
                span = { e -> if (layout.isHeader(e)) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                contentType = { e -> if (layout.isHeader(e)) 0 else 1 },
            ) { e ->
                if (layout.isHeader(e)) {
                    val h = layout.headerAt(e)
                    GridHeaderRow(h, selecting, onHeader?.let { cb -> { cb(h) } })
                } else {
                    val i = layout.rowAt(e)
                    val key = rows.key(i)
                    val selected = selection != null && key in selection
                    IndexTile(
                        rows = rows,
                        i = i,
                        media = mediaFor(key),
                        selected = selected,
                        selecting = selecting,
                        starred = key in starred,
                        chatTitle = if (showChat) chatTitle(rows.chatIds[i]) else null,
                        chatInfo = if (showChat) chatInfo(rows.chatIds[i]) else null,
                        onClick = { if (selecting) onToggle(i) else onOpen(i) },
                        onLongClick = { onToggle(i) },
                    )
                }
            }
            item(key = "footer", span = { GridItemSpan(maxLineSpan) }, contentType = "footer") { footer() }
        }
        FastScroller(state, layout, extraLead = if (lead != null) 1 else 0, modifier = Modifier.align(Alignment.CenterEnd))
    }
}

/**
 * A handle on the right edge that appears while scrolling. Drag it to jump through months and years;
 * a bubble shows where you are.
 */
@Composable
fun FastScroller(state: LazyGridState, layout: GridLayout, extraLead: Int, modifier: Modifier = Modifier) {
    if (layout.size < 120) return
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var recentlyScrolled by remember { mutableStateOf(false) }
    LaunchedEffect(state.isScrollInProgress, dragging) {
        if (state.isScrollInProgress || dragging) {
            recentlyScrolled = true
        } else {
            delay(1500)
            recentlyScrolled = false
        }
    }
    val visible by animateFloatAsState(if (recentlyScrolled || dragging) 1f else 0f, label = "scroller")
    if (visible == 0f) return
    BoxWithConstraints(modifier.fillMaxHeight().width(56.dp).alpha(visible)) {
        val density = LocalDensity.current
        val trackPx = with(density) { maxHeight.toPx() }
        val thumbPx = with(density) { 48.dp.toPx() }
        val total = state.layoutInfo.totalItemsCount.coerceAtLeast(1)
        val shown = state.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
        val scrolled = if (dragging) dragFraction else (state.firstVisibleItemIndex.toFloat() / (total - shown).coerceAtLeast(1)).coerceIn(0f, 1f)
        val y = scrolled * (trackPx - thumbPx)
        val target = GalleryWords.scrollTarget(scrolled, layout.size)
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(layout, trackPx) {
                    fun jump(posY: Float) {
                        dragFraction = ((posY - thumbPx / 2) / (trackPx - thumbPx)).coerceIn(0f, 1f)
                        val entry = GalleryWords.scrollTarget(dragFraction, layout.size)
                        scope.launch { state.scrollToItem(entry + extraLead) }
                    }
                    detectVerticalDragGestures(
                        onDragStart = { o ->
                            dragging = true
                            jump(o.y)
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, _ ->
                        change.consume()
                        jump(change.position.y)
                    }
                },
        ) {
            if (dragging) {
                layout.headerFor(target)?.let { h ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .offset { IntOffset(-with(density) { 132.dp.roundToPx() }, y.toInt()) }
                            .width(120.dp),
                    ) {
                        Text(
                            h.shortLabel,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, y.toInt()) }
                    .padding(end = 4.dp)
                    .size(width = 10.dp, height = 48.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

/** Photos from this date in earlier years. */
@Composable
fun OnThisDayRow(rows: RowSet, today: LocalDate, mediaFor: (String) -> TgMedia?, onOpen: (Int) -> Unit) {
    if (rows.size == 0) return
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
        Text(
            "On this day",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 10.dp, bottom = 6.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(rows.size, key = { rows.key(it) }) { i ->
                val m = mediaFor(rows.key(i))
                val then = Instant.ofEpochSecond(rows.dates[i].toLong()).atZone(ZoneId.systemDefault()).toLocalDate()
                Box(
                    Modifier
                        .size(108.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onOpen(i) },
                ) {
                    if (m != null) TdImage(tilePicture(m), m.mini, Modifier.fillMaxSize(), priority = 8)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                            .padding(6.dp),
                    ) {
                        Text(GalleryWords.yearsAgo(then, today), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** A line about the index: how much is in it and what it is doing. */
@Composable
fun IndexStatusLine(status: IndexSync.Status, modifier: Modifier = Modifier) {
    val back = if (status.oldest > 0) " · back to " + Fmt.day(status.oldest) else ""
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            GalleryWords.count(status.photos, "photo", "photos") + " · " + GalleryWords.count(status.videos, "video", "videos") + back,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val line = when {
            status.complete -> "Everything is indexed. New photos appear as they arrive."
            status.running -> "Finding older photos and videos…"
            status.paused != null -> status.paused
            else -> null
        }
        if (line != null) {
            Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** Sort, grouping and display choices for the grid. */
@Composable
fun GalleryOptionsContent(o: GalleryOptions, videos: Boolean, onChange: (GalleryOptions) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text("Sort", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Sort.entries.filter { it != Sort.LONGEST || videos }.forEach { s ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onChange(o.copy(sort = s)) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = o.sort == s, onClick = { onChange(o.copy(sort = s)) })
                Text(s.label)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (o.sort.byDate) "Group by" else "Group by (only when sorted by date)",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Group.entries.forEachIndexed { i, g ->
                SegmentedButton(
                    selected = o.group == g,
                    onClick = { onChange(o.copy(group = g)) },
                    enabled = o.sort.byDate,
                    shape = SegmentedButtonDefaults.itemShape(i, Group.entries.size),
                ) { Text(g.label) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Photos in a row", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
            IconButton(onClick = { onChange(o.copy(columns = (o.columns - 1).coerceAtLeast(2))) }) { Icon(Icons.Filled.Remove, "Fewer") }
            Text("${o.columns}", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { onChange(o.copy(columns = (o.columns + 1).coerceAtMost(7))) }) { Icon(Icons.Filled.Add, "More") }
        }
        OptionSwitch(
            "Include originals sent as files",
            "HEIC, RAW, PNG and other photos, and MKV or MOV videos, sent as documents",
            o.originals,
        ) { onChange(o.copy(originals = it)) }
        OptionSwitch("Show the chat on each photo", "A small chat picture in the corner of every tile", o.chatBadges) {
            onChange(o.copy(chatBadges = it))
        }
        OptionSwitch("Show each photo once", "A photo or video forwarded to several chats appears only once, where it was first sent", o.once) {
            onChange(o.copy(once = it))
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun OptionSwitch(title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!on) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = on, onCheckedChange = onChange)
    }
}

data class ChatPick(
    val chatId: Long,
    val title: String,
    val info: ChatInfo?,
    val photos: Int,
    val videos: Int,
    /** False while the chat is neither indexed nor counted yet. */
    val known: Boolean = true,
    val archived: Boolean = false,
    /** Telegram couldn't count it (a secret chat, or one you left). */
    val failed: Boolean = false,
)

/** Tick the chats the gallery should show; none ticked shows every chat. */
@Composable
fun ChatChooserContent(
    chats: List<ChatPick>,
    chosen: Set<Long>,
    onToggle: (Long) -> Unit,
    onShowAll: () -> Unit,
    onDone: () -> Unit,
    onVisible: (List<Long>) -> Unit = {},
    words: ChooserWords = ChooserWords.Gallery,
) {
    var query by remember { mutableStateOf("") }
    var withMedia by remember { mutableStateOf(false) }
    val shown = remember(chats, query, withMedia) {
        val q = query.trim().lowercase(Locale.getDefault())
        chats.filter { c ->
            (q.isEmpty() || c.title.lowercase(Locale.getDefault()).contains(q)) &&
                (!withMedia || c.chatId in chosen || !c.known || c.photos + c.videos > 0)
        }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(shown, listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long } }
            .distinctUntilChanged()
            .collect { onVisible(it) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text(words.title, style = MaterialTheme.typography.titleLarge)
        Text(
            if (chosen.isEmpty()) words.none else words.some(chosen.size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Find a chat") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !withMedia, onClick = { withMedia = false }, label = { Text("All chats") })
            FilterChip(selected = withMedia, onClick = { withMedia = true }, label = { Text(words.withChip) })
        }
        Text(
            GalleryWords.count(shown.size, "chat", "chats"),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), state = listState) {
            items(shown, key = { it.chatId }) { c ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onToggle(c.chatId) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniAvatar(c.title, c.info, 40.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            words.line(c),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Checkbox(checked = c.chatId in chosen, onCheckedChange = { onToggle(c.chatId) })
                }
                HorizontalDivider()
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val all = words.showAll
            if (all != null) TextButton(onClick = onShowAll, enabled = chosen.isNotEmpty()) { Text(all) }
            Spacer(Modifier.weight(1f))
            Button(onClick = onDone) { Text("Done") }
        }
    }
}

/** What a chat chooser says: the gallery's, Music's or Video songs'. */
data class ChooserWords(
    val title: String,
    /** Under the title when nothing is ticked. */
    val none: String,
    val some: (Int) -> String,
    val withChip: String,
    val line: (ChatPick) -> String,
    /** The button that clears the ticks; null for none. */
    val showAll: String? = "Show every chat",
) {
    companion object {
        val Gallery = ChooserWords(
            title = "Chats in your gallery",
            none = "Showing every chat. Tick chats to show only those.",
            some = { "Showing ${GalleryWords.count(it, "chat", "chats")} you ticked." },
            withChip = "With photos or videos",
            line = { c -> GalleryWords.pickLine(c.photos, c.videos, c.known, c.archived, c.failed) },
        )

        val Music = ChooserWords(
            title = "Chats for Music",
            none = "Songs from every chat. Tick groups or channels to play only theirs.",
            some = { "Songs from ${GalleryWords.count(it, "chat", "chats")} you ticked." },
            withChip = "With songs",
            line = { c -> GalleryWords.kindLine(c.photos, "song", "songs", c.known, c.archived, c.failed) },
            showAll = "Every chat",
        )

        val VideoSongs = ChooserWords(
            title = "Chats for Video songs",
            none = "Tick the groups and channels where you get video songs.",
            some = { "Videos from ${GalleryWords.count(it, "chat", "chats")} you ticked." },
            withChip = "With videos",
            line = { c -> GalleryWords.kindLine(c.photos, "video", "videos", c.known, c.archived, c.failed) },
            showAll = "Untick all",
        )
    }
}

/**
 * Every chat for a Music or Video songs chooser, Saved Messages first then Telegram's order; the
 * count (songs or videos) goes in [ChatPick.photos]. Hidden chats stay out.
 */
fun kindPicks(
    listed: List<ChatInfo>,
    savedId: Long?,
    counts: Map<Long, KindCount>,
    hidden: Set<Long>,
    titleOf: (Long) -> String,
): List<ChatPick> =
    listed.sortedWith(
        compareByDescending<ChatInfo> { it.id == savedId }
            .thenBy { it.order == 0L }
            .thenByDescending { if (it.order != 0L) it.order else it.archiveOrder },
    ).filter { it.id !in hidden }.distinctBy { it.id }.map { c ->
        val n = counts[c.id]
        ChatPick(
            c.id, titleOf(c.id), c, (n?.count ?: 0).coerceAtLeast(0), 0,
            known = n != null && n.count >= 0,
            archived = c.order == 0L && c.archiveOrder != 0L && c.id != savedId,
            failed = n != null && n.count < 0,
        )
    }

/** The Albums tab: every chat with photos or videos, as a cover and a count. */
@Composable
fun AlbumsContent(
    albums: List<AlbumData>,
    sort: Int,
    onSort: (Int) -> Unit,
    coverFor: (AlbumData) -> TgMedia?,
    onOpen: (AlbumData) -> Unit,
    state: LazyGridState = rememberLazyGridState(),
    footer: @Composable () -> Unit = {},
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "sort", span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Recent", "Most items", "A–Z").forEachIndexed { i, label ->
                    FilterChip(selected = sort == i, onClick = { onSort(i) }, label = { Text(label) })
                }
            }
        }
        items(albums.size, key = { albums[it].chatId }) { i ->
            val a = albums[i]
            Column(Modifier.clickable { onOpen(a) }) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    val m = if (a.coverMsg != 0L) coverFor(a) else null
                    if (m != null) TdImage(tilePicture(m), m.mini, Modifier.fillMaxSize(), priority = 12)
                    if (a.coverMsg == 0L) {
                        // Not indexed yet: the chat's own picture until the album is opened.
                        Box(Modifier.align(Alignment.Center)) { MiniAvatar(a.title, a.info, 72.dp) }
                    } else {
                        Box(Modifier.align(Alignment.BottomStart).padding(8.dp).border(2.dp, Color.White, CircleShape)) {
                            MiniAvatar(a.title, a.info, 30.dp)
                        }
                    }
                }
                Text(
                    a.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp, start = 2.dp),
                )
                Text(
                    GalleryWords.albumCounts(a.photos, a.videos),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 2.dp),
                )
            }
        }
        item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { footer() }
    }
}

/**
 * Every chat for the chooser: Saved Messages first, then your chat list in Telegram's order, then the
 * Archive, then chats you have left that still have photos in the index. Hidden chats stay out.
 */
fun chooserPicks(
    listed: List<ChatInfo>,
    savedId: Long?,
    indexed: List<AlbumRow>,
    counts: Map<Long, ChatCount>,
    hidden: Set<Long>,
    titleOf: (Long) -> String,
    infoOf: (Long) -> ChatInfo?,
): List<ChatPick> {
    val idx = indexed.associateBy { it.chatId }
    val ordered = listed.sortedWith(
        compareByDescending<ChatInfo> { it.id == savedId }
            .thenBy { it.order == 0L }
            .thenByDescending { if (it.order != 0L) it.order else it.archiveOrder },
    )
    val out = ArrayList<ChatPick>(ordered.size + indexed.size)
    val seen = HashSet<Long>()
    for (c in ordered) {
        if (c.id in hidden || !seen.add(c.id)) continue
        val (p, v) = BestCount.of(idx[c.id], counts[c.id])
        out += ChatPick(
            c.id, titleOf(c.id), c, p, v,
            known = !BestCount.unknown(idx[c.id], counts[c.id]),
            archived = c.order == 0L && c.archiveOrder != 0L && c.id != savedId,
            failed = BestCount.failed(idx[c.id], counts[c.id]),
        )
    }
    for (a in indexed) {
        if (a.chatId in hidden || !seen.add(a.chatId)) continue
        out += ChatPick(a.chatId, titleOf(a.chatId), infoOf(a.chatId), a.photos, a.videos)
    }
    return out
}

/** Albums: the chats in the index, plus chats Telegram says have photos or videos not indexed yet. */
fun allAlbums(
    indexed: List<AlbumRow>,
    listed: List<ChatInfo>,
    counts: Map<Long, ChatCount>,
    hidden: Set<Long>,
    titleOf: (Long) -> String,
    infoOf: (Long) -> ChatInfo?,
): List<AlbumData> {
    val out = ArrayList<AlbumData>(indexed.size + listed.size)
    val seen = HashSet<Long>()
    for (a in indexed) {
        if (a.chatId in hidden || !seen.add(a.chatId)) continue
        val (p, v) = BestCount.of(a, counts[a.chatId])
        out += AlbumData(a.chatId, titleOf(a.chatId), infoOf(a.chatId), p, v, a.lastDate, a.coverChat, a.coverMsg)
    }
    for (c in listed) {
        if (c.id in hidden || c.id in seen) continue
        val n = counts[c.id] ?: continue
        val p = n.photos.coerceAtLeast(0)
        val v = n.videos.coerceAtLeast(0)
        if (p + v == 0) continue
        seen += c.id
        out += AlbumData(c.id, titleOf(c.id), c, p, v, 0, c.id, 0L)
    }
    return out
}

/** Orders albums: 0 most recent, 1 most items, 2 by name. */
fun sortAlbums(list: List<AlbumData>, sort: Int): List<AlbumData> = when (sort) {
    1 -> list.sortedByDescending { it.photos + it.videos }
    2 -> list.sortedBy { it.title.lowercase(Locale.getDefault()) }
    else -> list.sortedByDescending { it.lastDate }
}

/** A short grey note with an optional action, shown above the grid. */
@Composable
fun GalleryNote(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
            if (action != null) TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/** Header rows of a grid that are selected entirely. */
fun headerKeys(rows: RowSet, h: Header): List<String> = (h.firstRow..h.lastRow).map { rows.key(it) }
