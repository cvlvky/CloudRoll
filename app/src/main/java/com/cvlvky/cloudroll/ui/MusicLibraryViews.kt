package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cvlvky.cloudroll.data.Db
import com.cvlvky.cloudroll.data.QueueRow
import com.cvlvky.cloudroll.player.Music
import com.cvlvky.cloudroll.util.Fmt

/**
 * The library views that come from the play history: what was played, by whom, from which album.
 *
 * They read the small music tables, which fill as songs are played, so a list never waits on
 * Telegram and never scans a chat again.
 */
@Composable
fun RecentList(playingKey: String) {
    val ctx = LocalContext.current
    val rows = remember { Db.recentTracks(100) }
    LibraryRows(rows, playingKey, Icons.Filled.History, "Nothing played yet", "Songs you play show up here, newest first.")
}

@Composable
fun MostPlayedList(playingKey: String) {
    val rows = remember { Db.mostPlayed(100) }
    LibraryRows(rows, playingKey, Icons.Filled.History, "No play counts yet", "Play a song and it starts counting.")
}

@Composable
private fun LibraryRows(rows: List<QueueRow>, playingKey: String, icon: androidx.compose.ui.graphics.vector.ImageVector, emptyTitle: String, emptyText: String) {
    val ctx = LocalContext.current
    if (rows.isEmpty()) {
        EmptyState(icon, emptyTitle, emptyText)
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedButton(onClick = { Music.playRows(ctx, rows, 0) }) {
                    Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(18.dp))
                    Text("  Play all")
                }
            }
        }
        itemsIndexed(rows, key = { _, r -> r.key }) { index, row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { Music.playRows(ctx, rows, index) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        row.title.take(1).uppercase().ifBlank { "♪" },
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        row.title.ifBlank { "Track" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (row.key == playingKey) FontWeight.Bold else FontWeight.Normal,
                        color = if (row.key == playingKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        listOfNotNull(row.artist.takeIf { it.isNotBlank() }, row.album.takeIf { it.isNotBlank() }).joinToString(" · "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (row.duration > 0) Text(Fmt.duration(row.duration), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Artists, with their tracks a tap away. */
@Composable
fun ArtistsList(playingKey: String) {
    val ctx = LocalContext.current
    val artists = remember { Db.artists() }
    var open by remember { mutableStateOf<String?>(null) }
    if (artists.isEmpty()) {
        EmptyState(Icons.Filled.Person, "No artists yet", "Artists are remembered as songs are played.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(artists) { _, entry ->
            val (name, count) = entry
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { open = if (open == name) null else name }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(name.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$count track${if (count == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (open == name) {
                    val rows = remember(name) { Db.byArtist(name) }
                    Row(Modifier.padding(start = 72.dp, bottom = 4.dp)) {
                        androidx.compose.material3.TextButton(onClick = { Music.playRows(ctx, rows, 0) }) { Text("Play all") }
                        androidx.compose.material3.TextButton(onClick = { Music.playRows(ctx, rows, 0, shuffle = true) }) { Text("Shuffle") }
                    }
                    rows.forEachIndexed { index, row ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { Music.playRows(ctx, rows, index) }
                                .padding(start = 72.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                row.title.ifBlank { "Track" },
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (row.key == playingKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                            )
                            if (row.duration > 0) Text(Fmt.duration(row.duration), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

/** Albums: in Telegram a channel or a group is what an album usually is. */
@Composable
fun AlbumsList(playingKey: String) {
    val ctx = LocalContext.current
    val albums = remember { Db.albums() }
    var open by remember { mutableStateOf<String?>(null) }
    if (albums.isEmpty()) {
        EmptyState(Icons.Filled.Album, "No albums yet", "Albums are remembered as songs are played.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(albums) { _, entry ->
            val (name, count) = entry
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { open = if (open == name) null else name }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Album, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$count track${if (count == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (open == name) {
                    val rows = remember(name) { Db.byAlbum(name) }
                    Row(Modifier.padding(start = 72.dp, bottom = 4.dp)) {
                        androidx.compose.material3.TextButton(onClick = { Music.playRows(ctx, rows, 0) }) { Text("Play all") }
                    }
                    rows.forEachIndexed { index, row ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { Music.playRows(ctx, rows, index) }
                                .padding(start = 72.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                row.title.ifBlank { "Track" },
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (row.key == playingKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                            )
                            if (row.duration > 0) Text(Fmt.duration(row.duration), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}
