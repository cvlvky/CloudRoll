package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicVideo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.KindCounts
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.MediaFilter
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.transfer.SaveEngine
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.launch

/** Words for the Video songs list. */
object VideoSongWords {
    private val link = Regex("(?:https?://|www\\.|t\\.me/)\\S+", RegexOption.IGNORE_CASE)
    private val mention = Regex("(?<![\\p{L}\\p{N}_])[@#][\\p{L}\\p{N}_]{2,}")
    private val ext = Regex("\\.(mp4|mkv|webm|mov|avi|m4v|3gp|ts)$", RegexOption.IGNORE_CASE)

    /**
     * A song's name for a video: the caption's first line without links, @names and #tags, else the
     * file name without its extension and dots, else "Video".
     */
    fun title(caption: String, fileName: String): String {
        val line = caption.lineSequence()
            .map { it.replace(link, " ").replace(mention, " ").replace(Regex("\\s+"), " ").trim(' ', '-', '|', '•', ':') }
            .firstOrNull { it.count(Char::isLetterOrDigit) >= 2 }
        if (line != null) return line.take(90)
        val name = fileName.replace(ext, "").replace(Regex("[._]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (name.count(Char::isLetterOrDigit) >= 2) return name.take(90)
        return "Video"
    }

    /** "Channel name · 3 Dec · 4:12". */
    fun line(chat: String, day: String, duration: Int): String =
        listOfNotNull(chat.ifBlank { null }, day, if (duration > 0) Fmt.duration(duration) else null).joinToString(" · ")

    /** A shuffled copy that starts with the given video, so it plays first. */
    fun <T> shuffledFrom(list: List<T>, first: Int, seed: Long = System.nanoTime()): List<T> {
        if (list.isEmpty()) return list
        val head = list[first.coerceIn(0, list.lastIndex)]
        return listOf(head) + list.filterIndexed { i, _ -> i != first.coerceIn(0, list.lastIndex) }.shuffled(java.util.Random(seed))
    }

    fun isVideoSong(m: TgMedia): Boolean = m.isVideo && m.kind != Kind.GIF
}

/** The Video songs tab: videos from the chats you pick, newest first, played one after another. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoSongsScreen() {
    val ctx = LocalContext.current
    val chosen = rememberChosen(Prefs.videoSongChats)
    var choosing by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var queryInput by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val bar = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Column(Modifier.fillMaxSize().nestedScroll(bar.nestedScrollConnection)) {
        TopAppBar(
            scrollBehavior = bar,
            title = {
                if (searching) {
                    OutlinedTextField(
                        value = queryInput,
                        onValueChange = { queryInput = it },
                        placeholder = { Text("Song or singer") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text("Video songs")
                }
            },
            actions = {
                if (searching) {
                    IconButton(onClick = { query = queryInput.trim() }) { Icon(Icons.Filled.Search, "Search") }
                    IconButton(onClick = {
                        searching = false
                        queryInput = ""
                        query = ""
                    }) { Icon(Icons.Filled.Close, "Close search") }
                } else {
                    if (chosen.isNotEmpty()) IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search") }
                    SettingsAction()
                }
            },
        )
        if (chosen.isEmpty()) {
            EmptyState(
                Icons.Filled.MusicVideo,
                "Pick your video song chats",
                "Choose the groups and channels where you get video songs. Their videos show up here, newest first, and play one after another.",
                action = "Choose chats",
            ) { choosing = true }
        } else {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = true,
                    onClick = { choosing = true },
                    label = { Text(chosenLabel(chosen, "Choose chats"), maxLines = 1) },
                    leadingIcon = { Icon(Icons.Filled.Groups, null, Modifier.size(18.dp)) },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp)) },
                )
            }
            val feed = remember(chosen, query) { ChatFeeds.of(chosen, listOf(MediaFilter.VIDEOS, MediaFilter.FILES), query, VideoSongWords::isVideoSong) }
            VideoSongList(feed, query.isNotBlank())
        }
    }
    if (choosing) KindChooserSheet(Prefs.videoSongChats, KindCounts.videos, ChooserWords.VideoSongs) { choosing = false }
}

@Composable
private fun VideoSongList(feed: Feed, searched: Boolean, state: LazyListState = rememberLazyListState()) {
    LaunchedEffect(feed) { if (feed.items.isEmpty()) feed.loadMore() }
    LaunchedEffect(feed, state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (last >= state.layoutInfo.totalItemsCount - 6) feed.loadMore()
        }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp)) {
        if (feed.items.isNotEmpty()) {
            item(key = "play") {
                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { openViewer(feed.items.toList(), 0, playAll = true) }) {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play all")
                    }
                    OutlinedButton(onClick = {
                        val list = feed.items.toList()
                        if (list.isNotEmpty()) openViewer(VideoSongWords.shuffledFrom(list, (list.indices).random()), 0, playAll = true)
                    }) {
                        Icon(Icons.Filled.Shuffle, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle")
                    }
                }
            }
        }
        itemsIndexed(feed.items, key = { _, m -> m.key }) { i, m ->
            VideoSongCard(m, Modifier.animateItem()) { openViewer(feed.items.toList(), i, playAll = true) }
        }
        item(key = "end") {
            when {
                feed.loading -> Loading()
                feed.error != null -> EmptyState(Icons.Filled.Refresh, "Couldn't load", feed.error.orEmpty(), action = "Try again") { feed.loadMore() }
                feed.done && feed.items.isEmpty() -> EmptyState(
                    Icons.Filled.MusicVideo,
                    if (searched) "Nothing matches" else "No videos in these chats",
                    if (searched) "Try another word from the song's name." else "The chats you ticked have no videos yet. Tap the chats chip to pick others.",
                )
            }
        }
    }
}

/** One video song: a wide picture with its length, the song's name and where it came from. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoSongCard(m: TgMedia, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                menu = true
            }),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp))) {
            if (m.thumb != null || m.mini != null) {
                TdImage(m.thumb, m.mini, Modifier.fillMaxSize(), target = 640)
            } else {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MusicVideo, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
                }
            }
            if (m.duration > 0) {
                Surface(
                    color = Color.Black.copy(alpha = 0.62f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                ) {
                    Text(
                        Fmt.duration(m.duration),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Row(Modifier.padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    VideoSongWords.title(m.caption, m.fileName),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    VideoSongWords.line(Tg.chatTitle(m.chatId), Fmt.day(m.date), 0) + " · " + Fmt.size(m.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Save to phone") },
                        leadingIcon = { Icon(Icons.Filled.Download, null) },
                        enabled = m.canSave,
                        onClick = {
                            menu = false
                            SaveEngine.enqueue(ctx, listOf(m), Tg.chatTitle(m.chatId))
                            toast(ctx, "Saving to your phone")
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Share") },
                        leadingIcon = { Icon(Icons.Filled.Share, null) },
                        enabled = m.canSave,
                        onClick = {
                            menu = false
                            scope.launch {
                                toast(ctx, "Getting the video…")
                                val p = Tg.localPath(m.file, 16)
                                if (p != null) shareFile(ctx, p, m.mime) else toast(ctx, "Download failed")
                            }
                        },
                    )
                }
            }
        }
    }
}
