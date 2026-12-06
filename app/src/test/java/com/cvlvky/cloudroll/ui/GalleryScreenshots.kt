package com.cvlvky.cloudroll.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cvlvky.cloudroll.gallery.GType
import com.cvlvky.cloudroll.gallery.GridLayout
import com.cvlvky.cloudroll.gallery.Group
import com.cvlvky.cloudroll.gallery.IndexRow
import com.cvlvky.cloudroll.gallery.IndexSync
import com.cvlvky.cloudroll.gallery.RowSet
import com.cvlvky.cloudroll.gallery.Sort
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/**
 * Phone-size screenshots of the new gallery screens in light and dark, drawn from made-up rows.
 * Pictures stay grey here (no Telegram), so these check layout, text and badges.
 * They are written to app/build/outputs/roborazzi.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = Application::class)
class GalleryScreenshots {
    private val today = LocalDate.of(2026, 12, 2)

    private fun at(y: Int, m: Int, d: Int, h: Int = 12): Int = LocalDateTime.of(y, m, d, h, 0).toEpochSecond(ZoneOffset.UTC).toInt()

    private fun fakeRows(videos: Boolean): RowSet {
        val days = listOf(at(2026, 12, 2), at(2026, 12, 1), at(2026, 11, 29), at(2026, 11, 2), at(2026, 10, 14))
        val counts = listOf(7, 5, 9, 6, 8)
        val out = ArrayList<IndexRow>()
        var msg = 1000L
        days.forEachIndexed { d, date ->
            repeat(counts[d]) { k ->
                val n = out.size
                val row = if (videos) {
                    when (n % 4) {
                        0 -> IndexRow(n % 5 + 1L, msg, date - k, GType.VIDEO, size = 40_000_000, duration = 42 + n * 13)
                        1 -> IndexRow(n % 5 + 1L, msg, date - k, GType.VIDEO_FILE, size = 1_400_000_000, duration = 7_800, format = "mkv")
                        2 -> IndexRow(n % 5 + 1L, msg, date - k, GType.VIDEO, size = 3_000_000, duration = 9)
                        else -> IndexRow(n % 5 + 1L, msg, date - k, GType.VIDEO_FILE, size = 250_000_000, duration = 0, format = "mov")
                    }
                } else {
                    when (n % 7) {
                        2 -> IndexRow(n % 5 + 1L, msg, date - k, GType.IMAGE_FILE, size = 3_200_000, format = "heic")
                        4 -> IndexRow(n % 5 + 1L, msg, date - k, GType.IMAGE_FILE, size = 24_000_000, format = "dng")
                        5 -> IndexRow(n % 5 + 1L, msg, date - k, GType.IMAGE_FILE, size = 14_000_000, format = "jxl")
                        6 -> IndexRow(n % 5 + 1L, msg, date - k, GType.IMAGE_FILE, size = 900_000, format = "png")
                        else -> IndexRow(n % 5 + 1L, msg, date - k, GType.PHOTO, size = 250_000)
                    }
                }
                out += row
                msg++
            }
        }
        return RowSet.of(out)
    }

    private val chips = listOf(
        ChatChipData(1, "Family trip", null),
        ChatChipData(2, "Movie posters", null),
        ChatChipData(3, "Site photos", null),
        ChatChipData(4, "Weekend cricket", null),
    )

    private val status = IndexSync.Status(photos = 12_480, videos = 1_302, oldest = at(2023, 3, 10), running = true)

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun TopBar(title: String) {
        TopAppBar(
            title = { Text(title) },
            actions = {
                IconButton(onClick = {}) { Icon(Icons.Filled.Search, "Search") }
                IconButton(onClick = {}) { Icon(Icons.Filled.Tune, "Sort and view") }
                IconButton(onClick = {}) { Icon(Icons.Filled.Settings, "Settings") }
            },
        )
    }

    private fun shot(name: String, dark: Boolean, amoled: Boolean = false, content: @Composable () -> Unit) {
        captureRoboImage("build/outputs/roborazzi/$name.png") {
            PreviewTheme(dark, amoled) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
    }

    private fun photos(dark: Boolean, amoled: Boolean = false) =
        shot(if (amoled) "gallery_photos_amoled" else if (dark) "gallery_photos_dark" else "gallery_photos_light", dark, amoled) {
        val rows = fakeRows(videos = false)
        val layout = GridLayout.build(rows, Group.DAY, ZoneOffset.UTC, today, Locale.UK)
        val onThisDay = RowSet.of(
            listOf(
                IndexRow(1, 1, at(2025, 12, 2), GType.PHOTO),
                IndexRow(2, 2, at(2024, 12, 2), GType.PHOTO),
                IndexRow(3, 3, at(2023, 12, 2), GType.PHOTO),
                IndexRow(4, 4, at(2022, 12, 2), GType.PHOTO),
            ),
        )
        Column {
            TopBar("Gallery")
            GalleryTabs(GalleryTab.PHOTOS) {}
            ChatStrip(chips, selected = null, chosenCount = 0, onSelect = {}, onChoose = {})
            IndexGridContent(
                rows = rows,
                layout = layout,
                columns = 4,
                state = rememberLazyGridState(),
                selection = null,
                starred = setOf(rows.key(1), rows.key(9)),
                showChat = false,
                mediaFor = { null },
                chatTitle = { "Chat" },
                chatInfo = { null },
                onOpen = {},
                onToggle = {},
                onHeader = {},
                lead = { OnThisDayRow(onThisDay, today, { null }) {} },
                footer = { IndexStatusLine(status) },
            )
        }
    }

    private fun videosSelecting(dark: Boolean) = shot(if (dark) "gallery_videos_selecting_dark" else "gallery_videos_selecting_light", dark) {
        val rows = fakeRows(videos = true)
        val layout = GridLayout.build(rows, Group.MONTH, ZoneOffset.UTC, today, Locale.UK)
        val chosen = setOf(rows.key(0), rows.key(1), rows.key(2), rows.key(7))
        Column {
            IndexSelectionBarPreview(chosen.size)
            GalleryTabs(GalleryTab.VIDEOS) {}
            ChatStrip(chips, selected = 2L, chosenCount = 3, onSelect = {}, onChoose = {})
            IndexGridContent(
                rows = rows,
                layout = layout,
                columns = 3,
                state = rememberLazyGridState(),
                selection = chosen,
                starred = emptySet(),
                showChat = true,
                mediaFor = { null },
                chatTitle = { id -> chips.firstOrNull { it.chatId == id }?.title ?: "Saved Messages" },
                chatInfo = { null },
                onOpen = {},
                onToggle = {},
                onHeader = {},
                lead = { GalleryNote("This order covers the 13,782 items indexed so far.", "Index everything") },
                footer = { IndexStatusLine(status.copy(running = false, paused = "Older photos are indexed on Wi-Fi, or when you scroll to the end.")) },
            )
        }
    }

    private fun albums(dark: Boolean) = shot(if (dark) "gallery_albums_dark" else "gallery_albums_light", dark) {
        val list = listOf(
            AlbumData(1, "Family trip", null, 1_240, 85, at(2026, 12, 2), 1, 1),
            AlbumData(2, "Movie posters and trailers from the weekend channel", null, 8_412, 960, at(2026, 12, 1), 2, 2),
            AlbumData(3, "Site photos", null, 3_015, 0, at(2026, 11, 30), 3, 3),
            AlbumData(4, "Weekend cricket", null, 77, 12, at(2026, 11, 2), 4, 4),
            AlbumData(5, "Saved Messages", null, 1, 0, at(2026, 10, 1), 5, 5),
            AlbumData(6, "Recipes", null, 0, 23, at(2026, 9, 9), 6, 6),
        )
        Column {
            TopBar("Gallery")
            GalleryTabs(GalleryTab.ALBUMS) {}
            AlbumsContent(list, sort = 0, onSort = {}, coverFor = { null }, onOpen = {}, footer = { IndexStatusLine(status.copy(running = false, complete = true)) })
        }
    }

    private fun options(dark: Boolean) = shot(if (dark) "gallery_options_dark" else "gallery_options_light", dark) {
        Column {
            Spacer(Modifier.height(220.dp))
            Surface(shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), tonalElevation = 3.dp) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    GalleryOptionsContent(GalleryOptions(sort = Sort.NEWEST, group = Group.DAY, originals = true, chatBadges = false, columns = 4), videos = true) {}
                }
            }
        }
    }

    private fun chooser(dark: Boolean) = shot(if (dark) "gallery_chooser_dark" else "gallery_chooser_light", dark) {
        val picks = listOf(
            ChatPick(4, "Saved Messages", null, 1, 0),
            ChatPick(1, "Family trip", null, 1_240, 85),
            ChatPick(2, "Movie posters and trailers from the weekend channel", null, 8_412, 960),
            ChatPick(7, "Project updates", null, 0, 0, known = false),
            ChatPick(6, "Weekend cricket", null, 77, 12, archived = true),
            ChatPick(8, "Book club", null, 0, 0),
            ChatPick(9, "Old group", null, 0, 0, known = false, failed = true),
            ChatPick(3, "Recipes", null, 0, 23),
            ChatPick(5, "Site photos", null, 3_015, 0),
        )
        Column {
            Spacer(Modifier.height(120.dp))
            Surface(shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), tonalElevation = 3.dp) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    ChatChooserContent(picks, chosen = setOf(2L, 4L), onToggle = {}, onShowAll = {}, onDone = {})
                }
            }
        }
    }

    @Test fun photosLight() = photos(false)

    @Test fun photosDark() = photos(true)
    @Test fun photosAmoled() = photos(true, amoled = true)

    @Test fun videosSelectingLight() = videosSelecting(false)

    @Test fun videosSelectingDark() = videosSelecting(true)

    @Test fun albumsLight() = albums(false)

    @Test fun albumsDark() = albums(true)

    @Test fun optionsLight() = options(false)

    @Test fun optionsDark() = options(true)

    @Test fun chooserLight() = chooser(false)

    @Test fun chooserDark() = chooser(true)
}

/** The selection bar's look, without the actions that need Telegram. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IndexSelectionBarPreview(count: Int) {
    TopAppBar(
        colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        navigationIcon = { IconButton(onClick = {}) { Icon(Icons.Filled.Close, "Clear selection") } },
        title = { Text("$count selected") },
        actions = {
            IconButton(onClick = {}) { Icon(Icons.Filled.SelectAll, "Select all") }
            IconButton(onClick = {}) { Icon(Icons.Filled.StarBorder, "Star") }
            IconButton(onClick = {}) { Icon(Icons.Filled.Download, "Save to phone") }
            IconButton(onClick = {}) { Icon(Icons.Filled.Share, "Share") }
        },
    )
}
