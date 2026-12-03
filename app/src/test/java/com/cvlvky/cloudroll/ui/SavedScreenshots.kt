package com.cvlvky.cloudroll.ui

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import com.cvlvky.cloudroll.saved.Category
import com.cvlvky.cloudroll.saved.Folder
import com.cvlvky.cloudroll.saved.Folders
import com.cvlvky.cloudroll.saved.SavedData
import com.cvlvky.cloudroll.saved.SavedItem
import com.cvlvky.cloudroll.saved.Tags
import com.cvlvky.cloudroll.transfer.SaveEngine
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Phone-size screenshots of the Saved tab and Download from links, light and dark, from made-up
 * files. Thumbnails show as kind icons here (no Telegram). Written to app/build/outputs/roborazzi.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = Application::class)
class SavedScreenshots {
    private val today = LocalDate.of(2026, 12, 3)

    private fun at(y: Int, m: Int, d: Int, h: Int = 12): Int = LocalDateTime.of(y, m, d, h, 0).toEpochSecond(ZoneOffset.UTC).toInt()

    private fun item(id: Long, name: String, size: Long, kind: String = "file", date: Int = at(2026, 11, 20), text: String = "", origin: String = "", originId: Long = 0, url: String = "", duration: Int = 0) =
        SavedItem(id shl 20, date, kind, Category.of(kind, "", name), "", name, size, duration, origin, originId, text, url)

    private val items = listOf(
        item(1, "Site plan rev C.pdf", 2_400_000, date = at(2026, 12, 3, 9), text = "#site #drawings", origin = "Sample Projects", originId = -1),
        item(2, "", 1_800_000, kind = "photo", date = at(2026, 12, 2), text = "Column shuttering #site"),
        item(3, "Sample.Film.2026.mkv", 1_900_000_000, date = at(2026, 11, 30), origin = "Sample Movies", originId = -2, duration = 7_210),
        item(4, "Sample.Film.2026.mkv", 1_900_000_000, date = at(2026, 11, 2), origin = "Sample Movies", originId = -2, duration = 7_210),
        item(5, "Concrete mix design.xlsx", 380_000, date = at(2026, 11, 28)),
        item(6, "", 0, kind = "link", date = at(2026, 11, 27), text = "Steel rate list", url = "https://www.example.com/rates"),
        item(7, "Evening walk.mp3", 6_200_000, kind = "audio", date = at(2026, 11, 25), duration = 245),
        item(8, "Tools.apk", 48_000_000, date = at(2026, 11, 18), origin = "Sample Apps", originId = -3),
        item(9, "Old drawings.zip", 220_000_000, date = at(2025, 10, 9)),
        item(10, "", 0, kind = "voice", date = at(2026, 11, 22), duration = 42),
        item(11, "IMG_2041.HEIC", 3_100_000, date = at(2026, 11, 21), text = "#site"),
        item(12, "Sample.Show.S01E01.mp4", 640_000_000, kind = "video", date = at(2026, 11, 19), origin = "Sample Movies", originId = -2, duration = 2_640),
    )

    private val data = SavedData(
        items = items,
        placed = mapOf((1L shl 20) to 1L, (5L shl 20) to 1L, (3L shl 20) to 2L, (12L shl 20) to 2L, (9L shl 20) to Folders.TRASH),
        folders = listOf(Folder(1, "Work", 2, 2_780_000), Folder(2, "Films and shows", 2, 2_540_000_000), Folder(3, "Bills 2026", 0, 0)),
        tags = items.associate { it.msgId to Tags.of(it.text) }.filterValues { it.isNotEmpty() },
    )

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        captureRoboImage("build/outputs/roborazzi/$name.png") {
            PreviewTheme(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Bar(title: String, back: Boolean, sub: String? = null) {
        TopAppBar(
            navigationIcon = { if (back) IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = {
                Column {
                    Text(title)
                    if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            actions = {
                IconButton(onClick = {}) { Icon(Icons.Filled.Search, "Search") }
                if (!back) IconButton(onClick = {}) { Icon(Icons.Filled.Link, "Download from links") }
                IconButton(onClick = {}) { Icon(Icons.Filled.MoreVert, "More") }
            },
        )
    }

    private fun home(dark: Boolean) = shot(if (dark) "saved_home_dark" else "saved_home_light", dark) {
        Column {
            Bar("Saved", back = false)
            SavedHomeContent(
                home = savedHomeOf(data),
                status = { SavedStatusLine(loading = false, read = 1_200, error = null) },
                onOpen = {},
                onFolderMenu = {},
                onNewFolder = {},
                onUpload = {},
                onLinks = {},
            )
        }
    }

    private fun list(dark: Boolean, grid: Boolean) = shot(
        when {
            grid && dark -> "saved_grid_dark"
            grid -> "saved_grid_light"
            dark -> "saved_list_selecting_dark"
            else -> "saved_list_selecting_light"
        },
        dark,
    ) {
        Column {
            Bar("All files", back = true, sub = "11 files · 4.3 GB")
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = true, onClick = {}, label = { Text("All") }) }
                listOf("Photos", "Videos", "Documents", "Music").forEach { k -> item { FilterChip(selected = false, onClick = {}, label = { Text(k) }) } }
            }
            SavedListContent(
                items = items.filter { data.placed[it.msgId] != Folders.TRASH },
                grid = grid,
                selection = if (grid) emptySet() else setOf(1L shl 20, 5L shl 20),
                pictureFor = { null },
                zone = ZoneOffset.UTC,
                today = today,
                onClick = {},
                onLongClick = {},
            )
        }
    }

    private fun duplicates(dark: Boolean) = shot(if (dark) "saved_duplicates_dark" else "saved_duplicates_light", dark) {
        Column {
            Bar("Duplicates", back = true, sub = "2 files · 3.54 GB")
            val dupes = com.cvlvky.cloudroll.saved.SavedOrder.duplicates(items)
            SavedListContent(
                items = dupes.flatten(),
                grid = false,
                selection = emptySet(),
                pictureFor = { null },
                zone = ZoneOffset.UTC,
                today = today,
                onClick = {},
                onLongClick = {},
                groups = dupes,
            )
        }
    }

    private fun trash(dark: Boolean) = shot(if (dark) "saved_trash_dark" else "saved_trash_light", dark) {
        Column {
            Bar("Trash", back = true, sub = "1 file · 209.8 MB")
            SavedListContent(
                items = items.filter { data.placed[it.msgId] == Folders.TRASH },
                grid = false,
                selection = emptySet(),
                pictureFor = { null },
                zone = ZoneOffset.UTC,
                today = today,
                onClick = {},
                onLongClick = {},
                top = { GalleryNote("Files in the Trash are still in Saved Messages. Delete forever removes them from Telegram on all your devices.") },
            )
        }
    }

    private fun move(dark: Boolean) = shot(if (dark) "saved_move_dark" else "saved_move_light", dark) {
        Column {
            Spacer(Modifier.height(300.dp))
            Surface(shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), tonalElevation = 3.dp) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    FolderPickerContent(data.folders, current = 1, count = 3, onPick = {}, onNew = {})
                }
            }
        }
    }

    private fun downloads(dark: Boolean) = shot(if (dark) "downloads_dark" else "downloads_light", dark) {
        Column {
            Bar("Download from links", back = true)
            DownloadsContent(
                text = "https://t.me/samplechannel/120\nhttps://t.me/samplechannel/121\nhttps://t.me/samplechannel/122",
                onText = {},
                range = false,
                onRange = {},
                onPaste = {},
                finding = false,
                progress = "",
                onFind = {},
                found = FoundSummary(2, listOf("Sample.Film.2026.mkv" to 2), 3_800_000_000, 1, listOf("Couldn't open https://t.me/samplechannel/122")),
                onDownload = {},
                wifiOnly = true,
                onWifiOnly = {},
                join = true,
                onJoin = {},
                save = SaveEngine.State(running = true, done = 1, total = 3, currentName = "Sample.Film.2026.mkv · part 1 of 2", currentPct = 37),
                onStop = {},
                results = listOf(
                    SaveEngine.Result("Site plan rev C.pdf", 1, "content://sample/1", "application/pdf"),
                    SaveEngine.Result("Tools.apk", 0, null, "", "Saved before"),
                    SaveEngine.Result("clip.mp4", -1, null, "video/mp4", "It didn't download"),
                ),
                onOpen = {},
                onClearResults = {},
            )
        }
    }

    @Test fun homeLight() = home(false)

    @Test fun homeDark() = home(true)

    @Test fun listLight() = list(false, grid = false)

    @Test fun listDark() = list(true, grid = false)

    @Test fun gridLight() = list(false, grid = true)

    @Test fun gridDark() = list(true, grid = true)

    @Test fun duplicatesLight() = duplicates(false)

    @Test fun duplicatesDark() = duplicates(true)

    @Test fun trashLight() = trash(false)

    @Test fun trashDark() = trash(true)

    @Test fun moveLight() = move(false)

    @Test fun moveDark() = move(true)

    @Test fun downloadsLight() = downloads(false)

    @Test fun downloadsDark() = downloads(true)
}
