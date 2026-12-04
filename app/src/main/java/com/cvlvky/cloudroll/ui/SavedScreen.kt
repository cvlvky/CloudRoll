package com.cvlvky.cloudroll.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.TileCache
import com.cvlvky.cloudroll.player.Music
import com.cvlvky.cloudroll.saved.Category
import com.cvlvky.cloudroll.saved.Folder
import com.cvlvky.cloudroll.saved.Folders
import com.cvlvky.cloudroll.saved.SavedData
import com.cvlvky.cloudroll.saved.SavedDb
import com.cvlvky.cloudroll.saved.SavedItem
import com.cvlvky.cloudroll.saved.SavedOrder
import com.cvlvky.cloudroll.saved.SavedPlace
import com.cvlvky.cloudroll.saved.SavedSort
import com.cvlvky.cloudroll.saved.SavedSync
import com.cvlvky.cloudroll.saved.SavedViews
import com.cvlvky.cloudroll.saved.SavedWords
import com.cvlvky.cloudroll.saved.UploadEngine
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.transfer.SaveEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

private const val MAX_SELECT = 2_000

/** Everything read for the Saved tab, with its first page worked out off the main thread. */
private class SavedLoaded(val data: SavedData, val home: SavedHome)

/** What the Saved tab read last, so coming back from the viewer shows it at once. */
private object SavedCache {
    @Volatile
    var data: SavedLoaded? = null

    @Volatile
    var version = -2L

    @Volatile
    var owner = 0L
}

/**
 * The Saved tab: Saved Messages as a drive. Files are sorted by kind, where they were forwarded
 * from and #tags, and you can put them in your own folders, move them to a trash, find copies,
 * upload from the phone and download several at once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var placeRaw by rememberSaveable { mutableStateOf("") }
    val place = SavedPlace.decode(placeRaw)
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var kindFilter by rememberSaveable { mutableIntStateOf(-1) }
    val selection = remember { mutableStateListOf<Long>() }
    val sortIndex by Prefs.savedSort.flow.collectAsState()
    val grid by Prefs.savedGrid.flow.collectAsState()
    val status by SavedSync.status.collectAsState()
    val me by Tg.me.collectAsState()
    val savedChat = me?.id ?: 0L
    var version by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) {
        SavedSync.refresh()
        // Reload at most a few times a second while Saved Messages is being read.
        SavedSync.version.collectLatest {
            if (version >= 0) delay(350)
            version = it
        }
    }
    val data by produceState(SavedCache.data.takeIf { SavedCache.owner == savedChat }, version, savedChat) {
        if (version < 0) return@produceState
        val cached = SavedCache.data
        if (cached != null && SavedCache.version == version && SavedCache.owner == savedChat) {
            value = cached
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val read = if (!SavedSync.usable()) {
                SavedData()
            } else {
                runCatching { SavedData(SavedDb.items(), SavedDb.placements(), SavedDb.folders(), SavedDb.tags()) }.getOrNull() ?: value?.data ?: SavedData()
            }
            SavedLoaded(read, savedHomeOf(read))
        }.also {
            SavedCache.data = it
            SavedCache.version = version
            SavedCache.owner = savedChat
        }
    }
    val d = data?.data ?: SavedData()
    val folderNames = remember(d) { d.folders.associate { it.id to it.name } }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }

    var showNewFolder by remember { mutableStateOf(false) }
    var moveAfterCreate by remember { mutableStateOf<List<Long>>(emptyList()) }
    var folderMenu by remember { mutableStateOf<Folder?>(null) }
    var renaming by remember { mutableStateOf<Folder?>(null) }
    var deletingFolder by remember { mutableStateOf<Folder?>(null) }
    var moving by remember { mutableStateOf<List<Long>?>(null) }
    var deletingForever by remember { mutableStateOf<List<Long>?>(null) }
    var menu by remember { mutableStateOf(false) }

    val folderHere = place?.takeIf { it.kind == SavedPlace.Kind.FOLDER }?.id
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            UploadEngine.enqueue(ctx, uris, folderHere)
            toast(ctx, "Uploading ${SavedWords.count(uris.size, "file", "files")} to Saved Messages")
        }
    }

    BackHandler(enabled = selection.isNotEmpty() || searching || place != null) {
        when {
            selection.isNotEmpty() -> selection.clear()
            searching -> {
                searching = false
                query = ""
            }
            else -> {
                placeRaw = ""
                kindFilter = -1
            }
        }
    }

    fun open(p: SavedPlace) {
        selection.clear()
        kindFilter = -1
        placeRaw = p.encode()
    }

    val inTrash = place?.kind == SavedPlace.Kind.TRASH
    val dupes = place?.kind == SavedPlace.Kind.DUPLICATES
    val listing = searching && query.isNotBlank() || place != null
    val placeItems = remember(d, place, query, searching) {
        when {
            // Search looks only inside the place that is open (all files from the first page).
            searching && query.isNotBlank() -> SavedOrder.search(SavedViews.of(d, place ?: SavedPlace(SavedPlace.Kind.ALL)), query)
            place != null -> SavedViews.of(d, place)
            else -> emptyList()
        }
    }
    val kinds = remember(placeItems) { placeItems.map { it.category }.distinct().sortedBy { it.ordinal } }
    val shown = remember(placeItems, kindFilter, sortIndex, dupes) {
        val f = if (kindFilter >= 0) placeItems.filter { it.category.ordinal == kindFilter } else placeItems
        if (dupes) f else SavedOrder.sort(f, SavedSort.entries.getOrElse(sortIndex) { SavedSort.NEWEST })
    }
    val groups = remember(shown, dupes) {
        if (!dupes) {
            null
        } else {
            val ids = shown.mapTo(HashSet()) { it.msgId }
            SavedOrder.duplicates(shown).filter { g -> g.all { it.msgId in ids } }
        }
    }

    // Pictures of the rows on screen (and a few more) come from Telegram, a page at a time.
    // Each place keeps its own scroll position.
    val scrollKey = placeRaw + if (searching) "|search" else ""
    val listState = rememberSaveable(scrollKey, saver = LazyListState.Saver) { LazyListState() }
    val gridState = rememberSaveable(scrollKey, saver = LazyGridState.Saver) { LazyGridState() }
    LaunchedEffect(shown, grid, savedChat, listState, gridState) {
        if (savedChat == 0L) return@LaunchedEffect
        snapshotFlow {
            val keys = if (grid && groups == null) gridState.layoutInfo.visibleItemsInfo.map { it.key } else listState.layoutInfo.visibleItemsInfo.map { it.key }
            keys.mapNotNull { k ->
                when (k) {
                    is Long -> k
                    is String -> k.removePrefix("d").toLongOrNull()
                    else -> null
                }
            }
        }.distinctUntilChanged().collectLatest { ids ->
            if (ids.isEmpty()) return@collectLatest
            val at = shown.indexOfFirst { it.msgId == ids.first() }.coerceAtLeast(0)
            val window = shown.subList(at, minOf(shown.size, at + ids.size + 12)).filter { it.kind != "link" }
            TileCache.ensureKeys(window.map { savedChat to it.msgId })
        }
    }

    fun pictureOf(i: SavedItem) = if (i.kind == "link") null else TileCache["$savedChat:${i.msgId}"]

    fun openItem(item: SavedItem) {
        if (item.kind == "link") {
            openUrl(ctx, SavedViews.openable(item.url))
            return
        }
        scope.launch {
            val m = TileCache.resolve(listOf(savedChat to item.msgId)).firstOrNull()
            if (m == null) {
                toast(ctx, "Couldn't open it. It may have been deleted.")
                return@launch
            }
            when {
                m.isImage || m.isVideo -> {
                    val viewable = shown.filter { it.category == Category.PHOTOS || it.category == Category.VIDEOS }
                    val at = viewable.indexOfFirst { it.msgId == item.msgId }.coerceAtLeast(0)
                    val window = viewable.subList((at - 150).coerceAtLeast(0), minOf(viewable.size, at + 150))
                    openViewerFor(window.map { savedChat to it.msgId }, m.key)
                }
                m.isAudio -> {
                    val songs = shown.filter { it.category == Category.MUSIC || it.category == Category.VOICE }
                    val at = songs.indexOfFirst { it.msgId == item.msgId }.coerceAtLeast(0)
                    val window = songs.subList((at - 100).coerceAtLeast(0), minOf(songs.size, at + 100))
                    val list = TileCache.resolve(window.map { savedChat to it.msgId }).filter { it.isAudio }
                    val i = list.indexOfFirst { it.key == m.key }
                    if (i >= 0) Music.play(ctx, list, i) else Music.play(ctx, listOf(m), 0)
                }
                !m.canSave -> toast(ctx, "This file can't be opened outside Telegram")
                else -> {
                    toast(ctx, "Downloading ${m.displayName}…")
                    val p = Tg.localPath(m.file, 16)
                    if (p != null) openFile(ctx, p, m.mime) else toast(ctx, "Download failed")
                }
            }
        }
    }

    fun toggle(item: SavedItem) {
        if (!selection.remove(item.msgId)) {
            if (selection.size >= MAX_SELECT) toast(ctx, "You can pick up to $MAX_SELECT at a time") else selection.add(item.msgId)
        }
    }

    fun trashWithUndo(ids: List<Long>) {
        if (ids.isEmpty()) return
        scope.launch {
            withContext(Dispatchers.IO) { SavedSync.trash(ids) }
            val r = snackbar.showSnackbar(
                "${SavedWords.count(ids.size, "file", "files")} moved to Trash",
                actionLabel = "Undo",
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (r == SnackbarResult.ActionPerformed) withContext(Dispatchers.IO) { SavedSync.restore(ids) }
        }
    }

    val bar = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().nestedScroll(bar.nestedScrollConnection)) {
            when {
                selection.isNotEmpty() -> TopAppBar(
                    navigationIcon = { IconButton(onClick = { selection.clear() }) { Icon(Icons.Filled.Close, "Clear selection") } },
                    title = { Text("${selection.size} selected") },
                    actions = {
                        IconButton(onClick = {
                            val all = shown.take(MAX_SELECT).map { it.msgId }
                            selection.clear()
                            selection.addAll(all)
                        }) { Icon(Icons.Filled.SelectAll, "Select all") }
                        if (inTrash) {
                            IconButton(onClick = {
                                val ids = selection.toList()
                                selection.clear()
                                scope.launch(Dispatchers.IO) { SavedSync.restore(ids) }
                            }) { Icon(Icons.Filled.RestoreFromTrash, "Restore") }
                            IconButton(onClick = { deletingForever = selection.toList() }) { Icon(Icons.Filled.DeleteForever, "Delete forever") }
                        } else {
                            IconButton(onClick = { moving = selection.toList() }) { Icon(Icons.Filled.FolderOpen, "Move to folder") }
                            IconButton(onClick = {
                                val ids = selection.toList()
                                selection.clear()
                                scope.launch {
                                    val list = TileCache.resolve(ids.take(500).map { savedChat to it })
                                    val ok = list.filter { it.canSave }
                                    if (ok.isNotEmpty()) SaveEngine.enqueue(ctx, ok, "Saved Messages")
                                    toast(ctx, if (ok.isEmpty()) "Nothing here can be saved" else "Saving ${ok.size} to your phone")
                                }
                            }) { Icon(Icons.Filled.Download, "Save to phone") }
                            IconButton(onClick = {
                                val ids = selection.toList()
                                selection.clear()
                                scope.launch {
                                    val list = TileCache.resolve(ids.take(50).map { savedChat to it }).filter { it.canSave }
                                    if (list.isEmpty()) {
                                        toast(ctx, "Nothing here can be shared")
                                        return@launch
                                    }
                                    toast(ctx, if (ids.size > 50) "Sharing the first 50…" else "Getting ${list.size} files…")
                                    shareMany(ctx, list.mapNotNull { m -> Tg.localPath(m.file, 16)?.let { it to m.mime } })
                                }
                            }) { Icon(Icons.Filled.Share, "Share") }
                            IconButton(onClick = {
                                val ids = selection.toList()
                                selection.clear()
                                trashWithUndo(ids)
                            }) { Icon(Icons.Filled.Delete, "Move to Trash") }
                        }
                    },
                )
                searching -> TopAppBar(
                    scrollBehavior = bar,
                    navigationIcon = {
                        IconButton(onClick = {
                            searching = false
                            query = ""
                        }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search") }
                    },
                    title = {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Search names, captions, links") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
                place != null -> TopAppBar(
                    scrollBehavior = bar,
                    navigationIcon = {
                        IconButton(onClick = {
                            placeRaw = ""
                            kindFilter = -1
                        }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    },
                    title = {
                        Column {
                            Text(place.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${SavedWords.count(shown.size, "file", "files")} · ${com.cvlvky.cloudroll.util.Fmt.size(SavedViews.size(shown))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search") }
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (!dupes) {
                                Text("Sort", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                                SavedSort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text((if (s.ordinal == sortIndex) "✓  " else "     ") + s.label) },
                                        onClick = {
                                            Prefs.savedSort.value = s.ordinal
                                            menu = false
                                        },
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text(if (grid) "Show as a list" else "Show as a grid") }, onClick = {
                                    Prefs.savedGrid.value = !grid
                                    menu = false
                                })
                            }
                            if (place.kind == SavedPlace.Kind.FOLDER || place.kind == SavedPlace.Kind.UNSORTED) {
                                DropdownMenuItem(text = { Text("Upload here") }, onClick = {
                                    menu = false
                                    upload.launch(arrayOf("*/*"))
                                })
                            }
                            if (place.kind == SavedPlace.Kind.FOLDER) {
                                val f = d.folders.firstOrNull { it.id == place.id }
                                DropdownMenuItem(text = { Text("Rename folder") }, enabled = f != null, onClick = {
                                    menu = false
                                    renaming = f
                                })
                                DropdownMenuItem(text = { Text("Delete folder") }, enabled = f != null, onClick = {
                                    menu = false
                                    deletingFolder = f
                                })
                            }
                            if (inTrash) {
                                DropdownMenuItem(text = { Text("Empty Trash") }, enabled = shown.isNotEmpty(), onClick = {
                                    menu = false
                                    deletingForever = shown.map { it.msgId }
                                })
                            }
                            if (dupes) {
                                DropdownMenuItem(text = { Text("Keep one of each, trash the rest") }, enabled = !groups.isNullOrEmpty(), onClick = {
                                    menu = false
                                    trashWithUndo(SavedOrder.extraCopies(groups.orEmpty(), d.placed))
                                })
                            }
                        }
                    },
                )
                else -> TopAppBar(
                    scrollBehavior = bar,
                    title = { Text("Saved") },
                    actions = {
                        IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search") }
                        IconButton(onClick = { Nav.go(Screen.Downloads) }) { Icon(Icons.Filled.Link, "Download from links") }
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Back up phone photos") }, leadingIcon = { Icon(Icons.Filled.CloudUpload, null) }, onClick = {
                                menu = false
                                Nav.go(Screen.Backup)
                            })
                            DropdownMenuItem(text = { Text("Find duplicates") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) }, onClick = {
                                menu = false
                                open(SavedPlace(SavedPlace.Kind.DUPLICATES, title = "Duplicates"))
                            })
                            DropdownMenuItem(text = { Text("Read Saved Messages again") }, onClick = {
                                menu = false
                                SavedSync.rebuild()
                            })
                            DropdownMenuItem(text = { Text("Settings") }, onClick = {
                                menu = false
                                Nav.go(Screen.Settings)
                            })
                        }
                    },
                )
            }

            when {
                data == null -> Loading()
                listing -> {
                    if (kinds.size > 1) {
                        LazyRow(
                            Modifier.fillMaxWidth(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item(key = "all") { FilterChip(selected = kindFilter < 0, onClick = { kindFilter = -1 }, label = { Text("All") }) }
                            items(kinds, key = { it.name }) { k ->
                                FilterChip(selected = kindFilter == k.ordinal, onClick = { kindFilter = if (kindFilter == k.ordinal) -1 else k.ordinal }, label = { Text(k.label) })
                            }
                        }
                    }
                    if (shown.isEmpty()) {
                        EmptyState(
                            if (inTrash) Icons.Filled.Delete else Icons.Filled.Bookmark,
                            when {
                                searching -> "Nothing matches"
                                inTrash -> "Trash is empty"
                                dupes -> "No duplicates"
                                else -> "Nothing here yet"
                            },
                            when {
                                searching -> "Try another word from the name, caption or link."
                                inTrash -> "Files you remove go here first. They stay in Saved Messages until you delete them forever."
                                dupes -> "No file is saved more than once."
                                place?.kind == SavedPlace.Kind.FOLDER -> "Select files anywhere in Saved and choose Move, or upload files here."
                                else -> "Files you save show up here."
                            },
                        )
                    } else {
                        SavedListContent(
                            items = shown,
                            grid = grid,
                            selection = selection.toSet(),
                            pictureFor = { pictureOf(it) },
                            zone = zone,
                            today = today,
                            onClick = { if (selection.isNotEmpty()) toggle(it) else openItem(it) },
                            onLongClick = { toggle(it) },
                            top = {
                                if (inTrash) {
                                    GalleryNote("Files in the Trash are still in Saved Messages. Delete forever removes them from Telegram on all your devices.")
                                }
                            },
                            groups = groups,
                            gridState = gridState,
                            listState = listState,
                            extra = { i ->
                                // Which folder a file is in, except inside that folder or the trash.
                                if (place?.kind == SavedPlace.Kind.FOLDER || inTrash) null else d.placed[i.msgId]?.let { f -> folderNames[f]?.let { "in $it" } }
                            },
                        )
                    }
                }
                d.items.isEmpty() && !status.loading -> Column {
                    SavedStatusLine(status.loading, status.read, status.error) { SavedSync.refresh() }
                    EmptyState(
                        Icons.Filled.Bookmark,
                        "Saved Messages is empty",
                        "Forward photos, videos and files to Saved Messages in Telegram, or upload them here. They're sorted by kind, and you can put them in folders.",
                        action = "Upload files",
                    ) { upload.launch(arrayOf("*/*")) }
                }
                else -> {
                    SavedHomeContent(
                        home = data?.home ?: savedHomeOf(d),
                        status = { SavedStatusLine(status.loading, status.read, status.error) { SavedSync.refresh() } },
                        onOpen = { open(it) },
                        onFolderMenu = { folderMenu = it },
                        onNewFolder = {
                            moveAfterCreate = emptyList()
                            showNewFolder = true
                        },
                        onUpload = { upload.launch(arrayOf("*/*")) },
                        onLinks = { Nav.go(Screen.Downloads) },
                    )
                }
            }
        }
        if (place != null && selection.isEmpty() && !inTrash && !dupes && (place.kind == SavedPlace.Kind.FOLDER || place.kind == SavedPlace.Kind.UNSORTED)) {
            ExtendedFloatingActionButton(
                onClick = { upload.launch(arrayOf("*/*")) },
                icon = { Icon(Icons.Filled.CloudUpload, null) },
                text = { Text("Upload") },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    // ---- Sheets and dialogs ----

    moving?.let { ids ->
        ModalBottomSheet(onDismissRequest = { moving = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            FolderPickerContent(
                folders = d.folders,
                current = SavedViews.commonPlace(ids, d.placed),
                count = ids.size,
                onPick = { folder ->
                    moving = null
                    selection.clear()
                    scope.launch {
                        withContext(Dispatchers.IO) { SavedSync.move(ids, folder) }
                        snackbar.showSnackbar("Moved to ${d.folders.firstOrNull { it.id == folder }?.name ?: "Unsorted"}")
                    }
                },
                onNew = {
                    moving = null
                    moveAfterCreate = ids
                    showNewFolder = true
                },
            )
        }
    }

    if (showNewFolder) {
        FolderNameDialog(
            title = "New folder",
            initial = "",
            existing = d.folders.map { it.name },
            confirm = if (moveAfterCreate.isEmpty()) "Create" else "Create and move",
            onDismiss = { showNewFolder = false },
        ) { name ->
            showNewFolder = false
            val ids = moveAfterCreate
            moveAfterCreate = emptyList()
            selection.clear()
            scope.launch(Dispatchers.IO) {
                val id = SavedSync.createFolder(name)
                if (ids.isNotEmpty() && id > 0) SavedSync.move(ids, id)
            }
        }
    }

    folderMenu?.let { f ->
        AlertDialog(
            onDismissRequest = { folderMenu = null },
            title = { Text(f.name) },
            text = { Text("${SavedWords.count(f.count, "file", "files")} · ${com.cvlvky.cloudroll.util.Fmt.size(f.size)}") },
            confirmButton = {
                TextButton(onClick = {
                    folderMenu = null
                    renaming = f
                }) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = {
                    folderMenu = null
                    deletingFolder = f
                }) { Text("Delete folder") }
            },
        )
    }

    renaming?.let { f ->
        FolderNameDialog(
            title = "Rename folder",
            initial = f.name,
            existing = d.folders.filter { it.id != f.id }.map { it.name },
            confirm = "Rename",
            onDismiss = { renaming = null },
        ) { name ->
            renaming = null
            if (place?.kind == SavedPlace.Kind.FOLDER && place.id == f.id) placeRaw = place.copy(title = name).encode()
            scope.launch(Dispatchers.IO) { SavedSync.renameFolder(f.id, name) }
        }
    }

    deletingFolder?.let { f ->
        AlertDialog(
            onDismissRequest = { deletingFolder = null },
            title = { Text("Delete “${f.name}”?") },
            text = { Text("The folder goes, its ${SavedWords.count(f.count, "file goes", "files go")} back to Unsorted. Nothing is deleted from Telegram.") },
            confirmButton = {
                TextButton(onClick = {
                    deletingFolder = null
                    if (place?.kind == SavedPlace.Kind.FOLDER && place.id == f.id) placeRaw = ""
                    scope.launch(Dispatchers.IO) { SavedSync.deleteFolder(f.id) }
                }) { Text("Delete folder") }
            },
            dismissButton = { TextButton(onClick = { deletingFolder = null }) { Text("Cancel") } },
        )
    }

    deletingForever?.let { ids ->
        AlertDialog(
            onDismissRequest = { deletingForever = null },
            title = { Text("Delete ${SavedWords.count(ids.size, "file", "files")} forever?") },
            text = { Text("They are deleted from Saved Messages on all your devices. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    deletingForever = null
                    selection.clear()
                    scope.launch {
                        val n = SavedSync.deleteForever(ids)
                        toast(
                            ctx,
                            when (n) {
                                ids.size -> "Deleted"
                                0 -> "Couldn't delete them. Check your connection and try again."
                                else -> "Deleted $n of ${ids.size}"
                            },
                        )
                    }
                }) { Text("Delete forever", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deletingForever = null }) { Text("Cancel") } },
        )
    }
}

/** Asks for a folder name and says what is wrong with it before it can be used. */
@Composable
fun FolderNameDialog(title: String, initial: String, existing: List<String>, confirm: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val (clean, problem) = Folders.check(name, existing)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(Folders.MAX_NAME + 10) },
                singleLine = true,
                label = { Text("Folder name") },
                isError = name.isNotBlank() && problem != null,
                supportingText = { if (name.isNotBlank() && problem != null) Text(problem) },
            )
        },
        confirmButton = { TextButton(onClick = { clean?.let(onDone) }, enabled = clean != null) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
