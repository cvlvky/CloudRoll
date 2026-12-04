package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.gallery.TileCache
import com.cvlvky.cloudroll.movies.TgMovies
import com.cvlvky.cloudroll.tg.Tg
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * A film TMDB doesn't know (or with no key), or a series: every copy or episode in your chats.
 * Episodes play one after another.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilmScreen(key: String, show: Boolean) {
    val lib by TgMovies.library.collectAsState()
    val film = if (show) null else lib.films.firstOrNull { it.key == key }
    val series = if (show) lib.shows.firstOrNull { it.key == key } else null
    val copies = remember(film, series) {
        film?.copies ?: series?.episodes?.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }, { it.date })).orEmpty()
    }
    val title = film?.title ?: series?.title ?: ""
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberLazyListState()
    // One tap at a time: a long series takes a moment to gather.
    var opening by remember { mutableStateOf(false) }
    // Watched episodes get a tick, part-watched ones a bar (read again when coming back from the player).
    val depth = Nav.stack.size
    val marks by produceState(Pair(emptySet<String>(), emptyMap<String, com.cvlvky.cloudroll.data.Position>()), copies, depth) {
        value = withContext(Dispatchers.IO) {
            val keys = copies.map { it.key }
            com.cvlvky.cloudroll.data.Db.watchedOf(keys) to com.cvlvky.cloudroll.data.Db.positionsOf(keys)
        }
    }
    // Pictures for the rows on screen (and a few below), however long the series is.
    LaunchedEffect(copies, state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.map { it.index } }
            .distinctUntilChanged()
            .collectLatest { idx ->
                if (idx.isEmpty()) return@collectLatest
                // Row 0 is the note above the list.
                val from = (idx.first() - 1).coerceIn(0, copies.size)
                val to = minOf(copies.size, idx.last() + 20)
                if (from < to) TileCache.ensureKeys(copies.subList(from, to).map { it.chatId to it.msgId })
            }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = {
                Column {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = when {
                        series != null -> showLine(series)
                        film != null -> listOfNotNull(film.year?.toString(), if (copies.size == 1) "1 copy" else "${copies.size} copies").joinToString(" · ")
                        else -> null
                    }
                    if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
        if (copies.isEmpty()) {
            EmptyState(
                if (show) Icons.Filled.Tv else Icons.Filled.Movie,
                "Not in your chats now",
                "It may have been deleted, or the library is still being built. Go back and try again in a moment.",
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), state = state) {
            item(key = "note") {
                Text(
                    if (show) "Tap an episode to play; the next one follows." else "Best quality first. Tap a copy to play it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            itemsIndexed(copies, key = { _, c -> c.key }) { i, c ->
                Column(Modifier.animateItem()) {
                    val pos = marks.second[c.key]
                    CopyRow(
                        c,
                        TileCache[c.key],
                        Tg.chatTitle(c.chatId),
                        copyLabel(c, i),
                        progress = pos?.let { p -> if (p.duration > 0) p.position.toFloat() / p.duration else null },
                        watched = c.key in marks.first,
                    ) {
                        if (opening) return@CopyRow
                        opening = true
                        scope.launch {
                            try {
                                // A series plays on through the episodes from the same chat (the same
                                // language); a film's copies can be swiped through.
                                val from = if (show) copies.filter { it.chatId == c.chatId } else copies
                                val list = TileCache.resolve(from.map { it.chatId to it.msgId })
                                val at = list.indexOfFirst { it.key == c.key }
                                // Only if this screen is still the one on top (not after Back).
                                if (Nav.stack.lastOrNull() != Screen.Film(key, show)) return@launch
                                if (at >= 0) openViewer(list, at, playAll = show) else toast(ctx, "This video is no longer in the chat")
                            } finally {
                                opening = false
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(start = 124.dp))
                }
            }
        }
    }
}
