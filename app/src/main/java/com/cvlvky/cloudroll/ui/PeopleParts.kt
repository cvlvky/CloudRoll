package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cvlvky.cloudroll.faces.FaceScan
import com.cvlvky.cloudroll.gallery.GalleryWords
import java.io.File
import java.util.Locale

/** A person on the People tab: their picture (a saved face), name and how many photos. */
data class PersonCard(val id: Long, val name: String, val photos: Int, val cover: File?, val hidden: Boolean = false)

/** A person's face in a circle, or their initial (or a face icon) while there is no picture. */
@Composable
fun PersonAvatar(name: String, cover: File?, size: Dp) {
    val ctx = LocalContext.current
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (cover != null) {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(cover).crossfade(160).build(),
                contentDescription = name.ifBlank { null },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (name.isNotBlank()) {
            Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        } else {
            Icon(Icons.Filled.Face, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(size / 2))
        }
    }
}

/** What People is doing, in plain words, with a button when there is something to do. */
@Composable
fun PeopleStatus(state: FaceScan.State, enabled: Boolean, people: Int, onTurnOn: () -> Unit, onMobile: () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            when {
                !enabled -> {
                    Text("Group photos by faces", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "CloudRoll can find the faces in the photos of your chats, groups and Saved Messages and put each person's photos together. " +
                            "It looks on Wi-Fi while the app is open and while your phone charges.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    FilledTonalButton(onClick = onTurnOn, modifier = Modifier.padding(top = 10.dp)) { Text("Turn on") }
                }
                state.error != null -> Text(state.error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                else -> {
                    val looked = GalleryWords.count(state.looked, "photo", "photos")
                    val title = when {
                        state.running -> "Looking for faces"
                        state.waiting != null -> state.waiting
                        state.total == 0 -> "No photos to look at yet"
                        else -> "Looked at $looked"
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val line = buildList {
                        if (state.total > 0) add("${String.format(Locale.US, "%,d", state.looked)} of ${GalleryWords.count(state.total, "photo", "photos")}")
                        if (people > 0) add(GalleryWords.count(people, "person", "people"))
                    }.joinToString(" · ")
                    if (line.isNotBlank()) {
                        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (state.total > 0 && state.looked < state.total) {
                        LinearProgressIndicator(
                            progress = { (state.looked.toFloat() / state.total).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        )
                    }
                    if (state.waiting == "Waiting for Wi-Fi") {
                        OutlinedButton(onClick = onMobile, modifier = Modifier.padding(top = 10.dp)) { Text("Use mobile data now") }
                    }
                }
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Faces are found on this phone. Photos and face data never leave it.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The People tab: everyone found in two or more photos, named people first. */
@Composable
fun PeopleContent(
    people: List<PersonCard>,
    hiddenCount: Int,
    showHidden: Boolean,
    onShowHidden: (Boolean) -> Unit,
    onOpen: (Long) -> Unit,
    status: @Composable () -> Unit,
    state: LazyGridState = rememberLazyGridState(),
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(100.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "status", span = { GridItemSpan(maxLineSpan) }) { status() }
        items(people, key = { it.id }) { p ->
            Column(
                Modifier.clip(RoundedCornerShape(14.dp)).clickable { onOpen(p.id) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    PersonAvatar(p.name, p.cover, 84.dp)
                }
                Text(
                    p.name.ifBlank { "Add a name" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (p.name.isBlank()) FontWeight.Normal else FontWeight.Medium,
                    color = if (p.name.isBlank()) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Text(GalleryWords.count(p.photos, "photo", "photos"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (hiddenCount > 0) {
            item(key = "hidden", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    FilterChip(
                        selected = showHidden,
                        onClick = { onShowHidden(!showHidden) },
                        label = { Text(if (showHidden) "Hide hidden people" else "Show hidden people (${hiddenCount})") },
                    )
                }
            }
        }
    }
}
