package com.cvlvky.cloudroll.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.faces.FaceDb
import com.cvlvky.cloudroll.faces.FaceScan
import com.cvlvky.cloudroll.faces.FaceScheduler
import com.cvlvky.cloudroll.faces.Person
import com.cvlvky.cloudroll.gallery.GalleryWords
import com.cvlvky.cloudroll.gallery.TileCache
import com.cvlvky.cloudroll.tg.TgMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A person as the screens show them; the picture file is checked here, off the main thread. */
private fun cardOf(p: Person) = PersonCard(p.id, p.name, p.photos, if (p.cover != 0L) FaceScan.coverFile(p.cover).takeIf { it.exists() } else null, p.hidden)

/** People, inside the gallery: everyone found in two or more photos. */
@Composable
fun PeopleTab() {
    val ctx = LocalContext.current
    val enabled by Prefs.faceGroups.flow.collectAsState()
    val scan by FaceScan.state.collectAsState()
    var showHidden by rememberSaveable { mutableStateOf(false) }
    val version by FaceScan.version.collectAsState()
    val hiddenChats by Prefs.hiddenChats.flow.collectAsState()
    LaunchedEffect(enabled) { if (enabled) FaceScan.start() }
    val all by produceState<List<PersonCard>?>(null, version, hiddenChats) {
        // While a scan runs the list changes often: wait a moment so it doesn't flicker.
        if (value != null) delay(400)
        value = withContext(Dispatchers.IO) {
            if (FaceScan.usable()) {
                runCatching { FaceDb.people(minPhotos = 2, exclude = FaceScan.hiddenChats()).map(::cardOf) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        }
    }
    val people = all
    if (people == null) {
        Loading()
        return
    }
    PeopleContent(
        people = people.filter { showHidden || !it.hidden },
        hiddenCount = people.count { it.hidden },
        showHidden = showHidden,
        onShowHidden = { showHidden = it },
        onOpen = { Nav.go(Screen.Person(it)) },
        status = {
            PeopleStatus(
                scan, enabled, people.count { !it.hidden },
                onTurnOn = {
                    Prefs.faceGroups.value = true
                    FaceScan.start()
                    FaceScheduler.update(ctx)
                },
                onMobile = { FaceScan.allowMobileNow() },
            )
        },
    )
}

/** One person's photos. Name them, join them with someone else, hide them, or take a photo out. */
@Composable
fun PersonScreen(id: Long) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by FaceScan.version.collectAsState()
    val person by produceState<PersonCard?>(null, version) {
        value = withContext(Dispatchers.IO) { runCatching { FaceDb.person(id, FaceScan.hiddenChats())?.let(::cardOf) }.getOrNull() }
    }
    val photos by produceState<List<Triple<Long, Long, Int>>?>(null, version) {
        value = withContext(Dispatchers.IO) { runCatching { FaceDb.photosOf(id, FaceScan.hiddenChats()) }.getOrDefault(emptyList()) }
    }
    val selection = remember { mutableStateListOf<String>() }
    var renaming by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    val state = rememberLazyGridState()
    BackHandler(enabled = selection.isNotEmpty()) { selection.clear() }
    val list = photos
    LaunchedEffect(list, state) {
        if (list.isNullOrEmpty()) return@LaunchedEffect
        snapshotFlow { state.layoutInfo.visibleItemsInfo.map { it.index } }
            .distinctUntilChanged()
            .collectLatest { idx ->
                if (idx.isEmpty()) return@collectLatest
                val from = idx.first().coerceIn(0, list.size)
                val to = minOf(list.size, idx.last() + 24)
                if (from < to) TileCache.ensureKeys(list.subList(from, to).map { it.first to it.second })
            }
    }
    val p = person

    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) {
            PersonSelectionBar(selection.size, onClear = { selection.clear() }) {
                val picked = selection.mapNotNull { k -> k.split(':').takeIf { it.size == 2 }?.let { it[0].toLong() to it[1].toLong() } }
                selection.clear()
                FaceScan.removePhotos(id, picked)
                toast(ctx, "Taken out of this person")
            }
        } else {
            PersonTopBar(
                p,
                list?.size ?: p?.photos ?: 0,
                onBack = { Nav.back() },
                onRename = { renaming = true },
                onMerge = { merging = true },
                onHide = {
                    val hide = p?.hidden != true
                    FaceScan.setHidden(id, hide)
                    if (hide) Nav.back()
                },
            )
        }
        when {
            list == null -> Loading()
            list.isEmpty() -> EmptyState(Icons.Filled.Face, "No photos", "This person's photos were taken out or deleted.")
            else -> {
                val keys = remember(list) { list.map { "${it.first}:${it.second}" } }
                PersonPhotos(
                    keys = keys,
                    mediaFor = { TileCache[it] },
                    selection = selection,
                    state = state,
                    onOpen = { key ->
                        scope.launch {
                            val all = TileCache.resolve(list.map { it.first to it.second })
                            val at = all.indexOfFirst { it.key == key }
                            if (at >= 0) openViewer(all, at)
                        }
                    },
                    onToggle = { key -> if (!selection.remove(key)) selection.add(key) },
                )
            }
        }
    }

    if (renaming) {
        var name by remember { mutableStateOf(p?.name.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Who is this?") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, label = { Text("Name") })
            },
            confirmButton = {
                TextButton(onClick = {
                    renaming = false
                    FaceScan.rename(id, name)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }

    if (merging) {
        MergeSheet(id, onDismiss = { merging = false }) { o ->
            merging = false
            val myName = p?.name.orEmpty()
            FaceScan.merge(into = id, from = o.id)
            // The name you gave either of them stays.
            if (myName.isBlank() && o.name.isNotBlank()) FaceScan.rename(id, o.name)
            toast(ctx, "Put together")
        }
    }
}

/** The person's bar: their picture, name (tap to add one), how many photos, and the menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonTopBar(p: PersonCard?, photos: Int, onBack: () -> Unit, onRename: () -> Unit, onMerge: () -> Unit, onHide: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        title = {
            Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onRename), verticalAlignment = Alignment.CenterVertically) {
                if (p != null) PersonAvatar(p.name, p.cover, 36.dp)
                Column(Modifier.padding(start = 10.dp, end = 6.dp)) {
                    Text(
                        p?.name?.ifBlank { null } ?: "Add a name",
                        color = if (p?.name.isNullOrBlank()) MaterialTheme.colorScheme.primary else Color.Unspecified,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(GalleryWords.count(photos, "photo", "photos"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        actions = {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(if (p?.name.isNullOrBlank()) "Add a name" else "Rename") }, onClick = {
                    menu = false
                    onRename()
                })
                DropdownMenuItem(text = { Text("Same person as…") }, onClick = {
                    menu = false
                    onMerge()
                })
                DropdownMenuItem(text = { Text(if (p?.hidden == true) "Show in People" else "Hide from People") }, onClick = {
                    menu = false
                    onHide()
                })
            }
        },
    )
}

/** The bar while photos are picked: how many, and "Not this person". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonSelectionBar(count: Int, onClear: () -> Unit, onRemove: () -> Unit) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        navigationIcon = { IconButton(onClick = onClear) { Icon(Icons.Filled.Close, "Clear selection") } },
        title = { Text("$count selected") },
        actions = { IconButton(onClick = onRemove) { Icon(Icons.Filled.PersonRemove, "Not this person") } },
    )
}

/** A person's photos as a grid; press and hold to pick the ones that aren't them. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PersonPhotos(
    keys: List<String>,
    mediaFor: (String) -> TgMedia?,
    selection: Collection<String>,
    state: LazyGridState,
    onOpen: (String) -> Unit,
    onToggle: (String) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column {
        Text(
            if (selection.isEmpty()) "Press and hold photos that aren't this person to take them out." else "Tap more photos, then the button at the top.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(110.dp),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(keys, key = { it }) { key ->
                val m = mediaFor(key)
                val selected = key in selection
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .combinedClickable(
                            onClick = { if (selection.isNotEmpty()) onToggle(key) else onOpen(key) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggle(key)
                            },
                        ),
                ) {
                    if (m != null) {
                        TdImage(tilePicture(m), m.mini, Modifier.fillMaxSize(), priority = 10)
                    } else {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
                    }
                    if (selection.isNotEmpty()) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.3f))
                                .border(2.dp, Color.White, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

/** "Same person as…": everyone else, to join into this person. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MergeSheet(id: Long, onDismiss: () -> Unit, onPick: (PersonCard) -> Unit) {
    val others by produceState<List<PersonCard>?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching { FaceDb.people(minPhotos = 1, exclude = FaceScan.hiddenChats()).filter { it.id != id }.take(300).map(::cardOf) }.getOrDefault(emptyList())
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(
            "Same person as…",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        Text(
            "Their photos join this person's.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        val list = others
        if (list == null) {
            Loading()
        } else if (list.isEmpty()) {
            Text("No one else yet.", modifier = Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(bottom = 16.dp)) {
                items(list, key = { it.id }) { o ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(o) }.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PersonAvatar(o.name, o.cover, 44.dp)
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(o.name.ifBlank { "No name" }, style = MaterialTheme.typography.bodyLarge)
                            Text(GalleryWords.count(o.photos, "photo", "photos"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
