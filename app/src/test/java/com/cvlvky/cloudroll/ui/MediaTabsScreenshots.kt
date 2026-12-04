package com.cvlvky.cloudroll.ui

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cvlvky.cloudroll.faces.FaceScan
import com.cvlvky.cloudroll.movies.Film
import com.cvlvky.cloudroll.movies.FilmCopy
import com.cvlvky.cloudroll.movies.FilmSort
import com.cvlvky.cloudroll.movies.Show
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.TgMedia
import com.github.takahirom.roborazzi.captureRoboImage
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Phone-size screenshots of Movies, Video songs, Music's chat choice, People and the six-tab bar, in
 * light and dark, from made-up films, songs and people. Pictures stay grey here (no Telegram).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = Application::class)
class MediaTabsScreenshots {
    private val gb = 1L shl 30

    private fun at(y: Int, m: Int, d: Int): Int = LocalDateTime.of(y, m, d, 12, 0).toEpochSecond(ZoneOffset.UTC).toInt()

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        captureRoboImage("build/outputs/roborazzi/${name}_${if (dark) "dark" else "light"}.png") {
            PreviewTheme(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Bar(title: String, refresh: Boolean = false) {
        TopAppBar(
            title = { Text(title) },
            actions = {
                IconButton(onClick = {}) { Icon(Icons.Filled.Search, "Search") }
                if (refresh) IconButton(onClick = {}) { Icon(Icons.Filled.Refresh, "Refresh") }
                IconButton(onClick = {}) { Icon(Icons.Filled.Settings, "Settings") }
            },
        )
    }

    // ---- Movies ----

    private fun copy(n: Long, quality: String?, size: Long = 2 * gb, season: Int? = null, episode: Int? = null) =
        FilmCopy(-1000 - n % 3, n, at(2026, 11, 1) + n.toInt(), size, 7_400, quality, season, episode)

    private val films = listOf(
        Film("orbit city|2023", "Orbit City", 2023, listOf(copy(1, "1080p"), copy(2, "720p", gb)), 9),
        Film("harbor lights|2024", "Harbor Lights", 2024, listOf(copy(3, "2160p", 9 * gb)), 8),
        Film("the quiet valley|2019", "The Quiet Valley", 2019, listOf(copy(4, "720p")), 7),
        Film("monsoon letters|2022", "Monsoon Letters", 2022, listOf(copy(5, null)), 6),
        Film("paper kites|0", "Paper Kites", null, listOf(copy(6, "480p", gb / 2)), 5),
        Film("night bus 42|2021", "Night Bus 42", 2021, listOf(copy(7, "1080p"), copy(8, "1080p"), copy(9, "720p")), 4),
        Film("a very long film title|2020", "A Very Long Film Title That Goes On For Two Lines", 2020, listOf(copy(10, "1080p")), 3),
        Film("signal fire|2018", "Signal Fire", 2018, listOf(copy(11, "720p")), 2),
        Film("salt and pepper days|2016", "Salt and Pepper Days", 2016, listOf(copy(12, "1080p")), 1),
    )

    private val shows = listOf(
        Show("river town", "River Town", (1..14).map { copy(20L + it, "1080p", gb, season = 1 + it / 8, episode = it) }, 20),
        Show("the long road", "The Long Road", (1..6).map { copy(40L + it, "720p", gb, season = 1, episode = it) }, 19),
        Show("kitchen stories", "Kitchen Stories", listOf(copy(50, null, gb, season = null, episode = 1)), 18),
    )

    private fun movies(dark: Boolean, series: Boolean) = shot(if (series) "movies_series" else "movies_films", dark) {
        Column {
            Bar("Movies", refresh = true)
            MoviesLibraryContent(
                films = films,
                shows = shows,
                series = series,
                onSeries = {},
                sort = FilmSort.RECENT,
                onSort = {},
                pictureFor = { null },
                onFilm = {},
                onShow = {},
                top = {
                    Column {
                        Text(
                            "Finding posters · 12 of 40",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        )
                        GalleryNote("Posters, ratings and details need a free TMDB key.", "Add key")
                    }
                },
                state = rememberLazyGridState(),
            )
        }
    }

    private fun moviesEmpty(dark: Boolean) = shot("movies_empty", dark) {
        Column {
            Bar("Movies", refresh = true)
            MoviesLibraryContent(
                films = emptyList(),
                shows = emptyList(),
                series = false,
                onSeries = {},
                sort = FilmSort.RECENT,
                onSort = {},
                pictureFor = { null },
                onFilm = {},
                onShow = {},
                empty = {
                    EmptyState(
                        Icons.Filled.Movie,
                        "No films in your chats yet",
                        "CloudRoll lists the videos over 40 minutes (episodes over 15) in your chats, groups and channels. " +
                            "More appear as the gallery index reads your chats.",
                    )
                },
            )
        }
    }

    // ---- Video songs ----

    private fun video(n: Long, caption: String, fileName: String, duration: Int, size: Long) =
        TgMedia(
            -2000 - n % 2, n, at(2026, 11, 20) - n.toInt() * 3_600, Kind.VIDEO,
            File(n.toInt(), size, size, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r$n", "u$n", false, true, size)),
            null, null, 1280, 720, duration, "", "", fileName, "video/mp4", size, true, caption,
        )

    private val songs = listOf(
        video(1, "Moonlit Harbor (Live) #melody @samplechannel", "", 245, 48_000_000),
        video(2, "", "Rain_Song.Full.Video.HD.mp4", 312, 96_000_000),
        video(3, "A very long song name that keeps going past the end of the card | Sample Band | Official video", "", 401, 120_000_000),
        video(4, "", "1.mp4", 188, 22_000_000),
    )

    private fun videoSongs(dark: Boolean) = shot("video_songs", dark) {
        Column {
            Bar("Video songs")
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatsChip("3 chats", selected = true) {}
            }
            VideoSongListContent(items = songs, chatTitle = { if (it % 2 == 0L) "Sample melodies" else "Weekend hits" }, onPlay = { _, _ -> })
        }
    }

    private fun videoSongsPick(dark: Boolean) = shot("video_songs_pick", dark) {
        Column {
            Bar("Video songs")
            VideoSongsPick {}
        }
    }

    // ---- Music: which chats ----

    private fun musicChooser(dark: Boolean) = shot("music_chooser", dark) {
        val picks = listOf(
            ChatPick(4, "Saved Messages", null, 12, 0),
            ChatPick(1, "Weekend hits", null, 1_240, 0),
            ChatPick(2, "Old melodies and film songs from the eighties and nineties", null, 8_412, 0),
            ChatPick(7, "Project updates", null, 0, 0, known = false),
            ChatPick(6, "Road trip mix", null, 77, 0, archived = true),
            ChatPick(8, "Book club", null, 0, 0),
            ChatPick(9, "Old group", null, 0, 0, known = false, failed = true),
        )
        Column {
            Spacer(Modifier.height(120.dp))
            Surface(shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), tonalElevation = 3.dp) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    ChatChooserContent(picks, chosen = setOf(1L, 2L), onToggle = {}, onShowAll = {}, onDone = {}, words = ChooserWords.Music)
                }
            }
        }
    }

    // ---- People ----

    private val people = listOf(
        PersonCard(1, "Friend A", 214, null),
        PersonCard(2, "Cousin B", 96, null),
        PersonCard(3, "", 61, null),
        PersonCard(4, "", 40, null),
        PersonCard(5, "Neighbour with a long name", 23, null),
        PersonCard(6, "", 12, null),
        PersonCard(7, "", 5, null),
        PersonCard(8, "", 2, null),
    )

    private fun peopleTab(dark: Boolean, on: Boolean) = shot(if (on) "people" else "people_off", dark) {
        Column {
            Bar("Gallery")
            GalleryTabs(GalleryTab.PEOPLE) {}
            PeopleContent(
                people = if (on) people else emptyList(),
                hiddenCount = if (on) 2 else 0,
                showHidden = false,
                onShowHidden = {},
                onOpen = {},
                status = {
                    PeopleStatus(
                        FaceScan.State(running = true, looked = 1_240, total = 8_512, faces = 3_406),
                        enabled = on,
                        people = if (on) 8 else 0,
                        onTurnOn = {},
                        onMobile = {},
                    )
                },
            )
        }
    }

    private fun peopleWaiting(dark: Boolean) = shot("people_waiting", dark) {
        Column(Modifier.padding(12.dp)) {
            PeopleStatus(FaceScan.State(looked = 300, total = 8_512, waiting = "Waiting for Wi-Fi"), enabled = true, people = 3, onTurnOn = {}, onMobile = {})
        }
    }

    private val keys = (1..30).map { "-3000:$it" }

    private fun person(dark: Boolean, picking: Boolean) = shot(if (picking) "person_picking" else "person", dark) {
        Column {
            if (picking) {
                PersonSelectionBar(3, onClear = {}, onRemove = {})
            } else {
                PersonTopBar(PersonCard(3, "", 61, null), 61, onBack = {}, onRename = {}, onMerge = {}, onHide = {})
            }
            PersonPhotos(
                keys = keys,
                mediaFor = { null },
                selection = if (picking) listOf(keys[1], keys[4], keys[5]) else emptyList(),
                state = rememberLazyGridState(),
                onOpen = {},
                onToggle = {},
            )
        }
    }

    // ---- The six tabs ----

    private fun homeBar(dark: Boolean) = shot("home_bar", dark) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.align(Alignment.BottomCenter)) { HomeBar(3) {} }
        }
    }

    @Test fun moviesFilmsLight() = movies(false, series = false)

    @Test fun moviesFilmsDark() = movies(true, series = false)

    @Test fun moviesSeriesLight() = movies(false, series = true)

    @Test fun moviesSeriesDark() = movies(true, series = true)

    @Test fun moviesEmptyLight() = moviesEmpty(false)

    @Test fun moviesEmptyDark() = moviesEmpty(true)

    @Test fun videoSongsLight() = videoSongs(false)

    @Test fun videoSongsDark() = videoSongs(true)

    @Test fun videoSongsPickLight() = videoSongsPick(false)

    @Test fun videoSongsPickDark() = videoSongsPick(true)

    @Test fun musicChooserLight() = musicChooser(false)

    @Test fun musicChooserDark() = musicChooser(true)

    @Test fun peopleLight() = peopleTab(false, on = true)

    @Test fun peopleDark() = peopleTab(true, on = true)

    @Test fun peopleOffLight() = peopleTab(false, on = false)

    @Test fun peopleOffDark() = peopleTab(true, on = false)

    @Test fun peopleWaitingLight() = peopleWaiting(false)

    @Test fun peopleWaitingDark() = peopleWaiting(true)

    @Test fun personLight() = person(false, picking = false)

    @Test fun personDark() = person(true, picking = false)

    @Test fun personPickingLight() = person(false, picking = true)

    @Test fun personPickingDark() = person(true, picking = true)

    @Test fun homeBarLight() = homeBar(false)

    @Test fun homeBarDark() = homeBar(true)
}
