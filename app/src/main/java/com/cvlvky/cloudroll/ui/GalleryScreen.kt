package com.cvlvky.cloudroll.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.AlbumRow
import com.cvlvky.cloudroll.gallery.ChatCounts
import com.cvlvky.cloudroll.gallery.GType
import com.cvlvky.cloudroll.gallery.GalleryDb
import com.cvlvky.cloudroll.gallery.GalleryQuery
import com.cvlvky.cloudroll.gallery.GridLayout
import com.cvlvky.cloudroll.gallery.Group
import com.cvlvky.cloudroll.gallery.IndexSync
import com.cvlvky.cloudroll.gallery.RowSet
import com.cvlvky.cloudroll.gallery.Sort
import com.cvlvky.cloudroll.gallery.TileCache
import com.cvlvky.cloudroll.tg.MediaFilter
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.transfer.SaveEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One index view ready to draw: its rows and where each sits in the grid. */
@Immutable
data class GridContent(val rows: RowSet, val layout: GridLayout, val group: Group?, val full: Boolean)

/** Recent views, so switching tabs or coming back shows the grid at once. Emptied with the index. */
private object RowCache {
    private var epoch = -1
    private val map = object : LinkedHashMap<GalleryQuery, GridContent>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<GalleryQuery, GridContent>?) = size > 6
    }

    @Synchronized
    fun get(q: GalleryQuery): GridContent? {
        if (epoch != IndexSync.epoch) {
            map.clear()
            epoch = IndexSync.epoch
        }
        return map[q]
    }

    @Synchronized
    fun put(q: GalleryQuery, c: GridContent) {
        if (epoch != IndexSync.epoch) {
            map.clear()
            epoch = IndexSync.epoch
        }
        map[q] = c
    }
}

private fun gridOf(rows: RowSet, group: Group?, full: Boolean) =
    GridContent(rows, GridLayout.build(rows, group, ZoneId.systemDefault(), LocalDate.now()), group, full)

private fun GridLayout.rowNear(entry: Int): Int {
    if (size == 0) return 0
    val e = entry.coerceIn(0, size - 1)
    return if (isHeader(e)) headerAt(e).firstRow else rowAt(e)
}

@Composable
fun rememberGalleryOptions(): GalleryOptions {
    val sort by Prefs.gallerySort.flow.collectAsState()
    val group by Prefs.galleryGroup.flow.collectAsState()
    val originals by Prefs.galleryOriginals.flow.collectAsState()
    val badges by Prefs.chatBadges.flow.collectAsState()
    val columns by Prefs.gridColumns.flow.collectAsState()
    val once by Prefs.showOnce.flow.collectAsState()
    return GalleryOptions(
        Sort.entries.getOrElse(sort) { Sort.NEWEST },
        Group.entries.getOrElse(group) { Group.DAY },
        originals,
        badges,
        columns.coerceIn(2, 7),
        once,
    )
}

fun saveGalleryOptions(o: GalleryOptions) {
    Prefs.gallerySort.value = o.sort.ordinal
    Prefs.galleryGroup.value = o.group.ordinal
    Prefs.galleryOriginals.value = o.originals
    Prefs.chatBadges.value = o.chatBadges
    Prefs.gridColumns.value = o.columns
    Prefs.showOnce.value = o.once
}

/** Two fingers pinch the grid bigger or smaller; one finger still scrolls. */
fun Modifier.pinchToResize(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var zoom = 1f
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                zoom *= event.calculateZoom()
                if (zoom > 1.3f) {
                    Prefs.gridColumns.value = (Prefs.gridColumns.value - 1).coerceAtLeast(2)
                    zoom = 1f
                } else if (zoom < 0.77f) {
                    Prefs.gridColumns.value = (Prefs.gridColumns.value + 1).coerceAtMost(7)
                    zoom = 1f
                }
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

private fun pairsOf(keys: Collection<String>): List<Pair<Long, Long>> = keys.mapNotNull { k ->
    val c = k.substringBefore(':').toLongOrNull()
    val m = k.substringAfter(':').toLongOrNull()
    if (c == null || m == null) null else c to m
}

@OptIn(FlowPreview::class)
@Composable
private fun debouncedVersion(): Long {
    val flow = remember { IndexSync.version.debounce(700) }
    val v by flow.collectAsState(IndexSync.version.value)
    return v
}

/**
 * A grid of index rows: shown at once from the phone's index, filled in with Telegram's thumbnails
 * as they arrive, with date headers, a fast scroller, pinch to resize and selection.
 */
@Composable
fun IndexGallery(
    query: GalleryQuery,
    opts: GalleryOptions,
    selection: SnapshotStateList<String>,
    onRows: (RowSet) -> Unit,
    lead: (@Composable () -> Unit)?,
    empty: @Composable () -> Unit,
    footerExtra: (@Composable () -> Unit)? = null,
    state: LazyGridState = rememberLazyGridState(),
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val group = if (opts.sort.byDate) opts.group else null
    val version = debouncedVersion()
    var content by remember(query, group) { mutableStateOf(RowCache.get(query)?.takeIf { it.group == group }) }
    LaunchedEffect(query, group, version) {
        // Only the signed-in account's index is shown. A database error (storage full) keeps what is
        // shown instead of closing the app. A load that straddles a clear of the index is not cached.
        val epoch = IndexSync.epoch
        fun load(limit: Int) = if (IndexSync.usable()) GalleryDb.load(query, limit) else RowSet.EMPTY
        if (content == null) content = withContext(Dispatchers.IO) { runCatching { gridOf(load(240), group, false) }.getOrNull() }
        val full = withContext(Dispatchers.IO) { runCatching { gridOf(load(0), group, true) }.getOrNull() } ?: return@LaunchedEffect
        if (IndexSync.epoch == epoch) RowCache.put(query, full)
        content = full
    }
    val c = content
    if (c == null) {
        Loading()
        return
    }
    LaunchedEffect(c.rows) { onRows(c.rows) }
    val leadCount = if (lead != null) 1 else 0
    LaunchedEffect(c, state) {
        snapshotFlow {
            val info = state.layoutInfo.visibleItemsInfo
            (info.firstOrNull()?.index ?: 0) to (info.lastOrNull()?.index ?: 0)
        }.distinctUntilChanged().collectLatest { (a, b) ->
            val r0 = c.layout.rowNear(a - leadCount)
            val r1 = c.layout.rowNear(b - leadCount)
            TileCache.ensure(c.rows, r0 - 30, r1 + 90)
            TileCache.prefetch(c.rows, r1 + 1, r1 + 60)
        }
    }
    val starred by Prefs.starred.flow.collectAsState()
    val chats by Tg.chats.collectAsState()
    val selectedSet by remember { derivedStateOf { selection.toHashSet() } }
    val status by IndexSync.status.collectAsState()
    var autoLoads by remember(query) { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().pinchToResize()) {
        IndexGridContent(
            rows = c.rows,
            layout = c.layout,
            columns = opts.columns,
            state = state,
            selection = selectedSet,
            starred = starred,
            showChat = opts.chatBadges && query.chats?.size != 1,
            mediaFor = { TileCache[it] },
            chatTitle = { Tg.chatTitle(it) },
            chatInfo = { chats[it] },
            onOpen = { i ->
                scope.launch {
                    val rows = c.rows
                    val from = (i - 150).coerceAtLeast(0)
                    val to = (i + 151).coerceAtMost(rows.size)
                    val list = TileCache.resolve((from until to).map { rows.chatIds[it] to rows.msgIds[it] })
                    val key = rows.key(i)
                    val start = list.indexOfFirst { it.key == key }
                    if (start < 0) toast(ctx, "This one is no longer in Telegram") else openViewer(list, start)
                }
            },
            onToggle = { i ->
                val key = c.rows.key(i)
                if (key in selectedSet) selection.remove(key) else selection.add(key)
            },
            onHeader = { h ->
                val keys = headerKeys(c.rows, h)
                if (keys.all { it in selectedSet }) selection.removeAll(keys.toSet()) else selection.addAll(keys.filter { it !in selectedSet })
            },
            lead = lead,
            footer = {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        c.rows.size == 0 && !c.full -> Loading()
                        c.rows.size == 0 && (status.complete || query.chats != null || query.search.isNotBlank()) -> empty()
                        c.rows.size == 0 -> {
                            Box(Modifier.padding(top = 48.dp)) { CircularProgressIndicator() }
                            Text(
                                "Finding your photos and videos…",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    footerExtra?.invoke()
                    if (!status.complete && query.chats == null) {
                        // Reaching the end of what is indexed asks Telegram for older pages, a few times
                        // per visit; a sparse view (few videos) would otherwise walk the whole history.
                        LaunchedEffect(c.rows.size) {
                            if (autoLoads < 4) {
                                autoLoads++
                                IndexSync.requestOlder()
                            }
                        }
                        if (!status.running) TextButton(onClick = { IndexSync.requestOlder(6) }) { Text("Load older photos") }
                    }
                    IndexStatusLine(status)
                }
            },
        )
    }
}

/** Bulk actions stay quick and light: select all takes at most this many. */
private const val MAX_SELECT = 5_000

/** The bar shown while index items are selected: select all, star, save, share. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IndexSelectionBar(rows: RowSet, selection: SnapshotStateList<String>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val starred by Prefs.starred.flow.collectAsState()
    val allStarred = selection.isNotEmpty() && selection.all { it in starred }
    var sending by remember { mutableStateOf<List<String>?>(null) }
    sending?.let { keys ->
        SendSheet(keys.size, load = { TileCache.resolve(pairsOf(keys)) }, onDismiss = {
            sending = null
            selection.clear()
        })
    }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        navigationIcon = { IconButton(onClick = { selection.clear() }) { Icon(Icons.Filled.Close, "Clear selection") } },
        title = { Text("${"%,d".format(selection.size)} selected") },
        actions = {
            IconButton(onClick = {
                selection.clear()
                selection.addAll((0 until minOf(rows.size, MAX_SELECT)).map { rows.key(it) })
                if (rows.size > MAX_SELECT) toast(ctx, "Selected the first ${"%,d".format(MAX_SELECT)}")
            }) { Icon(Icons.Filled.SelectAll, "Select all") }
            IconButton(onClick = { Prefs.setStarred(selection.toList(), !allStarred) }) {
                Icon(if (allStarred) Icons.Filled.Star else Icons.Filled.StarBorder, if (allStarred) "Unstar" else "Star")
            }
            IconButton(onClick = {
                val keys = selection.toList()
                selection.clear()
                scope.launch {
                    val chosen = TileCache.resolve(pairsOf(keys))
                    val ok = chosen.filter { it.canSave }
                    ok.groupBy { it.chatId }.forEach { (chatId, list) -> SaveEngine.enqueue(ctx, list, Tg.chatTitle(chatId)) }
                    toast(ctx, if (ok.size == chosen.size) "Saving ${ok.size} to your phone" else "Saving ${ok.size}; ${chosen.size - ok.size} can't be saved")
                }
            }) { Icon(Icons.Filled.Download, "Save to phone") }
            IconButton(onClick = { sending = selection.toList() }) { Icon(Icons.AutoMirrored.Filled.Send, "Send to a chat") }
            IconButton(onClick = {
                val keys = selection.toList()
                selection.clear()
                scope.launch {
                    val list = TileCache.resolve(pairsOf(keys.take(100))).filter { it.canSave }
                    if (list.isEmpty()) {
                        toast(ctx, "These chats don't allow sharing")
                        return@launch
                    }
                    toast(ctx, if (keys.size > 100) "Sharing the first 100…" else "Getting ${list.size} files…")
                    val paths = list.mapNotNull { m -> Tg.localPath(m.file, 16)?.let { it to m.mime } }
                    shareMany(ctx, paths)
                }
            }) { Icon(Icons.Filled.Share, "Share") }
        },
    )
}

/** Chats with photos or videos, newest first; reloads as the index changes. */
@Composable
fun rememberAlbums(hidden: Set<Long>): List<AlbumRow> {
    val version = debouncedVersion()
    val albums by produceState(emptyList<AlbumRow>(), version, hidden) {
        value = withContext(Dispatchers.IO) {
            if (!IndexSync.usable()) emptyList() else runCatching { GalleryDb.albums(hidden) }.getOrDefault(value)
        }
    }
    return albums
}

/** Every photo and video from your chats, from the index on the phone: Photos, Videos, Albums, Starred. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen() {
    val ctx = LocalContext.current
    var tabName by rememberSaveable { mutableStateOf(GalleryTab.PHOTOS.name) }
    val tab = GalleryTab.valueOf(tabName)
    var searching by rememberSaveable { mutableStateOf(false) }
    var queryInput by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var chatFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var showOptions by remember { mutableStateOf(false) }
    var showChooser by remember { mutableStateOf(false) }
    val opts = rememberGalleryOptions()
    val chosenRaw by Prefs.galleryChats.flow.collectAsState()
    val hiddenRaw by Prefs.hiddenChats.flow.collectAsState()
    val starred by Prefs.starred.flow.collectAsState()
    val chosen = remember(chosenRaw) { chosenRaw.mapNotNull { it.toLongOrNull() }.toSet() }
    val hidden = remember(hiddenRaw) { hiddenRaw.mapNotNull { it.toLongOrNull() }.toSet() }
    val chats by Tg.chats.collectAsState()
    val status by IndexSync.status.collectAsState()
    val selection = remember { mutableStateListOf<String>() }
    var rowsShown by remember { mutableStateOf(RowSet.EMPTY) }
    val albums = rememberAlbums(hidden)
    val counts by ChatCounts.counts.collectAsState()
    LaunchedEffect(Unit) {
        IndexSync.start()
        Tg.loadArchivedChats()
        // People looks for faces while the app is open (when it is on), and photo search reads photos.
        com.cvlvky.cloudroll.faces.FaceScan.start()
        com.cvlvky.cloudroll.photos.PhotoText.start()
    }
    // "Show each photo once" needs file ids for photos indexed before it existed.
    LaunchedEffect(opts.once) { if (opts.once) com.cvlvky.cloudroll.gallery.UidFill.start() else com.cvlvky.cloudroll.gallery.UidFill.stop() }
    val photoSearchOn by Prefs.photoSearch.flow.collectAsState()
    // Ticked chats are indexed in full, so the gallery shows all of their photos and videos.
    LaunchedEffect(chosen) { if (chosen.isNotEmpty()) IndexSync.completeChats(chosen) }

    BackHandler(enabled = selection.isNotEmpty() || searching || chatFilter != null) {
        when {
            selection.isNotEmpty() -> selection.clear()
            searching -> {
                searching = false
                queryInput = ""
                query = ""
            }
            else -> chatFilter = null
        }
    }

    val starredFeedNow = remember(starred) { starredFeed(starred) }
    // The title bar slides away while scrolling down and comes back on the way up.
    val bar = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Column(Modifier.fillMaxSize().nestedScroll(bar.nestedScrollConnection)) {
        when {
            selection.isNotEmpty() && tab == GalleryTab.STARRED -> SelectionBar(starredFeedNow, selection)
            selection.isNotEmpty() -> IndexSelectionBar(rowsShown, selection)
            else -> TopAppBar(
                scrollBehavior = bar,
                title = {
                    if (searching) {
                        OutlinedTextField(
                            value = queryInput,
                            onValueChange = { queryInput = it },
                            placeholder = { Text(if (photoSearchOn) "Words in photos, names, chats" else "Names, captions or chats") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("Gallery")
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
                            if (tab == GalleryTab.ALBUMS || tab == GalleryTab.STARRED || tab == GalleryTab.PEOPLE) tabName = GalleryTab.PHOTOS.name
                        }) { Icon(Icons.Filled.Search, "Search") }
                        if (tab == GalleryTab.PHOTOS || tab == GalleryTab.VIDEOS) {
                            IconButton(onClick = { showOptions = true }) { Icon(Icons.Filled.Tune, "Sort and view") }
                        }
                        SettingsAction()
                    }
                },
            )
        }
        GalleryTabs(tab) {
            tabName = it.name
            selection.clear()
        }
        when (tab) {
            GalleryTab.PHOTOS, GalleryTab.VIDEOS -> {
                val photos = tab == GalleryTab.PHOTOS
                val types = when {
                    photos && opts.originals -> GType.PHOTOS.toList()
                    photos -> listOf(GType.PHOTO)
                    opts.originals -> GType.VIDEOS.toList()
                    else -> listOf(GType.VIDEO)
                }
                val chips = remember(albums, chats, chosen, photos) {
                    albums.asSequence()
                        .filter { if (photos) it.photos > 0 else it.videos > 0 }
                        .filter { chosen.isEmpty() || it.chatId in chosen }
                        .take(16)
                        .map { ChatChipData(it.chatId, Tg.chatTitle(it.chatId), chats[it.chatId]) }
                        .toList()
                }
                if (!searching || query.isBlank()) {
                    ChatStrip(chips, chatFilter, chosen.size, onSelect = { chatFilter = it }, onChoose = { showChooser = true })
                }
                val searchChats = remember(query, chats) {
                    val q = query.trim().lowercase()
                    if (q.length < 2) emptySet() else chats.values.filter { Tg.chatTitle(it.id).lowercase().contains(q) }.map { it.id }.toSet()
                }
                val sort = if (photos) opts.sort.forPhotos() else opts.sort
                // Search inside photos: the words and things read in them count as found too.
                val textKeys by produceState(emptySet<String>(), query, photoSearchOn, photos) {
                    value = if (photos && photoSearchOn && query.trim().length >= 2) {
                        withContext(Dispatchers.IO) { com.cvlvky.cloudroll.photos.PhotoText.search(query) }
                    } else {
                        emptySet()
                    }
                }
                val q = GalleryQuery(
                    types = types,
                    chats = chatFilter?.let { setOf(it) } ?: chosen.ifEmpty { null },
                    hidden = hidden,
                    search = query,
                    searchChats = searchChats,
                    sort = sort,
                    searchKeys = textKeys,
                    once = opts.once,
                )
                val today = remember { LocalDate.now() }
                val showOnThisDay = photos && chatFilter == null && query.isBlank() && sort == Sort.NEWEST
                val onThisDay by produceState(RowSet.EMPTY, showOnThisDay, hidden, debouncedVersion()) {
                    value = if (!showOnThisDay) {
                        RowSet.EMPTY
                    } else {
                        withContext(Dispatchers.IO) {
                            val before = today.minusDays(300).atStartOfDay(ZoneId.systemDefault()).toEpochSecond().toInt()
                            if (!IndexSync.usable()) {
                                RowSet.EMPTY
                            } else {
                                runCatching { GalleryDb.onThisDay(today.format(DateTimeFormatter.ofPattern("MM-dd")), before, hidden) }.getOrDefault(RowSet.EMPTY)
                            }
                        }
                    }
                }
                LaunchedEffect(onThisDay) { TileCache.ensure(onThisDay, 0, onThisDay.size) }
                val sortNote = !sort.byDate || sort == Sort.OLDEST
                val lead: (@Composable () -> Unit)? = if (onThisDay.size > 0 || (sortNote && !status.complete) || query.isNotBlank()) {
                    {
                        Column {
                            if (query.isNotBlank()) {
                                GalleryNote("Results from your index. Telegram can also search older messages.", "Search Telegram") {
                                    Nav.go(Screen.MediaSearch(query))
                                }
                            }
                            if (sortNote && !status.complete) {
                                GalleryNote(
                                    "This order covers the ${"%,d".format(status.photos + status.videos)} items indexed so far.",
                                    if (Prefs.indexEverything.value) null else "Index everything",
                                ) {
                                    Prefs.indexEverything.value = true
                                    IndexSync.nudge()
                                }
                            }
                            if (onThisDay.size > 0) {
                                OnThisDayRow(onThisDay, today, { TileCache[it] }) { i ->
                                    val list = (0 until onThisDay.size).mapNotNull { TileCache[onThisDay.key(it)] }
                                    val at = list.indexOfFirst { it.key == onThisDay.key(i) }
                                    if (at >= 0) openViewer(list, at)
                                }
                            }
                        }
                    }
                } else {
                    null
                }
                IndexGallery(
                    query = q,
                    opts = opts.copy(sort = sort),
                    selection = selection,
                    onRows = { rowsShown = it },
                    lead = lead,
                    empty = {
                        when {
                            query.isNotBlank() -> EmptyState(
                                Icons.Filled.Search,
                                "Nothing found",
                                "No ${if (photos) "photos" else "videos"} with these words in the index.",
                                action = "Search Telegram",
                            ) { Nav.go(Screen.MediaSearch(query)) }
                            chatFilter != null || chosen.isNotEmpty() -> EmptyState(
                                Icons.Filled.PhotoLibrary,
                                "Nothing here",
                                "These chats have no ${if (photos) "photos" else "videos"} yet.",
                            )
                            else -> EmptyState(
                                Icons.Filled.PhotoLibrary,
                                "Nothing here yet",
                                "${if (photos) "Photos" else "Videos"} from your chats and channels show up here, newest first.",
                            )
                        }
                    },
                    state = rememberSaveable(q.types, q.chats, q.search, q.sort, saver = LazyGridState.Saver) { LazyGridState() },
                )
            }
            GalleryTab.ALBUMS -> {
                val albumSort by Prefs.albumSort.flow.collectAsState()
                val data = remember(albums, chats, albumSort, counts, hidden) {
                    sortAlbums(allAlbums(albums, Tg.listedChats(), counts, hidden, Tg::chatTitle) { chats[it] }, albumSort)
                }
                // Every chat becomes an album: Telegram is asked how many photos and videos each one has.
                LaunchedEffect(chats.size) {
                    delay(600)
                    ChatCounts.want(Tg.listedChats().sortedByDescending { maxOf(it.order, it.archiveOrder) }.map { it.id })
                }
                val state = rememberLazyGridState()
                LaunchedEffect(data, state) {
                    snapshotFlow { (state.firstVisibleItemIndex) to (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) }
                        .distinctUntilChanged()
                        .collectLatest { (a, b) ->
                            val from = (a - 10).coerceAtLeast(0)
                            val to = (b + 24).coerceAtMost(data.size)
                            if (from < to) TileCache.ensureKeys(data.subList(from, to).filter { it.coverMsg != 0L }.map { it.coverChat to it.coverMsg })
                        }
                }
                if (data.isEmpty()) {
                    Column(Modifier.fillMaxSize()) {
                        EmptyState(Icons.Filled.PhotoLibrary, "No albums yet", "Every chat with photos or videos becomes an album here.")
                        IndexStatusLine(status)
                    }
                } else {
                    AlbumsContent(
                        albums = data,
                        sort = albumSort,
                        onSort = { Prefs.albumSort.value = it },
                        coverFor = { TileCache[it.coverKey] },
                        onOpen = { Nav.go(Screen.Album(it.chatId)) },
                        state = state,
                        footer = { IndexStatusLine(status) },
                    )
                }
            }
            GalleryTab.PEOPLE -> PeopleTab()
            GalleryTab.STARRED -> MediaGrid(
                feed = starredFeedNow,
                selection = selection,
                empty = { EmptyState(Icons.Filled.StarBorder, "No starred photos", "Tap the star on a photo or video to keep it here.") },
            )
        }
    }

    if (showOptions) {
        ModalBottomSheet(onDismissRequest = { showOptions = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            GalleryOptionsContent(opts, videos = tab == GalleryTab.VIDEOS) { saveGalleryOptions(it) }
        }
    }
    if (showChooser) {
        val picks = remember(albums, chats, counts, hidden) {
            chooserPicks(Tg.listedChats(), Tg.me.value?.id, albums, counts, hidden, Tg::chatTitle) { chats[it] }
        }
        ModalBottomSheet(onDismissRequest = { showChooser = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            ChatChooserContent(
                chats = picks,
                chosen = chosen,
                onToggle = { id ->
                    val now = Prefs.galleryChats.value.toMutableSet()
                    if (now.remove(id.toString())) IndexSync.unchoose(id) else now.add(id.toString())
                    Prefs.galleryChats.value = now
                    chatFilter = null
                },
                onVisible = { ids -> ChatCounts.want(ids, first = true) },
                onShowAll = {
                    Prefs.galleryChats.value = emptySet()
                    chatFilter = null
                },
                onDone = { showChooser = false },
            )
        }
    }
}

/** One chat as an album: all its photos and videos from the index, completed in the background while open. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumScreen(chatId: Long) {
    var kind by rememberSaveable { mutableIntStateOf(0) }
    var showOptions by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(true) }
    val opts = rememberGalleryOptions()
    val chats by Tg.chats.collectAsState()
    val selection = remember { mutableStateListOf<String>() }
    var rowsShown by remember { mutableStateOf(RowSet.EMPTY) }
    val version = debouncedVersion()
    val album by produceState<AlbumRow?>(null, version) {
        value = withContext(Dispatchers.IO) { runCatching { GalleryDb.albums(emptySet(), only = setOf(chatId)).firstOrNull() }.getOrNull() }
    }
    LaunchedEffect(chatId) {
        finding = true
        try {
            if (IndexSync.usable()) IndexSync.completeChat(chatId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Storage full or a database error: the album shows what is already indexed.
        } finally {
            finding = false
        }
    }
    BackHandler(enabled = selection.isNotEmpty()) { selection.clear() }
    val title = Tg.chatTitle(chatId)
    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) {
            IndexSelectionBar(rowsShown, selection)
        } else {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MiniAvatar(title, chats[chatId], 34.dp)
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            album?.let { a ->
                                Text(
                                    com.cvlvky.cloudroll.gallery.GalleryWords.albumCounts(a.photos, a.videos),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showOptions = true }) { Icon(Icons.Filled.Tune, "Sort and view") }
                    IconButton(onClick = { Nav.go(Screen.ChatMedia(chatId)) }) { Icon(Icons.Filled.Chat, "Everything in this chat") }
                },
            )
        }
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Photos", "Videos").forEachIndexed { i, label ->
                FilterChip(selected = kind == i, onClick = {
                    kind = i
                    selection.clear()
                }, label = { Text(label) })
            }
        }
        if (finding) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val types = when (kind) {
            1 -> if (opts.originals) GType.PHOTOS.toList() else listOf(GType.PHOTO)
            2 -> if (opts.originals) GType.VIDEOS.toList() else listOf(GType.VIDEO)
            else -> if (opts.originals) GType.ALL.toList() else listOf(GType.PHOTO, GType.VIDEO)
        }
        val q = GalleryQuery(types = types, chats = setOf(chatId), sort = if (kind != 2) opts.sort.forPhotos() else opts.sort)
        IndexGallery(
            query = q,
            opts = opts.copy(sort = q.sort),
            selection = selection,
            onRows = { rowsShown = it },
            lead = null,
            empty = {
                if (finding) {
                    Text("Looking through this chat…", modifier = Modifier.padding(24.dp))
                } else {
                    EmptyState(Icons.Filled.PhotoLibrary, "Nothing here", "This chat has no photos or videos.")
                }
            },
        )
    }
    if (showOptions) {
        ModalBottomSheet(onDismissRequest = { showOptions = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            GalleryOptionsContent(opts, videos = kind == 2) { saveGalleryOptions(it) }
        }
    }
}

/** Telegram's own search over photos and videos, for what the index has not reached yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaSearchScreen(query: String) {
    val feed = remember(query) { Feeds.all(MediaFilter.ALL, query) }
    val selection = remember { mutableStateListOf<String>() }
    BackHandler(enabled = selection.isNotEmpty()) { selection.clear() }
    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) {
            SelectionBar(feed, selection)
        } else {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text("“$query” in Telegram", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
        MediaGrid(
            feed = feed,
            selection = selection,
            empty = { EmptyState(Icons.Filled.Search, "Nothing found", "Telegram found no photos or videos with these words.") },
        )
    }
}

/** Opens a list of Telegram items in the viewer once their messages are loaded. */
suspend fun openViewerFor(pairs: List<Pair<Long, Long>>, key: String) {
    val list: List<TgMedia> = TileCache.resolve(pairs)
    val at = list.indexOfFirst { it.key == key }
    if (at >= 0) openViewer(list, at)
}
