package com.cvlvky.cloudroll.movies

import androidx.compose.runtime.Immutable
import com.cvlvky.cloudroll.data.Db
import com.cvlvky.cloudroll.data.Match
import com.cvlvky.cloudroll.data.Position
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.MediaFilter
import com.cvlvky.cloudroll.tg.Repo
import com.cvlvky.cloudroll.tg.TgMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** A copy of a film in a Telegram chat, with what its name says about quality. */
@Immutable
data class TgCopy(val media: TgMedia, val parsed: ParsedName?) {
    val quality: String? get() = parsed?.quality
    val label: String
        get() = listOfNotNull(
            parsed?.quality,
            if (media.fileName.contains("hevc", true) || media.fileName.contains("x265", true)) "HEVC" else null,
        ).joinToString(" ")
}

/** The Movies tab's library: films and series found in your chats, and how TMDB matching is going. */
@Immutable
data class Library(
    val films: List<Film> = emptyList(),
    val shows: List<Show> = emptyList(),
    val ready: Boolean = false,
    val checked: Int = 0,
    val toCheck: Int = 0,
)

/** A part-watched Telegram video for Continue watching. */
@Immutable
data class Resume(val position: Position, val media: TgMedia, val poster: String?)

/** The next episode of a series you are watching: the one after the last you finished. */
@Immutable
data class UpNext(val show: Show, val next: FilmCopy, val media: TgMedia, val label: String, val watchedAt: Long)

/**
 * The bridge between Telegram and the movie world: which videos in your chats are which films,
 * and where a given film is in your chats.
 */
object TgMovies {
    val library = MutableStateFlow(Library())
    private val mutex = Mutex()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private val refreshLock = Any()
    private val batchLock = Any()
    private var refreshJob: kotlinx.coroutines.Job? = null
    private var again = false
    private var lastKey: Any? = null

    /** Goes up when the library is emptied (signed out, another account): older builds then keep their results to themselves. */
    @Volatile
    private var generation = 0

    /** No TMDB lookups until then, after TMDB couldn't be reached. */
    @Volatile
    private var tmdbPausedUntil = 0L

    /**
     * Asks for the library to be built again (new videos indexed, a key added, a chat hidden). With a
     * [key], nothing happens when the library was already built for the same key. A build that is
     * running finishes first (its TMDB lookups are kept), then one more runs.
     */
    fun requestRefresh(key: Any? = null) {
        synchronized(refreshLock) {
            if (key != null && key == lastKey && library.value.ready) return
            lastKey = key
            again = true
            if (refreshJob?.isActive == true) return
            refreshJob = scope.launch {
                while (true) {
                    synchronized(refreshLock) {
                        if (!again) {
                            refreshJob = null
                            return@launch
                        }
                        again = false
                    }
                    refreshLibrary()
                }
            }
        }
    }

    /** Signed out or another account: the library goes. */
    fun clearLibrary() {
        synchronized(refreshLock) {
            refreshJob?.cancel()
            refreshJob = null
            again = false
            lastKey = null
        }
        // With the builds' own writes, so none lands after this.
        synchronized(batchLock) {
            generation++
            library.value = Library()
        }
    }
    private val inFlight = Semaphore(4)

    /**
     * Looks a cleaned file name up on TMDB once, then remembers the answer. Throws when TMDB can't be
     * reached (so it is asked again later, not remembered as "no match").
     */
    private suspend fun lookUp(p: ParsedName): Match? {
        if (p.isEpisode || !Tmdb.hasKey()) return null
        Db.match(p.key)?.let { m ->
            // "No match" is checked again after a week: TMDB adds new films every day.
            if (m.tmdbId != 0 || System.currentTimeMillis() - m.checkedAt < 7 * 24 * 3600_000L) return m.takeIf { it.tmdbId != 0 }
        }
        val found = inFlight.withPermit {
            Tmdb.search(p.title, p.year).ifEmpty { if (p.year != null) Tmdb.search(p.title) else emptyList() }
        }
        val best = found
            .map { m -> m to maxOf(TitleParser.similarity(p.title, m.title), TitleParser.similarity(p.title, m.originalTitle)) }
            .filter { (m, score) ->
                val my = m.year
                val py = p.year
                score >= 0.8 && (py == null || my == null || kotlin.math.abs(my - py) <= 1)
            }
            .maxByOrNull { (m, score) -> score * 10 + (if (p.year != null && m.year == p.year) 2.0 else 0.0) + kotlin.math.ln(1.0 + m.votes) / 5 }
            ?.first
        val match = Match(p.key, best?.id ?: 0, best?.title.orEmpty(), best?.year ?: 0, best?.poster.orEmpty(), System.currentTimeMillis())
        Db.saveMatch(match)
        return match.takeIf { it.tmdbId != 0 }
    }

    /** Looks a cleaned file name up on TMDB once, then remembers the answer; null when unknown or unreachable. */
    suspend fun match(p: ParsedName): Match? = try {
        lookUp(p)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The film a Telegram video is, if its name or caption says. */
    suspend fun matchFor(m: TgMedia): Match? {
        val p = parsedOf(m) ?: return null
        return withContext(Dispatchers.IO) { match(p) }
    }

    fun parsedOf(m: TgMedia): ParsedName? =
        TitleParser.parse(FilmLibrary.cleanText(m.fileName)) ?: TitleParser.parse(m.caption)

    /**
     * Builds the library from the gallery index (videos over 40 minutes in every chat, group and
     * channel), then puts TMDB's posters and titles on, when a key is set. Matches are remembered,
     * so only new films are looked up.
     */
    suspend fun refreshLibrary(): Unit = withContext(Dispatchers.IO) {
        if (!com.cvlvky.cloudroll.gallery.GalleryDb.ready || !com.cvlvky.cloudroll.gallery.IndexSync.usable()) return@withContext
        val gen = generation
        // Publishes only for the account the build started for.
        fun publish(lib: Library) {
            synchronized(batchLock) { if (gen == generation) library.value = lib }
        }
        mutex.withLock<Unit> {
            try {
                val hidden = Prefs.hiddenChats.value.mapNotNull { it.toLongOrNull() }.toSet()
                val (films, shows) = FilmLibrary.build(com.cvlvky.cloudroll.gallery.GalleryDb.longVideos(hidden))
                // What TMDB said before comes from the phone at once.
                val known = films.map { f -> Db.match(f.key)?.takeIf { it.tmdbId != 0 }?.let { m -> FilmLibrary.withMatch(f, m.tmdbId, m.title, m.year, m.poster) } ?: f }
                publish(Library(FilmLibrary.mergeSame(known), shows, ready = true))
                if (!Prefs.findMovies.value || !Tmdb.hasKey() || System.currentTimeMillis() < tmdbPausedUntil) return@withLock
                val todo = known.filter { it.tmdbId == 0 && stale(it.key) }
                if (todo.isEmpty()) return@withLock
                publish(library.value.copy(toCheck = todo.size))
                var checked = 0
                val updated = known.associateBy { it.key }.toMutableMap()
                val unreachable = java.util.concurrent.atomic.AtomicBoolean(false)
                coroutineScope {
                    todo.map { f ->
                        async {
                            // TMDB can't be reached (offline, a wrong key, too many requests): the rest wait for a later build.
                            val m = if (unreachable.get()) {
                                null
                            } else {
                                try {
                                    lookUp(ParsedName(f.title, f.year, null, null, f.quality))
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    if (!unreachable.getAndSet(true)) tmdbPausedUntil = System.currentTimeMillis() + 10 * 60_000L
                                    null
                                }
                            }
                            ensureActive()
                            synchronized(batchLock) {
                                checked++
                                if (m != null) updated[f.key] = FilmLibrary.withMatch(f, m.tmdbId, m.title, m.year, m.poster)
                                // Posters appear in batches, not one at a time.
                                if ((checked % 8 == 0 || checked == todo.size) && gen == generation) {
                                    library.value = Library(FilmLibrary.mergeSame(updated.values.toList()), shows, ready = true, checked = checked, toCheck = todo.size)
                                }
                            }
                        }
                    }.awaitAll()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("TgMovies", "Library failed", e)
            } finally {
                // Stopped part way: don't leave "Finding posters" on screen.
                synchronized(batchLock) {
                    if (gen == generation) library.update { if (it.checked < it.toCheck) it.copy(checked = it.toCheck) else it }
                }
            }
        }
    }

    /** Not looked up yet, or "no match" more than a week ago (TMDB adds films every day). */
    private fun stale(key: String): Boolean = Db.match(key)?.let { it.tmdbId == 0 && System.currentTimeMillis() - it.checkedAt > 7 * 24 * 3600_000L } ?: true

    /**
     * Every copy of a film in your chats: searched by its title (and original title), then kept
     * only when the cleaned name is the same film.
     */
    suspend fun findCopies(title: String, originalTitle: String?, year: Int?, tmdbId: Int?): List<TgCopy> = coroutineScope {
        val queries = listOfNotNull(title, originalTitle?.takeIf { it.isNotBlank() && TitleParser.norm(it) != TitleParser.norm(title) })
        val results = queries.flatMap { q ->
            listOf(MediaFilter.VIDEOS, MediaFilter.FILES).map { f ->
                async { runCatching { Repo.searchAll(f, q, "").items }.getOrDefault(emptyList()) }
            }
        }.awaitAll().flatten().distinctBy { it.key }
        val fromLibrary = library.value.films.firstOrNull { tmdbId != null && it.tmdbId == tmdbId }?.copies.orEmpty().take(12)
            .map { c -> async { Repo.media(c.chatId, c.msgId)?.let { TgCopy(it, parsedOf(it)) } } }.awaitAll().filterNotNull()
        val found = results.filter { it.isVideo }.mapNotNull { m ->
            val p = parsedOf(m)
            val score = p?.let { maxOf(TitleParser.similarity(it.title, title), originalTitle?.let { o -> TitleParser.similarity(it.title, o) } ?: 0.0) } ?: 0.0
            val py = p?.year
            val yearOk = year == null || py == null || kotlin.math.abs(py - year) <= 1
            if (score >= 0.8 && yearOk) TgCopy(m, p) else null
        }
        (fromLibrary + found).distinctBy { it.media.key }
            .sortedWith(compareByDescending<TgCopy> { TitleParser.qualityRank(it.quality) }.thenByDescending { it.media.size })
    }

    /** Telegram videos matching free text, for series and anything TMDB does not know. */
    suspend fun searchVideos(query: String): List<TgCopy> = coroutineScope {
        listOf(MediaFilter.VIDEOS, MediaFilter.FILES).map { f ->
            async { runCatching { Repo.searchAll(f, query, "").items }.getOrDefault(emptyList()) }
        }.awaitAll().flatten().distinctBy { it.key }.filter { it.isVideo }
            .map { TgCopy(it, parsedOf(it)) }
            .sortedWith(compareBy<TgCopy> { it.parsed?.season ?: 0 }.thenBy { it.parsed?.episode ?: 0 }.thenByDescending { it.media.date })
    }

    private val resumeCache = HashMap<String, TgMedia>()

    /** Part-watched videos, newest first, with a poster when the film is known. */
    suspend fun continueWatching(): List<Resume> {
        val positions = withContext(Dispatchers.IO) { Db.continueWatching() }
        return positions.mapNotNull { pos ->
            val media = resumeCache[pos.key] ?: Repo.media(pos.chatId, pos.messageId)?.also { resumeCache[pos.key] = it }
            if (media == null) {
                withContext(Dispatchers.IO) { Db.removePosition(pos.key) }
                null
            } else {
                val poster = parsedOf(media)?.let { p -> withContext(Dispatchers.IO) { Db.match(p.key) } }?.poster?.ifBlank { null }
                Resume(pos, media, poster)
            }
        }
    }

    /** The episode after the last one finished in each series (from the same chat), latest first. */
    suspend fun upNext(limit: Int = 10): List<UpNext> {
        val shows = library.value.shows
        if (shows.isEmpty()) return emptyList()
        val recent = withContext(Dispatchers.IO) { Db.watchedSince(System.currentTimeMillis() - 45L * 24 * 3600_000L) }
        if (recent.isEmpty()) return emptyList()
        val resuming = withContext(Dispatchers.IO) { Db.continueWatching(60) }.mapTo(HashSet()) { it.key }
        val at = recent.toMap()
        val out = ArrayList<UpNext>()
        for (show in shows) {
            val last = show.episodes.filter { it.key in at }.maxByOrNull { at.getValue(it.key) } ?: continue
            val next = nextEpisode(show, last, withContext(Dispatchers.IO) { Db.watchedOf(show.episodes.map { it.key }) }) ?: continue
            if (next.key in resuming) continue
            val media = resumeCache[next.key] ?: Repo.media(next.chatId, next.msgId)?.also { resumeCache[next.key] = it } ?: continue
            out += UpNext(show, next, media, episodeLabel(next), at.getValue(last.key))
        }
        return out.sortedByDescending { it.watchedAt }.take(limit)
    }

    /** The episode after [last] in the same chat (the same language and release) not watched yet. */
    fun nextEpisode(show: Show, last: FilmCopy, watched: Set<String>): FilmCopy? {
        val same = show.episodes.filter { it.chatId == last.chatId }
            .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }, { it.date }))
        val i = same.indexOfFirst { it.key == last.key }
        if (i < 0) return null
        return same.drop(i + 1).firstOrNull { it.key !in watched && (it.season != last.season || it.episode != last.episode) }
    }

    fun episodeLabel(c: FilmCopy): String = when {
        c.season != null && c.episode != null -> "S${c.season} E${c.episode}"
        c.episode != null -> "Episode ${c.episode}"
        else -> "Next episode"
    }
}
