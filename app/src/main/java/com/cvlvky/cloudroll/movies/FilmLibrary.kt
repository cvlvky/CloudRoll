package com.cvlvky.cloudroll.movies

import java.util.Locale

/** A long video from the gallery index: who posted it where, how big and long, and its name and caption. */
data class FilmRow(val chatId: Long, val msgId: Long, val date: Int, val size: Long, val duration: Int, val text: String)

/** One posted copy of a film or episode. */
data class FilmCopy(
    val chatId: Long,
    val msgId: Long,
    val date: Int,
    val size: Long,
    val duration: Int,
    val quality: String?,
    val season: Int? = null,
    val episode: Int? = null,
) {
    val key: String get() = "$chatId:$msgId"
}

/**
 * A film found in your chats, with every copy (best first). [tmdbId], [poster] and the official
 * [title] come from TMDB when a key is set and it knows the film.
 */
data class Film(
    val key: String,
    val title: String,
    val year: Int?,
    val copies: List<FilmCopy>,
    val latest: Int,
    val tmdbId: Int = 0,
    val poster: String? = null,
) {
    val best: FilmCopy get() = copies.first()
    val quality: String? get() = copies.firstNotNullOfOrNull { it.quality }

    /** What a search looks in: the title shown and the name in the file, cleaned once per film. */
    val searchText: String by lazy { TitleParser.norm(title) + " " + key.substringBefore('|') }
}

/** A series found in your chats: its episodes, newest first. */
data class Show(val key: String, val title: String, val episodes: List<FilmCopy>, val latest: Int) {
    val seasons: Int get() = episodes.mapNotNull { it.season }.distinct().size
}

enum class FilmSort(val label: String) { RECENT("Recently added"), TITLE("Title"), YEAR("Year") }

/** Turns the long videos in your chats into films and series. Pure logic, so it can be tested. */
object FilmLibrary {
    const val FILM_MIN_SECONDS = 40 * 60
    const val EPISODE_MIN_SECONDS = 15 * 60
    private const val FILM_MIN_BYTES = 300L shl 20
    private const val EPISODE_MIN_BYTES = 120L shl 20

    /** Long enough to be a film: 40 minutes, or (when the length is unknown) 300 MB. */
    fun filmLength(duration: Int, size: Long): Boolean = if (duration > 0) duration >= FILM_MIN_SECONDS else size >= FILM_MIN_BYTES

    private fun episodeLength(duration: Int, size: Long): Boolean = if (duration > 0) duration >= EPISODE_MIN_SECONDS else size >= EPISODE_MIN_BYTES

    /** "leo" → "Leo", "the dark knight" → "The Dark Knight" (names in the index are lower case). */
    fun titleCase(t: String): String =
        t.split(' ').filter { it.isNotBlank() }.joinToString(" ") { w ->
            if (w.length <= 3 && w.all { it.isLetter() && it.lowercaseChar() in "ivx" } && w.length > 1) {
                w.uppercase(Locale.ROOT)
            } else {
                w.replaceFirstChar { c -> c.titlecase(Locale.ROOT) }
            }
        }

    /**
     * A phone or app file name ("VID_20231012_1830.mp4", "video.mp4", "1.mp4") says nothing about the
     * film, so it is dropped and the caption after it is read instead. A year alone ("2018.mkv") stays:
     * a film can be called that.
     */
    private val cameraName = Regex(
        "^(?:(?:vid|video|videoplayback|mov|pxl|img|screen[-_ ]?record(?:ing|er)?|whatsapp[-_ ]video|telegram[-_ ]video)" +
            "[-_ ]?[\\d_ .-]*(?:(?:wa\\d+|at)[\\d_ .-]*)?|(?!(?:19|20)\\d\\d\\.)[\\d_ .-]+)\\.(?:mp4|mkv|mov|3gp|webm|avi|m4v)(?=\\s|$)\\s*",
        RegexOption.IGNORE_CASE,
    )

    /** The index's text for a video (file name, then caption) without a meaningless file name. */
    fun cleanText(text: String): String = text.replaceFirst(cameraName, "")

    fun build(rows: List<FilmRow>): Pair<List<Film>, List<Show>> {
        data class Parsed(val row: FilmRow, val p: ParsedName)
        val parsed = rows.mapNotNull { r -> TitleParser.parse(cleanText(r.text))?.let { Parsed(r, it) } }

        // Films: grouped by title; copies without a year join the year most copies have.
        val films = ArrayList<Film>()
        parsed.filter { !it.p.isEpisode && filmLength(it.row.duration, it.row.size) }
            .groupBy { TitleParser.norm(it.p.title) }
            .forEach { (norm, list) ->
                if (norm.isBlank()) return@forEach
                val byYear = list.filter { it.p.year != null }.groupBy { it.p.year!! }
                val commonYear = byYear.maxByOrNull { it.value.size }?.key
                val groups = if (byYear.isEmpty()) {
                    mapOf<Int?, List<Parsed>>(null to list)
                } else {
                    val g = byYear.mapKeys { it.key as Int? }.toMutableMap()
                    val noYear = list.filter { it.p.year == null }
                    if (noYear.isNotEmpty()) g[commonYear] = g[commonYear].orEmpty() + noYear
                    g
                }
                for ((year, members) in groups) {
                    val copies = members.map { copyOf(it.row, it.p) }
                        .distinctBy { it.key }
                        .sortedWith(bestFirst)
                    val title = titleCase(members.first().p.title)
                    films += Film("$norm|${year ?: 0}", title, year, copies, members.maxOf { it.row.date })
                }
            }

        // Series: each episode once per chat (its best copy there: a chat is usually one language),
        // newest first.
        val shows = parsed.filter { it.p.isEpisode && episodeLength(it.row.duration, it.row.size) }
            .groupBy { TitleParser.norm(it.p.title) }
            .filterKeys { it.isNotBlank() }
            .map { (norm, list) ->
                val eps = list.map { copyOf(it.row, it.p) }
                    .distinctBy { it.key }
                    .groupBy { c -> if (c.episode != null) "${c.chatId}:${c.season ?: 0}:${c.episode}" else c.key }
                    .values.map { same -> same.sortedWith(bestFirst).first() }
                    .sortedByDescending { it.date }
                Show(norm, titleCase(list.first().p.title), eps, list.maxOf { it.row.date })
            }
            .sortedByDescending { it.latest }
        return films.sortedByDescending { it.latest } to shows
    }

    /** Best quality first, then the biggest file. */
    private val bestFirst = compareByDescending<FilmCopy> { TitleParser.qualityRank(it.quality) }.thenByDescending { it.size }

    private fun copyOf(r: FilmRow, p: ParsedName) = FilmCopy(r.chatId, r.msgId, r.date, r.size, r.duration, p.quality, p.season, p.episode)

    /** Puts TMDB's answer on a film: its id, poster and official title and year. */
    fun withMatch(f: Film, tmdbId: Int, title: String, year: Int, poster: String): Film =
        f.copy(tmdbId = tmdbId, title = title.ifBlank { f.title }, year = year.takeIf { it > 0 } ?: f.year, poster = poster.ifBlank { null })

    fun sort(films: List<Film>, by: FilmSort): List<Film> = when (by) {
        FilmSort.RECENT -> films.sortedByDescending { it.latest }
        FilmSort.TITLE -> films.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        FilmSort.YEAR -> films.sortedWith(compareByDescending<Film> { it.year ?: 0 }.thenByDescending { it.latest })
    }

    /** Films whose title has every word of the search. */
    fun search(films: List<Film>, query: String): List<Film> {
        val words = TitleParser.norm(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return films
        return films.filter { f -> words.all { f.searchText.contains(it) } }
    }

    /** Several films with the same TMDB id (two spellings of one name) become one. */
    fun mergeSame(films: List<Film>): List<Film> {
        val out = ArrayList<Film>()
        val byId = LinkedHashMap<Int, Film>()
        for (f in films) {
            if (f.tmdbId == 0) {
                out += f
                continue
            }
            val prev = byId[f.tmdbId]
            byId[f.tmdbId] = if (prev == null) {
                f
            } else {
                prev.copy(
                    copies = (prev.copies + f.copies).distinctBy { it.key }.sortedWith(bestFirst),
                    latest = maxOf(prev.latest, f.latest),
                )
            }
        }
        return out + byId.values
    }
}
