package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.IndexSync
import com.cvlvky.cloudroll.gallery.TileCache
import com.cvlvky.cloudroll.movies.FilmLibrary
import com.cvlvky.cloudroll.movies.FilmSort
import com.cvlvky.cloudroll.movies.MOVIE_LANGS
import com.cvlvky.cloudroll.movies.Movie
import com.cvlvky.cloudroll.movies.ReelPulse
import com.cvlvky.cloudroll.movies.Resume
import com.cvlvky.cloudroll.movies.TgMovies
import com.cvlvky.cloudroll.movies.TitleParser
import com.cvlvky.cloudroll.movies.Tmdb
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Locale

/** The gear on every tab's bar. */
@Composable
fun SettingsAction() {
    IconButton(onClick = { Nav.go(Screen.Settings) }) { Icon(Icons.Filled.Settings, "Settings") }
}

/** Movie lists kept for the session, so coming back to the tab is instant. */
object MovieRows {
    private val cache = HashMap<String, List<Movie>>()
    fun get(key: String) = cache[key]
    fun put(key: String, list: List<Movie>) {
        cache[key] = list
    }
    fun clear() = cache.clear()
}

/**
 * The Movies tab: only the films and series that are in your chats, groups and channels, with
 * TMDB's posters when a key is set, and the ones you stopped half way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoviesScreen() {
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var series by rememberSaveable { mutableStateOf(false) }
    var sortName by rememberSaveable { mutableStateOf(FilmSort.RECENT.name) }
    val sort = FilmSort.valueOf(sortName)
    var refresh by remember { mutableIntStateOf(0) }
    val tmdbKey by Prefs.tmdbKey.flow.collectAsState()
    val hasKey = remember(tmdbKey) { Tmdb.hasKey() }
    val lib by TgMovies.library.collectAsState()
    val index by IndexSync.status.collectAsState()
    val version by IndexSync.version.collectAsState()
    val hidden by Prefs.hiddenChats.flow.collectAsState()
    LaunchedEffect(Unit) { IndexSync.start() }
    // New videos indexed, a key added, a chat hidden, or Refresh: the library is built again (once things settle).
    LaunchedEffect(version, tmdbKey, refresh, hidden) {
        if (lib.ready) delay(1_500)
        // Coming back to the tab with nothing new doesn't build it again.
        TgMovies.requestRefresh(key = listOf(version, tmdbKey, refresh, hidden))
    }
    val films = remember(lib.films, sort, query) { FilmLibrary.sort(FilmLibrary.search(lib.films, query), sort) }
    val shows = remember(lib.shows, query) {
        val q = TitleParser.norm(query)
        // A series' key is its cleaned name.
        if (q.isBlank()) lib.shows else lib.shows.filter { it.key.contains(q) }
    }
    val state = rememberLazyGridState()
    // Films without a poster and series show the video's own picture, fetched for the cards on screen.
    val filmByKey = remember(films) { films.associateBy { "f" + it.key } }
    val showByKey = remember(shows) { shows.associateBy { "s" + it.key } }
    LaunchedEffect(filmByKey, showByKey, state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String } }
            .distinctUntilChanged()
            .collectLatest { keys ->
                val pairs = keys.mapNotNull { k -> filmByKey[k]?.takeIf { it.poster == null }?.best ?: showByKey[k]?.episodes?.firstOrNull() }
                    .map { it.chatId to it.msgId }
                if (pairs.isNotEmpty()) TileCache.ensureKeys(pairs)
            }
    }

    val bar = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Column(Modifier.fillMaxSize().nestedScroll(bar.nestedScrollConnection)) {
        TopAppBar(
            scrollBehavior = bar,
            title = {
                if (searching) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(if (series) "Find a series" else "Find a film") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text("Movies")
                }
            },
            actions = {
                if (searching) {
                    // Not in the list? Telegram's own search over every chat.
                    IconButton(onClick = { if (query.isNotBlank()) Nav.go(Screen.TgSearch(query.trim())) }) { Icon(Icons.Filled.TravelExplore, "Search all of Telegram") }
                    IconButton(onClick = {
                        searching = false
                        query = ""
                    }) { Icon(Icons.Filled.Close, "Close search") }
                } else {
                    IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search") }
                    IconButton(onClick = { refresh++ }) { Icon(Icons.Filled.Refresh, "Refresh") }
                    SettingsAction()
                }
            },
        )
        if (!lib.ready) {
            Loading()
            return@Column
        }
        MoviesLibraryContent(
            films = films,
            shows = shows,
            series = series,
            onSeries = { series = it },
            sort = sort,
            onSort = { sortName = it.name },
            pictureFor = { c -> TileCache["${c.chatId}:${c.msgId}"] },
            onFilm = { f -> if (f.tmdbId != 0) Nav.go(Screen.Movie(f.tmdbId, f.title, f.year ?: 0)) else Nav.go(Screen.Film(f.key)) },
            onShow = { s -> Nav.go(Screen.Film(s.key, show = true)) },
            top = {
                Column {
                    val note = when {
                        lib.toCheck > 0 && lib.checked < lib.toCheck -> "Finding posters · ${lib.checked} of ${lib.toCheck}"
                        index.running -> "Looking through your chats for films…"
                        else -> null
                    }
                    if (note != null) {
                        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, start = 4.dp))
                    }
                    if (!hasKey) GalleryNote("Posters, ratings and details need a free TMDB key.", "Add key") { Nav.go(Screen.Settings) }
                    // The grid already has its own side space.
                    if (query.isBlank()) ContinueWatchingShelf(refresh, inset = 4.dp)
                }
            },
            empty = {
                if (query.isNotBlank()) {
                    EmptyState(Icons.Filled.Movie, "Not in your chats", "Nothing here matches. Tap the globe at the top to search all of Telegram.")
                } else {
                    EmptyState(
                        if (series) Icons.Filled.Tv else Icons.Filled.Movie,
                        if (series) "No series in your chats yet" else "No films in your chats yet",
                        "CloudRoll lists the videos over 40 minutes (episodes over 15) in your chats, groups and channels. " +
                            "More appear as the gallery index reads your chats.",
                    )
                }
            },
            state = state,
        )
    }
}

/** A row heading and a horizontal list. */
@Composable
fun Shelf(title: String, subtitle: String? = null, inset: Dp = 16.dp, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = inset))
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = inset))
        }
        Box(Modifier.padding(top = 8.dp)) { content() }
    }
}

/** A film poster with its title, year and score. */
@Composable
fun PosterCard(
    title: String,
    year: Int?,
    poster: String?,
    rating: Double,
    badge: String? = null,
    width: androidx.compose.ui.unit.Dp = 112.dp,
    onClick: () -> Unit,
) {
    Column(Modifier.width(width).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))) {
            NetImage(poster, Modifier.fillMaxSize())
            if (poster == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Movie, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (rating > 0) {
                Row(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.size(12.dp))
                    Text(String.format(Locale.US, "%.1f", rating), color = Color.White, fontSize = 11.sp)
                }
            }
            if (badge != null) {
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
        if (year != null && year > 0) Text("$year", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ContinueWatchingShelf(refresh: Int, inset: Dp = 16.dp) {
    var list by remember { mutableStateOf<List<Resume>?>(null) }
    var upNext by remember { mutableStateOf<List<com.cvlvky.cloudroll.movies.UpNext>>(emptyList()) }
    val depth = Nav.stack.size
    val lib by TgMovies.library.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh, depth) { if (depth == 0) list = TgMovies.continueWatching() }
    LaunchedEffect(refresh, depth, lib.shows) { if (depth == 0) upNext = TgMovies.upNext() }
    val items = list.orEmpty()
    if (items.isEmpty() && upNext.isEmpty()) return
    Shelf("Continue watching", inset = inset) {
        LazyRow(contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // The next episode of a series you finished an episode of.
            items(upNext, key = { "next:" + it.next.key }) { u ->
                Column(
                    Modifier.width(168.dp).clickable {
                        scope.launch {
                            val same = u.show.episodes.filter { it.chatId == u.next.chatId }
                                .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }, { it.date }))
                            val resolved = com.cvlvky.cloudroll.gallery.TileCache.resolve(same.map { it.chatId to it.msgId })
                            val at = resolved.indexOfFirst { it.key == u.next.key }
                            if (at >= 0) openViewer(resolved, at, playAll = true) else openViewer(listOf(u.media), 0)
                        }
                    },
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
                        TdImage(u.media.thumb, u.media.mini, Modifier.fillMaxSize())
                        Text(
                            "Up next",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        u.show.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(u.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(items, key = { it.position.key }) { r ->
                Column(Modifier.width(168.dp).clickable { openViewer(listOf(r.media), 0) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
                        if (r.poster != null) {
                            NetImage(Tmdb.image(r.poster, "w342"), Modifier.fillMaxSize())
                        } else {
                            TdImage(r.media.thumb, r.media.mini, Modifier.fillMaxSize())
                        }
                        val d = r.position.duration
                        if (d > 0) {
                            LinearProgressIndicator(
                                progress = { (r.position.position.toFloat() / d).coerceIn(0f, 1f) },
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                            )
                        }
                    }
                    Text(
                        r.position.title.ifBlank { r.media.displayName },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        "${Fmt.durationMs(r.position.position)} of ${Fmt.durationMs(r.position.duration)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

