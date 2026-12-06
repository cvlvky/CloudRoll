package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.KindCounts
import com.cvlvky.cloudroll.player.Music
import com.cvlvky.cloudroll.tg.MediaFilter
import com.cvlvky.cloudroll.tg.Repo
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.delay

private enum class MusicView(val label: String) {
    SONGS("All songs"),
    FAVOURITES("Favourites"),
    RECENT("Recent"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    MOST("Most played"),
    VOICE("Voice messages"),
}

/** Every song and voice message from your chats, playable like a music app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen() {
    val ctx = LocalContext.current
    var viewName by rememberSaveable { mutableStateOf(MusicView.SONGS.name) }
    val view = MusicView.valueOf(viewName)
    var searching by rememberSaveable { mutableStateOf(false) }
    var queryInput by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val favourites by Prefs.favourites.flow.collectAsState()
    val now by Music.state.collectAsState()
    val chosen = rememberChosen(Prefs.musicChats)
    var choosing by remember { mutableStateOf(false) }

    val bar = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Column(Modifier.fillMaxSize().nestedScroll(bar.nestedScrollConnection)) {
        TopAppBar(
            scrollBehavior = bar,
            title = {
                if (searching) {
                    OutlinedTextField(
                        value = queryInput,
                        onValueChange = { queryInput = it },
                        placeholder = { Text("Song, artist or file name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text("Music")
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
                    IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search") }
                    SettingsAction()
                }
            },
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Which chats the songs come from: every chat, or the groups and channels you tick.
            ChatsChip(chosenLabel(chosen, "All chats"), chosen.isNotEmpty()) { choosing = true }
            MusicView.entries.forEach { v ->
                FilterChip(selected = v == view, onClick = { viewName = v.name }, label = { Text(v.label) })
            }
        }
        when (view) {
            MusicView.FAVOURITES -> FavouritesList(favourites, now.key)
            MusicView.RECENT -> RecentList(now.key)
            MusicView.ARTISTS -> ArtistsList(now.key)
            MusicView.ALBUMS -> AlbumsList(now.key)
            MusicView.MOST -> MostPlayedList(now.key)
            else -> {
                val filter = if (view == MusicView.VOICE) MediaFilter.VOICE else MediaFilter.MUSIC
                val feed = remember(view, query, chosen) {
                    if (chosen.isEmpty()) Feeds.all(filter, query) else ChatFeeds.of(chosen, listOf(filter), query)
                }
                TrackList(feed, now.key, favourites, limited = chosen.isNotEmpty())
            }
        }
    }
    if (choosing) KindChooserSheet(Prefs.musicChats, KindCounts.songs, ChooserWords.Music) { choosing = false }
}

@Composable
private fun TrackList(feed: Feed, playingKey: String, favourites: Set<String>, limited: Boolean = false) {
    val ctx = LocalContext.current
    val state = rememberLazyListState()
    LaunchedEffect(feed) { if (feed.items.isEmpty()) feed.loadMore() }
    LaunchedEffect(feed, state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (last >= state.layoutInfo.totalItemsCount - 10) feed.loadMore()
        }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
        if (feed.items.isNotEmpty()) {
            item {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { Music.play(ctx, feed.items.toList(), 0) }) {
                        SmallIcon(Icons.Filled.PlayArrow)
                        Text("  Play all")
                    }
                    OutlinedButton(onClick = { Music.play(ctx, feed.items.toList(), 0, shuffle = true) }) {
                        SmallIcon(Icons.Filled.Shuffle)
                        Text("  Shuffle")
                    }
                }
            }
        }
        itemsIndexed(feed.items, key = { _, m -> m.key }) { i, m ->
            TrackRow(m, playing = m.key == playingKey, favourite = m.key in favourites) {
                Music.play(ctx, feed.items.toList(), i)
            }
        }
        item {
            when {
                feed.loading -> Loading()
                feed.error != null -> EmptyState(Icons.Filled.Refresh, "Couldn't load", feed.error.orEmpty(), action = "Try again") { feed.loadMore() }
                feed.done && feed.items.isEmpty() -> EmptyState(
                    Icons.Filled.LibraryMusic,
                    if (limited) "No songs in these chats" else "No music yet",
                    if (limited) {
                        "The chats you ticked have no songs here. Tap the chats chip to pick others, or choose All chats."
                    } else {
                        "Songs sent in your chats and channels show up here. Join a music channel in Telegram, or send songs to Saved Messages."
                    },
                )
            }
        }
    }
}

@Composable
private fun TrackRow(m: TgMedia, playing: Boolean, favourite: Boolean, onClick: () -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    MediaRow(
        m,
        showChat = true,
        trailing = {
            IconButton(onClick = { Prefs.toggleFavourite(m.key) }) {
                Icon(
                    if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (favourite) "Remove from favourites" else "Add to favourites",
                    tint = if (favourite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (playing) Icon(Icons.Filled.MusicNote, "Playing", tint = MaterialTheme.colorScheme.primary)
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, "More for this song", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Play next") },
                        onClick = { menu = false; Music.playNext(ctx, listOf(m)) },
                    )
                    DropdownMenuItem(
                        text = { Text("Add to queue") },
                        onClick = { menu = false; Music.addToQueue(ctx, listOf(m)) },
                    )
                    DropdownMenuItem(
                        text = { Text("Open the player") },
                        onClick = { menu = false; Nav.go(Screen.Player) },
                    )
                }
            }
        },
        onClick = onClick,
    )
}

/** Favourites are kept as chat and message ids; their details are fetched from Telegram. */
@Composable
private fun FavouritesList(keys: Set<String>, playingKey: String) {
    val ctx = LocalContext.current
    val items = remember { mutableStateListOf<TgMedia>() }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(keys) {
        loading = true
        val loaded = keys.mapNotNull { k ->
            val parts = k.split(':')
            val chat = parts.getOrNull(0)?.toLongOrNull()
            val msg = parts.getOrNull(1)?.toLongOrNull()
            if (chat == null || msg == null) null else Repo.media(chat, msg)
        }.sortedByDescending { it.date }
        items.clear()
        items.addAll(loaded)
        loading = false
    }
    if (loading && items.isEmpty()) {
        Loading()
        return
    }
    if (items.isEmpty()) {
        EmptyState(Icons.Filled.FavoriteBorder, "No favourites", "Tap the heart on a song to keep it here.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { Music.play(ctx, items.toList(), 0) }) {
                    SmallIcon(Icons.Filled.PlayArrow)
                    Text("  Play all")
                }
                OutlinedButton(onClick = { Music.play(ctx, items.toList(), 0, shuffle = true) }) {
                    SmallIcon(Icons.Filled.Shuffle)
                    Text("  Shuffle")
                }
            }
        }
        itemsIndexed(items, key = { _, m -> m.key }) { i, m ->
            TrackRow(m, playing = m.key == playingKey, favourite = true) { Music.play(ctx, items.toList(), i) }
        }
    }
}
