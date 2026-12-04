package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cvlvky.cloudroll.movies.Film
import com.cvlvky.cloudroll.movies.FilmCopy
import com.cvlvky.cloudroll.movies.FilmSort
import com.cvlvky.cloudroll.movies.Show
import com.cvlvky.cloudroll.movies.Tmdb
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.util.Fmt

/** "1080p · 3 copies", or null when there is nothing to say. */
fun filmBadge(f: Film): String? =
    listOfNotNull(f.quality, if (f.copies.size > 1) "${f.copies.size} copies" else null).joinToString(" · ").ifBlank { null }

/** "12 episodes · 2 seasons". */
fun showLine(s: Show): String {
    // The same episode from two chats (two languages, say) counts once.
    val n = s.episodes.distinctBy { if (it.episode != null) "${it.season ?: 0}:${it.episode}" else it.key }.size
    val eps = if (n == 1) "1 episode" else "$n episodes"
    return if (s.seasons > 1) "$eps · ${s.seasons} seasons" else eps
}

/** A film from your chats: TMDB's poster when known, else the video's own picture. */
@Composable
fun FilmPosterCard(f: Film, picture: TgMedia?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp))) {
            when {
                f.poster != null -> NetImage(Tmdb.image(f.poster), Modifier.fillMaxSize())
                picture != null && (picture.thumb != null || picture.mini != null) -> TdImage(picture.thumb, picture.mini, Modifier.fillMaxSize(), target = 360)
                else -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Movie, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val badge = filmBadge(f)
            if (badge != null) {
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                )
            }
        }
        Text(
            f.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp),
        )
        val year = f.year
        if (year != null && year > 0) {
            Text("$year", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp))
        }
    }
}

/** A series from your chats: the newest episode's picture, its name and how many episodes. */
@Composable
fun ShowCard(s: Show, picture: TgMedia?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))) {
            if (picture != null && (picture.thumb != null || picture.mini != null)) {
                TdImage(picture.thumb, picture.mini, Modifier.fillMaxSize(), target = 480)
            } else {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Tv, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 5.dp, start = 2.dp))
        Text(showLine(s), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp))
    }
}

/**
 * The Movies tab: the films (or series) found in your chats as a grid, with what is going on above
 * it and the ways to sort. [top] holds Continue watching and notes.
 */
@Composable
fun MoviesLibraryContent(
    films: List<Film>,
    shows: List<Show>,
    series: Boolean,
    onSeries: (Boolean) -> Unit,
    sort: FilmSort,
    onSort: (FilmSort) -> Unit,
    pictureFor: (FilmCopy) -> TgMedia?,
    onFilm: (Film) -> Unit,
    onShow: (Show) -> Unit,
    top: @Composable () -> Unit = {},
    empty: @Composable () -> Unit = {},
    state: LazyGridState = rememberLazyGridState(),
) {
    LazyVerticalGrid(
        columns = if (series) GridCells.Adaptive(160.dp) else GridCells.Adaptive(106.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "top", span = { GridItemSpan(maxLineSpan) }) { top() }
        item(key = "chips", span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "films") { FilterChip(selected = !series, onClick = { onSeries(false) }, label = { Text("Films · ${films.size}") }) }
                item(key = "series") { FilterChip(selected = series, onClick = { onSeries(true) }, label = { Text("Series · ${shows.size}") }) }
                if (!series && films.isNotEmpty()) {
                    FilmSort.entries.forEach { s ->
                        item(key = s.name) { FilterChip(selected = sort == s, onClick = { onSort(s) }, label = { Text(s.label) }) }
                    }
                }
            }
        }
        if (series) {
            if (shows.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { empty() }
            items(shows, key = { "s" + it.key }) { s -> ShowCard(s, pictureFor(s.episodes.first())) { onShow(s) } }
        } else {
            if (films.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { empty() }
            items(films, key = { "f" + it.key }) { f -> FilmPosterCard(f, pictureFor(f.best)) { onFilm(f) } }
        }
    }
}

/** One copy of a film or episode as a row: quality, size, where and when. */
@Composable
fun CopyRow(
    c: FilmCopy,
    picture: TgMedia?,
    chat: String,
    label: String,
    progress: Float? = null,
    watched: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp))) {
            if (picture != null && (picture.thumb != null || picture.mini != null)) {
                TdImage(picture.thumb, picture.mini, Modifier.fillMaxSize(), target = 240)
            } else {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Movie, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // How far you got, or a tick when watched to the end.
            if (watched) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Check, "Watched", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            } else if (progress != null && progress > 0f) {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    Fmt.size(c.size),
                    if (c.duration > 0) Fmt.duration(c.duration) else null,
                    chat,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** "S2 E5 · 1080p", "1080p", or "Copy 2" when the name says nothing. */
fun copyLabel(c: FilmCopy, index: Int): String {
    val ep = when {
        c.season != null && c.episode != null -> "S${c.season} E${c.episode}"
        c.episode != null -> "Episode ${c.episode}"
        c.season != null -> "Season ${c.season}"
        else -> null
    }
    return listOfNotNull(ep, c.quality).joinToString(" · ").ifBlank { "Copy ${index + 1}" }
}
