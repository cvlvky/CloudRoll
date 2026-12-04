package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.data.Db
import com.cvlvky.cloudroll.data.Playlist
import com.cvlvky.cloudroll.data.PlaylistItem
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.KindCounts
import com.cvlvky.cloudroll.gallery.TileCache
import com.cvlvky.cloudroll.music.MusicLib
import com.cvlvky.cloudroll.music.SongGroupRow
import com.cvlvky.cloudroll.player.Music
import com.cvlvky.cloudroll.tg.MediaFilter
import com.cvlvky.cloudroll.tg.Repo
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class MusicView(val label: String) {
    SONGS("All songs"),
    FAVOURITES("Favourites"),
    PLAYLISTS("Playlists"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    RECENT("Recently played"),
    MOST("Most played"),
    VOICE("Voice messages"),
}

/** Chats songs come from (empty: every chat), as ids. */
@Composable
private fun musicScope(): Pair<Set<Long>, Set<Long>> {
    val chosen = rememberChosen(Prefs.musicChats)
    val hiddenRaw by Prefs.hiddenChats.flow.collectAsState()
    val hidden = remember(hiddenRaw) { hiddenRaw.mapNotNull { it.toLongOrNull() }.toSet() }
    return chosen to hidden
}

/** Every song and voice message from your chats, playable like a music app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen() {
    var viewName by rememberSaveable { mutableStateOf(MusicView.SONGS.name) }
    val view = MusicView.valueOf(viewName)
    var searching by rememberSaveable { mutableStateOf(false) }
    var queryInput by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val favourites by Prefs.favourites.flow.collectAsState()
    val now by Music.state.collectAsState()
    val chosen = rememberChosen(Prefs.musicChats)
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { MusicLib.refresh() }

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
                    IconButton(onClick = {
                        searching = true
                        if (view != MusicView.VOICE) viewName = MusicView.SONGS.name
                    }) { Icon(Icons.Filled.Search, "Search") }
                    IconButton(onClick = { Nav.go(Screen.Equalizer) }) { Icon(Icons.Filled.GraphicEq, "Equalizer") }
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
            MusicView.FAVOURITES -> KeyedTrackList(favourites.toList(), now.key, favourites, Icons.Filled.FavoriteBorder, "No favourites", "Tap the heart on a song to keep it here.", newestFirst = true)
            MusicView.PLAYLISTS -> PlaylistsList()
            MusicView.ARTISTS -> GroupList(artists = true)
            MusicView.ALBUMS -> GroupList(artists = false)
            MusicView.RECENT -> {
                val keys by produceState(emptyList<String>(), now.key) { value = withContext(Dispatchers.IO) { Db.recentPlays(100) } }
                KeyedTrackList(keys, now.key, favourites, Icons.Filled.History, "Nothing played yet", "Songs you play show up here, newest first.")
            }
            MusicView.MOST -> {
                val keys by produceState(emptyList<String>(), now.key) { value = withContext(Dispatchers.IO) { Db.mostPlayed(100).map { it.first } } }
                KeyedTrackList(keys, now.key, favourites, Icons.Filled.TrendingUp, "Nothing played twice yet", "Songs you play again and again show up here.")
            }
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

/** "Play all" and "Shuffle" above a list of songs. */
@Composable
private fun PlayButtons(list: () -> List<TgMedia>) {
    val ctx = LocalContext.current
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { Music.play(ctx, list(), 0) }) {
            SmallIcon(Icons.Filled.PlayArrow)
            Text("  Play all")
        }
        OutlinedButton(onClick = { Music.play(ctx, list(), 0, shuffle = true) }) {
            SmallIcon(Icons.Filled.Shuffle)
            Text("  Shuffle")
        }
    }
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
            item { PlayButtons { feed.items.toList() } }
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

/**
 * A song as a row, with a heart and a menu: play next, add to the queue, add to a playlist, open
 * the chat (and [extraMenu] for lists with their own actions).
 */
@Composable
fun TrackRow(
    m: TgMedia,
    playing: Boolean,
    favourite: Boolean,
    extraMenu: (@Composable (close: () -> Unit) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var addTo by remember { mutableStateOf(false) }
    MediaRow(
        m,
        showChat = true,
        trailing = {
            if (playing) Icon(Icons.Filled.MusicNote, "Playing", tint = MaterialTheme.colorScheme.primary)
            IconButton(onClick = { Prefs.toggleFavourite(m.key) }) {
                Icon(
                    if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (favourite) "Remove from favourites" else "Add to favourites",
                    tint = if (favourite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Play next") }, leadingIcon = { Icon(Icons.Filled.SkipNext, null) }, onClick = {
                        menu = false
                        Music.playNext(ctx, listOf(m))
                        toast(ctx, "Plays next")
                    })
                    DropdownMenuItem(text = { Text("Add to the queue") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) }, onClick = {
                        menu = false
                        Music.addToQueue(ctx, listOf(m))
                        toast(ctx, "Added to the queue")
                    })
                    DropdownMenuItem(text = { Text("Add to a playlist") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) }, onClick = {
                        menu = false
                        addTo = true
                    })
                    DropdownMenuItem(text = { Text("Open the chat") }, leadingIcon = { Icon(Icons.Filled.Chat, null) }, onClick = {
                        menu = false
                        Nav.go(Screen.ChatMedia(m.chatId, MediaFilter.MUSIC))
                    })
                    extraMenu?.invoke { menu = false }
                }
            }
        },
        onClick = onClick,
    )
    if (addTo) AddToPlaylistDialog(listOf(m)) { addTo = false }
}

/** Songs kept as "chat:message" keys (favourites, history), fetched from Telegram. */
@Composable
private fun KeyedTrackList(
    keys: List<String>,
    playingKey: String,
    favourites: Set<String>,
    emptyIcon: androidx.compose.ui.graphics.vector.ImageVector,
    emptyTitle: String,
    emptyText: String,
    newestFirst: Boolean = false,
) {
    val ctx = LocalContext.current
    val items = remember { mutableStateListOf<TgMedia>() }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(keys) {
        loading = true
        val pairs = keys.mapNotNull { k ->
            val chat = k.substringBefore(':').toLongOrNull()
            val msg = k.substringAfter(':').toLongOrNull()
            if (chat == null || msg == null) null else chat to msg
        }
        val loaded = TileCache.resolve(pairs).filter { it.isAudio && !Prefs.isHidden(it.chatId) }
        val ordered = if (newestFirst) loaded.sortedByDescending { it.date } else loaded.sortedBy { keys.indexOf(it.key) }
        items.clear()
        items.addAll(ordered)
        loading = false
    }
    if (loading && items.isEmpty()) {
        Loading()
        return
    }
    if (items.isEmpty()) {
        EmptyState(emptyIcon, emptyTitle, emptyText)
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { PlayButtons { items.toList() } }
        itemsIndexed(items, key = { _, m -> m.key }) { i, m ->
            TrackRow(m, playing = m.key == playingKey, favourite = m.key in favourites) { Music.play(ctx, items.toList(), i) }
        }
    }
}

// ---- Playlists ----

@Composable
private fun PlaylistsList() {
    var version by remember { mutableStateOf(0) }
    val lists by produceState(emptyList<Playlist>(), version) { value = withContext(Dispatchers.IO) { Db.playlists() } }
    var creating by remember { mutableStateOf(false) }
    PlaylistRows(lists, onNew = { creating = true }, onOpen = { Nav.go(Screen.Playlist(it.id)) })
    if (creating) {
        NameDialog("New playlist", "", onDismiss = { creating = false }) { name ->
            creating = false
            UiScope.launch {
                val id = withContext(Dispatchers.IO) { Db.createPlaylist(name) }
                version++
                if (id > 0) Nav.go(Screen.Playlist(id))
            }
        }
    }
}

/** Your playlists as rows, with "New playlist" first (also drawn in tests). */
@Composable
fun PlaylistRows(lists: List<Playlist>, onNew: () -> Unit, onOpen: (Playlist) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onNew).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Text("New playlist", Modifier.padding(start = 12.dp), fontWeight = FontWeight.Medium)
            }
        }
        items(lists, key = { it.id }) { p ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(p) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(p.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (p.count == 1) "1 song" else "${p.count} songs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (lists.isEmpty()) {
            item {
                Text(
                    "Make a playlist, then add songs from any chat with the ⋮ button on a song.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

/** Asks for a name. */
@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it.take(80) }, singleLine = true, placeholder = { Text("Name") }) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(text.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Adds songs to a playlist you pick (or a new one). */
@Composable
fun AddToPlaylistDialog(items: List<TgMedia>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val lists by produceState(emptyList<Playlist>()) { value = withContext(Dispatchers.IO) { Db.playlists() } }
    var naming by remember { mutableStateOf(false) }
    fun add(id: Long, name: String) {
        UiScope.launch {
            val n = withContext(Dispatchers.IO) {
                Db.addToPlaylist(id, items.filter { it.isAudio }.map { PlaylistItem(it.key, it.displayName, it.performer, 0) })
            }
            toast(ctx, if (n == 0) "Already in $name" else "Added to $name")
        }
        onDismiss()
    }
    if (naming) {
        NameDialog("New playlist", "", onDismiss = onDismiss) { name ->
            UiScope.launch {
                val id = withContext(Dispatchers.IO) { Db.createPlaylist(name) }
                if (id > 0) add(id, name)
            }
            onDismiss()
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to a playlist") },
        text = {
            LazyColumn {
                item {
                    Row(Modifier.fillMaxWidth().clickable { naming = true }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.primary)
                        Text("  New playlist", color = MaterialTheme.colorScheme.primary)
                    }
                }
                items(lists, key = { it.id }) { p ->
                    Text(
                        "${p.name}  ·  ${p.count}",
                        modifier = Modifier.fillMaxWidth().clickable { add(p.id, p.name) }.padding(vertical = 10.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** One playlist: play it, reorder, take songs out, rename or delete it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(id: Long) {
    val ctx = LocalContext.current
    val now by Music.state.collectAsState()
    val favourites by Prefs.favourites.flow.collectAsState()
    var version by remember { mutableStateOf(0) }
    val playlist by produceState<Playlist?>(null, version) { value = withContext(Dispatchers.IO) { Db.playlist(id) } }
    val loaded by produceState<List<PlaylistItem>?>(null, version) { value = withContext(Dispatchers.IO) { Db.playlistItems(id) } }
    val entries = loaded.orEmpty()
    val items = remember { mutableStateListOf<TgMedia>() }
    var loading by remember { mutableStateOf(true) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(loaded) {
        val list = loaded ?: return@LaunchedEffect
        val pairs = list.mapNotNull { e -> e.key.substringBefore(':').toLongOrNull()?.let { c -> e.key.substringAfter(':').toLongOrNull()?.let { m -> c to m } } }
        val got = TileCache.resolve(pairs).associateBy { it.key }
        items.clear()
        items.addAll(list.mapNotNull { got[it.key] })
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = {
                Column {
                    Text(playlist?.name ?: "Playlist", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${entries.size} songs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            actions = {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = {
                            menu = false
                            renaming = true
                        })
                        DropdownMenuItem(text = { Text("Delete playlist") }, onClick = {
                            menu = false
                            deleting = true
                        })
                    }
                }
            },
        )
        when {
            loading -> Loading()
            entries.isEmpty() -> EmptyState(Icons.AutoMirrored.Filled.QueueMusic, "No songs yet", "Add songs with the ⋮ button on any song, or in the player.")
            else -> {
                val missing = entries.size - items.size
                LazyColumn(Modifier.fillMaxSize()) {
                    item { PlayButtons { items.toList() } }
                    if (missing > 0) {
                        item {
                            Text(
                                "$missing ${if (missing == 1) "song is" else "songs are"} no longer in their chats.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                    itemsIndexed(items, key = { _, m -> m.key }) { i, m ->
                        Column(Modifier.animateItem()) {
                            TrackRow(
                                m,
                                playing = m.key == now.key,
                                favourite = m.key in favourites,
                                extraMenu = { close ->
                                    if (i > 0) {
                                        DropdownMenuItem(text = { Text("Move up") }, onClick = {
                                            close()
                                            val from = entries.indexOfFirst { it.key == m.key }
                                            UiScope.launch {
                                                withContext(Dispatchers.IO) { Db.movePlaylistItem(id, from, from - 1) }
                                                version++
                                            }
                                        })
                                    }
                                    if (i < items.lastIndex) {
                                        DropdownMenuItem(text = { Text("Move down") }, onClick = {
                                            close()
                                            val from = entries.indexOfFirst { it.key == m.key }
                                            UiScope.launch {
                                                withContext(Dispatchers.IO) { Db.movePlaylistItem(id, from, from + 1) }
                                                version++
                                            }
                                        })
                                    }
                                    DropdownMenuItem(text = { Text("Remove from this playlist") }, onClick = {
                                        close()
                                        UiScope.launch {
                                            withContext(Dispatchers.IO) { Db.removeFromPlaylist(id, m.key) }
                                            version++
                                        }
                                    })
                                },
                            ) { Music.play(ctx, items.toList(), i) }
                        }
                    }
                }
            }
        }
    }
    if (renaming) {
        NameDialog("Rename playlist", playlist?.name.orEmpty(), onDismiss = { renaming = false }) { name ->
            renaming = false
            UiScope.launch {
                withContext(Dispatchers.IO) { Db.renamePlaylist(id, name) }
                version++
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this playlist?") },
            text = { Text("The songs stay in their chats; only the list goes.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    UiScope.launch {
                        withContext(Dispatchers.IO) { Db.deletePlaylist(id) }
                        Nav.back()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

// ---- Artists and albums ----

/** "Chat · 5 Mar 2025": a name for songs posted together with no caption. */
fun postedTogetherName(chatId: Long, date: Int): String = "${Tg.chatTitle(chatId)} · ${Fmt.day(date)}"

@Composable
private fun GroupList(artists: Boolean) {
    val ctx = LocalContext.current
    val (chosen, hidden) = musicScope()
    val version by MusicLib.version.collectAsState()
    val status by MusicLib.status.collectAsState()
    val rows by produceState<List<SongGroupRow>?>(null, chosen, hidden, version, artists) {
        value = withContext(Dispatchers.Default) {
            val songs = MusicLib.songs(chosen, hidden)
            if (artists) MusicLib.artists(songs) else MusicLib.albums(songs) { postedTogetherName(it.chatId, it.date) }
        }
    }
    if (!artists) {
        // Album names are read from the songs' own tags while Albums is open, on Wi-Fi.
        DisposableEffect(chosen, hidden) {
            MusicLib.readTags(ctx, chosen, hidden)
            onDispose { MusicLib.stopTags() }
        }
    }
    val list = rows
    val note = when {
        status.syncing -> "Finding the songs in your chats… ${status.songs}"
        !artists && status.readingTags && status.tagsLeft > 0 -> "Reading album names from your songs on Wi-Fi… ${status.tagsLeft} to go"
        !artists && status.tagsLeft > 0 -> "Album names come from the songs' own tags. A few hundred are read on Wi-Fi each time this list is open."
        else -> null
    }
    SongGroupRows(
        list = list,
        artists = artists,
        note = note,
        syncing = status.syncing,
        coverOf = { TileCache[it.key] },
        onOpen = { g -> Nav.go(Screen.SongGroup(if (artists) "artist" else "album", g.name)) },
        onLookAgain = { MusicLib.refresh(force = true) },
    )
    // Artwork for the rows (album covers come with the songs' messages).
    LaunchedEffect(list) {
        list?.take(200)?.let { l -> TileCache.ensureKeys(l.map { it.cover.chatId to it.cover.msgId }) }
    }
}

/** Artists or albums as rows (also drawn in tests). */
@Composable
fun SongGroupRows(
    list: List<SongGroupRow>?,
    artists: Boolean,
    note: String?,
    syncing: Boolean,
    coverOf: (com.cvlvky.cloudroll.music.Song) -> TgMedia?,
    onOpen: (SongGroupRow) -> Unit,
    onLookAgain: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        when {
            list == null -> Loading()
            list.isEmpty() && !syncing -> EmptyState(
                if (artists) Icons.Filled.Person else Icons.Filled.Album,
                if (artists) "No artists yet" else "No albums yet",
                if (artists) {
                    "Artists come from the songs in your chats. Pull in more music, or pick All chats."
                } else {
                    "Albums are songs that share an album name, or songs posted together in a chat."
                },
                action = "Look again",
            ) { onLookAgain() }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.name }) { g ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(g) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(if (artists) CircleShape else RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            val cover = coverOf(g.cover)
                            if (cover?.thumb != null || cover?.mini != null) {
                                TdImage(cover.thumb, cover.mini, Modifier.fillMaxSize(), target = 144)
                            } else if (artists) {
                                Text(g.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                            } else {
                                Icon(Icons.Filled.Album, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(g.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (g.count == 1) "1 song" else "${g.count} songs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** An artist's or an album's songs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongGroupScreen(kind: String, name: String) {
    val ctx = LocalContext.current
    val now by Music.state.collectAsState()
    val favourites by Prefs.favourites.flow.collectAsState()
    val (chosen, hidden) = musicScope()
    val items = remember { mutableStateListOf<TgMedia>() }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(kind, name, chosen, hidden) {
        val songs = withContext(Dispatchers.Default) {
            val all = MusicLib.songs(chosen, hidden)
            if (kind == "artist") MusicLib.songsOfArtist(all, name) else MusicLib.songsOfAlbum(all, name) { postedTogetherName(it.chatId, it.date) }
        }
        val got = TileCache.resolve(songs.map { it.chatId to it.msgId })
        items.clear()
        items.addAll(got)
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = {
                Column {
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        (if (kind == "artist") "Artist" else "Album") + " · " + (if (items.size == 1) "1 song" else "${items.size} songs"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
        when {
            loading -> Loading()
            items.isEmpty() -> EmptyState(Icons.Filled.MusicNote, "No songs", "These songs are no longer in your chats.")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                item { PlayButtons { items.toList() } }
                itemsIndexed(items, key = { _, m -> m.key }) { i, m ->
                    TrackRow(m, playing = m.key == now.key, favourite = m.key in favourites) { Music.play(ctx, items.toList(), i) }
                }
            }
        }
    }
}

/** What's coming up: tap to jump, move songs up or down, or take them out. */
@Composable
fun QueueScreen() {
    val now by Music.state.collectAsState()
    val qv by Music.queueVersion.collectAsState()
    val queue = remember(qv, now.index, now.shuffle, now.count) { Music.queue() }
    LaunchedEffect(now.active) { if (!now.active) Nav.back() }
    QueueContent(
        queue = queue,
        shuffle = now.shuffle,
        count = now.count,
        currentIndex = now.index,
        onBack = { Nav.back() },
        onPlay = { Music.playAt(it) },
        onMove = { from, to -> Music.move(from, to) },
        onRemove = { Music.removeAt(it) },
    )
}

/** The queue as a list (also drawn in tests). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueContent(
    queue: List<com.cvlvky.cloudroll.player.QueueEntry>,
    shuffle: Boolean,
    count: Int,
    currentIndex: Int,
    onBack: () -> Unit,
    onPlay: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
) {
    val state = rememberLazyListState()
    LaunchedEffect(Unit) {
        val at = queue.indexOfFirst { it.current }
        if (at > 2) state.scrollToItem(at - 2)
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = {
                Column {
                    Text("Up next")
                    Text(
                        if (shuffle) "${queue.size} songs · shuffled" else "${queue.size} songs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
        LazyColumn(Modifier.fillMaxSize(), state = state) {
            items(queue, key = { "${it.index}:${it.key}" }) { e ->
                var menu by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .background(if (e.current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                        .clickable { onPlay(e.index) }
                        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (e.current) Icons.Filled.MusicNote else Icons.Filled.PlayArrow,
                        null,
                        tint = if (e.current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(e.title.ifBlank { "Song" }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (e.current) FontWeight.SemiBold else FontWeight.Normal)
                        if (e.artist.isNotBlank()) Text(e.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (!shuffle && e.index > 0) {
                                DropdownMenuItem(text = { Text("Move up") }, onClick = {
                                    menu = false
                                    onMove(e.index, e.index - 1)
                                })
                            }
                            if (!shuffle && e.index < count - 1) {
                                DropdownMenuItem(text = { Text("Move down") }, onClick = {
                                    menu = false
                                    onMove(e.index, e.index + 1)
                                })
                            }
                            if (!e.current) {
                                DropdownMenuItem(text = { Text("Play next") }, onClick = {
                                    menu = false
                                    onMove(e.index, if (e.index > currentIndex) currentIndex + 1 else currentIndex)
                                })
                            }
                            DropdownMenuItem(text = { Text("Remove from the queue") }, onClick = {
                                menu = false
                                onRemove(e.index)
                            })
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
