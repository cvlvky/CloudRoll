package com.cvlvky.cloudroll.ui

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Attachment
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.saved.Category
import com.cvlvky.cloudroll.saved.CategoryTotal
import com.cvlvky.cloudroll.saved.Folder
import com.cvlvky.cloudroll.saved.Folders
import com.cvlvky.cloudroll.saved.OriginCount
import com.cvlvky.cloudroll.saved.SavedItem
import com.cvlvky.cloudroll.saved.SavedOrder
import com.cvlvky.cloudroll.saved.SavedPlace
import com.cvlvky.cloudroll.saved.SavedWords
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.util.Fmt
import java.time.LocalDate
import java.time.ZoneId

fun categoryIcon(c: Category): ImageVector = when (c) {
    Category.PHOTOS -> Icons.Filled.Image
    Category.VIDEOS -> Icons.Filled.Movie
    Category.DOCUMENTS -> Icons.Filled.Description
    Category.MUSIC -> Icons.Filled.MusicNote
    Category.VOICE -> Icons.Filled.Mic
    Category.ARCHIVES -> Icons.Filled.Archive
    Category.APPS -> Icons.Filled.Android
    Category.LINKS -> Icons.Filled.Link
    Category.OTHER -> Icons.Filled.Attachment
}

/** One steady colour per kind, readable on light and dark backgrounds. */
fun categoryColor(c: Category): Color = when (c) {
    Category.PHOTOS -> Color(0xFF4C8DF6)
    Category.VIDEOS -> Color(0xFFE5484D)
    Category.DOCUMENTS -> Color(0xFFF2A23A)
    Category.MUSIC -> Color(0xFF9B59D0)
    Category.VOICE -> Color(0xFF12A594)
    Category.ARCHIVES -> Color(0xFF9C7A63)
    Category.APPS -> Color(0xFF30A46C)
    Category.LINKS -> Color(0xFF0AA2C0)
    Category.OTHER -> Color(0xFF8B8D98)
}

/** How full Saved Messages is: one bar split by kind, with the files and bytes. */
@Composable
fun SavedStorageCard(totals: List<CategoryTotal>, onOpen: (Category) -> Unit) {
    val files = totals.sumOf { it.count }
    val bytes = totals.sumOf { it.size }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("In Saved Messages", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "${SavedWords.count(files, "file", "files")} · ${Fmt.size(bytes)}",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 2.dp),
            )
            Row(
                Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                // Small kinds still get a sliver, so every colour in the key below is visible.
                val shown = totals.filter { it.count > 0 }
                val weights = shown.map { if (bytes > 0) (it.size.toFloat() / bytes).coerceAtLeast(0.012f) else 1f / shown.size }
                shown.forEachIndexed { i, t ->
                    Box(Modifier.weight(weights[i]).fillMaxSize().background(categoryColor(t.category)))
                }
            }
            // The key, two to a line so every kind and size shows in full.
            Column(Modifier.padding(top = 8.dp)) {
                for (line in totals.chunked(2)) {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        for (t in line) {
                            Row(Modifier.weight(1f).clickable { onOpen(t.category) }, verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(9.dp).clip(CircleShape).background(categoryColor(t.category)))
                                Text(
                                    if (t.size > 0) "${t.category.label} ${Fmt.size(t.size)}" else t.category.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 5.dp),
                                )
                            }
                        }
                        repeat(2 - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** "12 files · 3.4 MB", "1 file" (links have no size), or "Empty". */
fun filesLine(count: Int, size: Long): String = when {
    count == 0 -> "Empty"
    size <= 0 -> SavedWords.count(count, "file", "files")
    else -> "${SavedWords.count(count, "file", "files")} · ${Fmt.size(size)}"
}

/** A folder (or Unsorted, or the trash) as a card with its count and size. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SavedFolderCard(icon: ImageVector, name: String, line: String, tint: Color, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SavedHeader(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/** Reading Saved Messages for the first time, or why it stopped. */
@Composable
fun SavedStatusLine(loading: Boolean, read: Int, error: String?, onRetry: () -> Unit = {}) {
    if (!loading && error == null) return
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        if (error != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = onRetry) { Text("Try again") }
            }
        } else {
            Text(
                if (read > 0) "Reading Saved Messages… ${SavedWords.count(read, "file", "files")} found so far" else "Reading Saved Messages…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
        }
    }
}

/** What the Saved tab's first page shows, worked out from the copy of Saved Messages. */
data class SavedHome(
    val totals: List<CategoryTotal>,
    val folders: List<Folder>,
    val unsortedCount: Int,
    val unsortedSize: Long,
    val trashCount: Int,
    val origins: List<OriginCount>,
    val tags: List<Pair<String, Int>>,
    val duplicateSets: Int,
    val duplicateWaste: Long,
)

/** The Saved tab's first page: storage, folders, kinds, where files came from, tags and clean-up. */
@Composable
fun SavedHomeContent(
    home: SavedHome,
    status: @Composable () -> Unit,
    onOpen: (SavedPlace) -> Unit,
    onFolderMenu: (Folder) -> Unit,
    onNewFolder: () -> Unit,
    onUpload: () -> Unit,
    onLinks: () -> Unit,
    state: LazyGridState = rememberLazyGridState(),
) {
    val primary = MaterialTheme.colorScheme.primary
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "status", span = { GridItemSpan(maxLineSpan) }) { status() }
        item(key = "storage", span = { GridItemSpan(maxLineSpan) }) {
            SavedStorageCard(home.totals) { onOpen(SavedPlace.category(it)) }
        }
        item(key = "actions", span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(onClick = onUpload, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Filled.CloudUpload, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Upload", maxLines = 1)
                }
                FilledTonalButton(onClick = onNewFolder, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Filled.CreateNewFolder, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New folder", maxLines = 1)
                }
                FilledTonalButton(onClick = onLinks, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Filled.Link, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Links", maxLines = 1)
                }
            }
        }
        item(key = "h-folders", span = { GridItemSpan(maxLineSpan) }) { SavedHeader("Folders") }
        item(key = "unsorted") {
            SavedFolderCard(
                Icons.Filled.Inbox, "Unsorted",
                filesLine(home.unsortedCount, home.unsortedSize),
                primary, onClick = { onOpen(SavedPlace(SavedPlace.Kind.UNSORTED, title = "Unsorted")) },
            )
        }
        items(home.folders.size, key = { "f" + home.folders[it].id }) { i ->
            val f = home.folders[i]
            SavedFolderCard(
                Icons.Filled.Folder, f.name, filesLine(f.count, f.size), Color(0xFFF2A23A),
                onClick = { onOpen(SavedPlace(SavedPlace.Kind.FOLDER, f.id, title = f.name)) },
                onLongClick = { onFolderMenu(f) },
            )
        }
        item(key = "trash") {
            SavedFolderCard(
                Icons.Filled.Delete, "Trash", filesLine(home.trashCount, 0), MaterialTheme.colorScheme.error,
                onClick = { onOpen(SavedPlace(SavedPlace.Kind.TRASH, Folders.TRASH, title = "Trash")) },
            )
        }
        if (home.totals.isNotEmpty()) {
            item(key = "h-kinds", span = { GridItemSpan(maxLineSpan) }) { SavedHeader("By kind") }
            items(home.totals.size, key = { "k" + home.totals[it].category.name }) { i ->
                val t = home.totals[i]
                SavedFolderCard(
                    categoryIcon(t.category), t.category.label,
                    filesLine(t.count, t.size), categoryColor(t.category),
                    onClick = { onOpen(SavedPlace.category(t.category)) },
                )
            }
        }
        if (home.origins.isNotEmpty()) {
            item(key = "h-origins", span = { GridItemSpan(maxLineSpan) }) { SavedHeader("Saved from") }
            item(key = "origins", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(home.origins, key = { "o" + it.id + it.name }) { o ->
                        AssistChip(
                            onClick = { onOpen(SavedPlace(SavedPlace.Kind.ORIGIN, o.id, title = o.name)) },
                            label = { Text("${o.name} · ${o.count}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Filled.Campaign, null, Modifier.size(18.dp)) },
                        )
                    }
                }
            }
        }
        if (home.tags.isNotEmpty()) {
            item(key = "h-tags", span = { GridItemSpan(maxLineSpan) }) { SavedHeader("Tags in captions") }
            item(key = "tags", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(home.tags, key = { "t" + it.first.lowercase() }) { (tag, n) ->
                        AssistChip(
                            onClick = { onOpen(SavedPlace(SavedPlace.Kind.TAG, tag = tag, title = "#$tag")) },
                            label = { Text("#$tag · $n", maxLines = 1) },
                            leadingIcon = { Icon(Icons.Filled.Tag, null, Modifier.size(18.dp)) },
                        )
                    }
                }
            }
        }
        if (home.duplicateSets > 0) {
            item(key = "h-clean", span = { GridItemSpan(maxLineSpan) }) { SavedHeader("Clean up") }
            item(key = "dupes", span = { GridItemSpan(maxLineSpan) }) {
                SavedFolderCard(
                    Icons.Filled.ContentCopy, "Duplicates",
                    "${SavedWords.count(home.duplicateSets, "file saved twice or more", "files saved twice or more")} · ${Fmt.size(home.duplicateWaste)} extra",
                    MaterialTheme.colorScheme.tertiary,
                    onClick = { onOpen(SavedPlace(SavedPlace.Kind.DUPLICATES, title = "Duplicates")) },
                )
            }
        }
    }
}

/** The picture of a saved file: its thumbnail when Telegram has one, else the kind's icon. */
@Composable
fun SavedThumb(item: SavedItem, picture: TgMedia?, modifier: Modifier) {
    val file = picture?.let { tilePicture(it) }
    Box(modifier.background(categoryColor(item.category).copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        if (file != null || picture?.mini != null) {
            TdImage(file, picture?.mini, Modifier.fillMaxSize(), target = 200, priority = 6)
        } else {
            Icon(categoryIcon(item.category), null, tint = categoryColor(item.category), modifier = Modifier.size(24.dp))
        }
        // The play mark goes on a picture only; the plain video icon says enough on its own.
        if ((file != null || picture?.mini != null) && (item.kind == "video" || item.kind == "gif" || item.category == Category.VIDEOS)) {
            Icon(
                Icons.Filled.PlayArrow, null, tint = Color.White,
                modifier = Modifier.size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).padding(2.dp),
            )
        }
    }
}

/** One saved file as a row: picture, name and a grey line. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SavedItemRow(
    item: SavedItem,
    picture: TgMedia?,
    line: String,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SavedThumb(item, picture, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selecting) {
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** One saved file as a square tile, for the grid view. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SavedItemTile(item: SavedItem, picture: TgMedia?, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))) {
            SavedThumb(item, picture, Modifier.fillMaxSize())
            if (selecting) {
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
        Text(item.title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, start = 2.dp))
    }
}

/** A list (or grid) of saved files, with optional headers for duplicate sets. */
@Composable
fun SavedListContent(
    items: List<SavedItem>,
    grid: Boolean,
    selection: Set<Long>,
    pictureFor: (SavedItem) -> TgMedia?,
    zone: ZoneId,
    today: LocalDate,
    onClick: (SavedItem) -> Unit,
    onLongClick: (SavedItem) -> Unit,
    top: @Composable () -> Unit = {},
    groups: List<List<SavedItem>>? = null,
    /** Added to a row's grey line, like "in Work". */
    extra: (SavedItem) -> String? = { null },
    gridState: LazyGridState = rememberLazyGridState(),
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
) {
    val selecting = selection.isNotEmpty()
    if (grid && groups == null) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "top", span = { GridItemSpan(maxLineSpan) }) { top() }
            items(items.size, key = { items[it].msgId }) { i ->
                val item = items[i]
                SavedItemTile(item, pictureFor(item), selecting, item.msgId in selection, { onClick(item) }, { onLongClick(item) })
            }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "top") { top() }
        if (groups != null) {
            for ((g, group) in groups.withIndex()) {
                item(key = "g$g") {
                    Text(
                        "${group.size} copies · ${Fmt.size(group.first().size)} each",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp),
                    )
                }
                items(group, key = { "d${it.msgId}" }) { item ->
                    SavedItemRow(
                        item, pictureFor(item), lineOf(item, zone, today, extra), selecting, item.msgId in selection,
                        { onClick(item) }, { onLongClick(item) },
                    )
                }
            }
        } else {
            items(items, key = { it.msgId }) { item ->
                SavedItemRow(
                    item, pictureFor(item), lineOf(item, zone, today, extra), selecting, item.msgId in selection,
                    { onClick(item) }, { onLongClick(item) },
                )
            }
        }
    }
}

private fun lineOf(item: SavedItem, zone: ZoneId, today: LocalDate, extra: (SavedItem) -> String?): String {
    val more = extra(item)
    val line = SavedWords.line(item, zone, today)
    return if (more.isNullOrBlank()) line else "$more · $line"
}

/** The "Move to" sheet: Unsorted, your folders, and a new folder. [current] is where they are now (or a mix). */
@Composable
fun FolderPickerContent(folders: List<Folder>, current: Long?, count: Int, onPick: (Long?) -> Unit, onNew: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(
            "Move ${SavedWords.count(count, "file", "files")} to",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
            item(key = "new") {
                PickerRow(Icons.Filled.CreateNewFolder, "New folder…", MaterialTheme.colorScheme.primary, false, onNew)
            }
            item(key = "unsorted") {
                PickerRow(Icons.Filled.Inbox, "Unsorted", MaterialTheme.colorScheme.primary, current == null) { onPick(null) }
            }
            items(folders, key = { it.id }) { f ->
                PickerRow(Icons.Filled.Folder, f.name, Color(0xFFF2A23A), current == f.id) { onPick(f.id) }
            }
        }
    }
}

@Composable
private fun PickerRow(icon: ImageVector, name: String, tint: Color, here: Boolean, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !here, onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = tint)
            Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (here) Text("Here now", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(Modifier.padding(start = 56.dp))
    }
}

/** Works out the first page from everything read. */
fun savedHomeOf(d: com.cvlvky.cloudroll.saved.SavedData): SavedHome {
    val unsorted = com.cvlvky.cloudroll.saved.SavedViews.unsorted(d)
    val notTrash = d.items.filter { d.placed[it.msgId] != Folders.TRASH }
    val dupes = SavedOrder.duplicates(notTrash)
    return SavedHome(
        totals = com.cvlvky.cloudroll.saved.SavedViews.totals(d),
        folders = d.folders,
        unsortedCount = unsorted.size,
        unsortedSize = unsorted.sumOf { it.size },
        trashCount = com.cvlvky.cloudroll.saved.SavedViews.trashCount(d),
        origins = com.cvlvky.cloudroll.saved.SavedViews.origins(notTrash),
        tags = com.cvlvky.cloudroll.saved.SavedViews.tags(d),
        duplicateSets = dupes.size,
        duplicateWaste = com.cvlvky.cloudroll.saved.SavedViews.duplicateWaste(dupes),
    )
}
