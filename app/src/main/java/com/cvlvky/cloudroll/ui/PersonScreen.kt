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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import com.cvlvky.cloudroll.faces.Person
import com.cvlvky.cloudroll.gallery.GalleryWords
import com.cvlvky.cloudroll.gallery.TileCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun cardOf(p: Person) = PersonCard(p.id, p.name, p.photos, if (p.cover != 0L) FaceScan.coverFile(p.cover).takeIf { it.exists() } else null, p.hidden)

/** People, inside the gallery: everyone found in two or more photos. */
@Composable
fun PeopleTab() {
    val enabled by Prefs.faceGroups.flow.collectAsState()
    val scan by FaceScan.state.collectAsState()
    var showHidden by rememberSaveable { mutableStateOf(false) }
    val version by FaceScan.version.collectAsState()
    LaunchedEffect(enabled) { if (enabled) FaceScan.start() }
    val all by produceState<List<Person>?>(null, version) {
        if (value != null) delay(400)
        value = withContext(Dispatchers.IO) { if (FaceScan.usable()) runCatching { FaceDb.people(minPhotos = 2) }.getOrDefault(emptyList()) else emptyList() }
    }
    val people = all
    if (people == null) {
        Loading()
        return
    }
    val visible = people.filter { showHidden || !it.hidden }
    PeopleContent(
        people = visible.map(::cardOf),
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
                },
                onMobile = { FaceScan.allowMobileNow() },
            )
        },
    )
}

/** One person's photos. Name them, join them with someone else, hide them, or take a photo out. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PersonScreen(id: Long) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val version by FaceScan.version.collectAsState()
    val person by produceState<Person?>(null, version) { value = withContext(Dispatchers.IO) { runCatching { FaceDb.person(id) }.getOrNull() } }
    val photos by produceState<List<Triple<Long, Long, Int>>>(emptyList(), version) {
        value = withContext(Dispatchers.IO) { runCatching { FaceDb.photosOf(id) }.getOrDefault(emptyList()) }
    }
    val selection = remember { mutableStateListOf<String>() }
    var renaming by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val state = rememberLazyGridState()
    BackHandler(enabled = selection.isNotEmpty()) { selection.clear() }
    LaunchedEffect(photos, state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.map { it.index } }
            .distinctUntilChanged()
            .collectLatest { idx ->
                if (idx.isEmpty()) return@collectLatest
                val from = idx.first()
                val to = minOf(photos.size, idx.last() + 24)
                if (from < to) TileCache.ensureKeys(photos.subList(from, to).map { it.first to it.second })
            }
    }
    val p = person

    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { selection.clear() }) { Icon(Icons.Filled.Close, "Clear selection") } },
                title = { Text("${selection.size} selected") },
                actions = {
                    IconButton(onClick = {
                        val picked = selection.mapNotNull { k -> k.split(':').takeIf { it.size == 2 }?.let { it[0].toLong() to it[1].toLong() } }
                        selection.clear()
                        FaceScan.removePhotos(id, picked)
                        toast(ctx, "Taken out of this person")
                    }) { Icon(Icons.Filled.PersonRemove, "Not this person") }
                },
            )
        } else {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (p != null) PersonAvatar(p.name, cardOf(p).cover, 36.dp)
                        Column(Modifier.padding(start = 10.dp).clickable { renaming = true }) {
                            Text(
                                p?.name?.ifBlank { null } ?: "Add a name",
                                color = if (p?.name.isNullOrBlank()) MaterialTheme.colorScheme.primary else Color.Unspecified,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(GalleryWords.count(photos.size, "photo", "photos"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(if (p?.name.isNullOrBlank()) "Add a name" else "Rename") }, onClick = {
                            menu = false
                            renaming = true
                        })
                        DropdownMenuItem(text = { Text("Same person as…") }, onClick = {
                            menu = false
                            merging = true
                        })
                        DropdownMenuItem(text = { Text(if (p?.hidden == true) "Show in People" else "Hide from People") }, onClick = {
                            menu = false
                            FaceScan.setHidden(id, p?.hidden != true)
                            if (p?.hidden != true) Nav.back()
                        })
                    }
                },
            )
        }
        if (photos.isEmpty()) {
            EmptyState(Icons.Filled.Face, "No photos", "This person's photos were taken out or deleted.")
            return@Column
        }
        Text(
            "Press and hold photos that aren't this person to take them out.",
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
            itemsIndexed(photos, key = { _, ph -> "${ph.first}:${ph.second}" }) { i, ph ->
                val key = "${ph.first}:${ph.second}"
                val m = TileCache[key]
                val selected = key in selection
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .combinedClickable(
                            onClick = {
                                if (selection.isNotEmpty()) {
                                    if (!selection.remove(key)) selection.add(key)
                                } else {
                                    scope.launch {
                                        val all = TileCache.resolve(photos.map { it.first to it.second })
                                        val at = all.indexOfFirst { it.key == key }
                                        if (at >= 0) openViewer(all, at)
                                    }
                                }
                            },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (!selection.remove(key)) selection.add(key)
                            },
                        ),
                ) {
                    if (m != null) TdImage(tilePicture(m), m.mini, Modifier.fillMaxSize(), priority = 10)
                    else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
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
        val others by produceState<List<Person>>(emptyList()) {
            value = withContext(Dispatchers.IO) { runCatching { FaceDb.people(minPhotos = 1) }.getOrDefault(emptyList()).filter { it.id != id } }
        }
        ModalBottomSheet(onDismissRequest = { merging = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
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
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(bottom = 16.dp)) {
                items(others.take(300), key = { it.id }) { o ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            merging = false
                            val myName = p?.name.orEmpty()
                            FaceScan.merge(into = id, from = o.id)
                            // The name you gave either of them stays.
                            if (myName.isBlank() && o.name.isNotBlank()) FaceScan.rename(id, o.name)
                            toast(ctx, "Put together")
                        }.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PersonAvatar(o.name, cardOf(o).cover, 44.dp)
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
