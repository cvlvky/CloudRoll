package com.cvlvky.cloudroll.ui

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VolumeUp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cvlvky.cloudroll.data.Playlist
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.faces.Person
import com.cvlvky.cloudroll.music.Song
import com.cvlvky.cloudroll.music.SongGroupRow
import com.cvlvky.cloudroll.player.AudioFx
import com.cvlvky.cloudroll.player.QueueEntry
import com.cvlvky.cloudroll.tg.ChatInfo
import com.cvlvky.cloudroll.tg.ChatKind
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.widget.Widgets
import com.github.takahirom.roborazzi.captureRoboImage
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.FileOutputStream

/**
 * Phone-size screenshots of the new screens in light and dark, from made-up songs, chats, people and
 * a drawn picture: Sound, Up next, Artists, Albums, Playlists, Now playing, sound and subtitles, the
 * video touch feedback and Up next card, the TV controls, the photo editor, Send to a chat, the
 * photo bar with people, the new settings and the home-screen widget.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = Application::class)
class NewScreensScreenshots {

    @Before
    fun setUp() {
        Prefs.init(ApplicationProvider.getApplicationContext())
    }

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        captureRoboImage("build/outputs/roborazzi/${name}_${if (dark) "dark" else "light"}.png") {
            PreviewTheme(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
    }

    private fun video(n: Long, name: String, duration: Int) = TgMedia(
        -5000, n, 1_764_000_000 + n.toInt(), Kind.VIDEO,
        File(n.toInt(), 900_000_000, 900_000_000, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r$n", "u$n", false, true, 900_000_000)),
        null, null, 1920, 1080, duration, "", "", name, "video/x-matroska", 900_000_000, true, "",
    )

    private fun photo(n: Long) = TgMedia(
        -5100, n, 1_764_000_000, Kind.PHOTO,
        File(n.toInt(), 300_000, 300_000, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("p$n", "pu$n", false, true, 300_000)),
        null, null, 1280, 960, 0, "", "", "", "image/jpeg", 300_000, true, "Site visit, block B",
    )

    // ---- Music ----

    private val layout = AudioFx.Layout(
        5,
        listOf(60, 230, 910, 3600, 14000),
        -1500,
        1500,
        listOf("Normal", "Classical", "Dance", "Flat", "Folk", "Heavy Metal", "Hip Hop", "Jazz", "Pop", "Rock"),
    )

    private fun equalizer(dark: Boolean) = shot("music_sound", dark) {
        EqualizerContent(
            layout = layout, on = true, preset = -1, levels = listOf(300, 100, -200, 400, 600), bass = 400, loud = 200,
            skip = false, fade = true, even = true, systemPanel = true,
            onBack = {}, onOn = {}, onPreset = {}, onCustom = {}, onLevel = { _, _ -> }, onLevelsDone = {},
            onBass = {}, onLoud = {}, onSkip = {}, onFade = {}, onEven = {}, onSystemPanel = {},
        )
    }

    private fun queue(dark: Boolean) = shot("music_queue", dark) {
        val titles = listOf("Morning Raga", "Harbor Lights", "Paper Boats", "A Very Long Song Title That Keeps Going Past The Edge", "Rain Dance", "Quiet Valley", "Night Bus", "Salt and Pepper")
        QueueContent(
            queue = titles.mapIndexed { i, t -> QueueEntry(i, "1:$i", t, if (i % 3 == 0) "" else "Sample Band", i == 2) },
            shuffle = false, count = titles.size, currentIndex = 2,
            onBack = {}, onPlay = {}, onMove = { _, _ -> }, onRemove = {},
        )
    }

    private fun song(n: Long) = Song(-6000, n, n.toInt(), "Song $n", "Artist", 200)

    private fun artists(dark: Boolean) = shot("music_artists", dark) {
        SongGroupRows(
            list = listOf("Sample Singer" to 42, "Other Voice" to 17, "The Harbor Band" to 9, "A Long Artist Name With Many Words In It" to 3, "Solo" to 1)
                .mapIndexed { i, (n, c) -> SongGroupRow(n, c, song(i.toLong())) },
            artists = true, note = null, syncing = false, coverOf = { null }, onOpen = {}, onLookAgain = {},
        )
    }

    private fun albums(dark: Boolean) = shot("music_albums", dark) {
        SongGroupRows(
            list = listOf("Blue Sky" to 12, "Festival Songs" to 8, "Sample Chat · 4 Mar 2025" to 5, "Hits (2)" to 2).mapIndexed { i, (n, c) -> SongGroupRow(n, c, song(i.toLong())) },
            artists = false, note = "Reading album names from your songs on Wi-Fi… 120 to go", syncing = false, coverOf = { null }, onOpen = {}, onLookAgain = {},
        )
    }

    private fun playlists(dark: Boolean) = shot("music_playlists", dark) {
        PlaylistRows(listOf(Playlist(1, "Road trip", 24, 0), Playlist(2, "Evening", 1, 0), Playlist(3, "Workout mix", 0, 0)), onNew = {}, onOpen = {})
    }

    private fun nowPlaying(dark: Boolean) = shot("music_now_playing", dark) { PlayerScreen() }

    // ---- Video ----

    private fun tracks(dark: Boolean) = shot("video_tracks", dark) {
        Column(Modifier.fillMaxSize()) {
            TrackSheetBody(
                audio = listOf(
                    TrackChoice("Tamil · 5.1 · Dolby Digital", null, true, true) {},
                    TrackChoice("Malayalam · Stereo · AAC", null, false, true) {},
                    TrackChoice("English · 5.1 · DTS", "Can't play on this phone", false, false) {},
                ),
                text = listOf(TrackChoice("English · SRT", null, false, true) {}, TrackChoice("Tamil · SSA · forced", null, false, true) {}),
                textOff = true, subSize = 1, subBox = true,
                onTextOff = {}, onFindFiles = {}, onSubSize = {}, onSubBox = {},
            )
        }
    }

    private fun overlays(dark: Boolean) = shot("video_overlays", dark) {
        val hud = VideoHud().apply {
            show(Icons.Filled.VolumeUp, "Boost 140%", 1f)
            skip = 20
            skipAt = 1L
            fast = true
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            VideoHudOverlay(hud, always = true)
            UpNextCard(
                next = video(2, "River.Town.S01E05.1080p.WEB-DL.mkv", 2_700),
                secondsLeft = 12,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 96.dp),
                onPlay = {},
                onDismiss = {},
            )
        }
    }

    private fun cast(dark: Boolean) = shot("video_cast", dark) {
        CastOverlayContent(
            m = video(3, "Orbit.City.2023.1080p.mkv", 8_400),
            title = "Orbit City", device = "Living room TV", position = 3_731_000, duration = 8_400_000, playing = true,
            onDragging = {}, onSeek = {}, onBack10 = {}, onForward10 = {}, onToggle = {}, onStop = {},
        )
    }

    // ---- Photos ----

    /** A made-up picture: a sky-to-sand gradient with a dark box, like a signboard. */
    private fun picture(): Bitmap {
        val b = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, 0f, 600f, 0xFF5DA9E9.toInt(), 0xFFE9C46A.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 800f, 600f, p)
        p.shader = null
        p.color = 0xFF264653.toInt()
        c.drawRect(220f, 180f, 580f, 360f, p)
        return b
    }

    private fun editor(dark: Boolean, adjust: Boolean) = shot(if (adjust) "photo_editor_adjust" else "photo_editor_crop", dark) {
        EditorContent(
            img = picture().asImageBitmap(),
            failed = false,
            edits = Edits(crop = CropBox(0.12f, 0.1f, 0.9f, 0.85f), brightness = if (adjust) 0.3f else 0f, contrast = if (adjust) 0.2f else 0f),
            tool = if (adjust) EditTool.ADJUST else EditTool.CROP,
            aspect = 0, busy = false, canAct = true,
            onBack = {}, onReset = {}, onSave = {}, onSend = {}, onEdits = {}, onTool = {}, onAspect = {},
        )
    }

    private fun chat(id: Long, title: String, kind: ChatKind, order: Long) = ChatInfo(id, title, kind, 0, null, null, order, false, 0)

    private fun sendSheet(dark: Boolean) = shot("send_to_chat", dark) {
        ChatPickerBody(
            title = "Send 3 to a chat",
            list = listOf(
                chat(1, "Family", ChatKind.GROUP, 9),
                chat(2, "Site team", ChatKind.GROUP, 8),
                chat(3, "Sample Friend", ChatKind.PRIVATE, 7),
                chat(4, "Project photos", ChatKind.GROUP, 6),
                chat(5, "Sample News", ChatKind.CHANNEL, 5),
            ),
            query = "", onQuery = {}, copyOption = true, asCopy = false, onAsCopy = {},
            titleOf = { it.title },
        ) {}
    }

    private fun photoBar(dark: Boolean) = shot("photo_bar_people", dark) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).padding(6.dp)) {
                PeopleChipRow(listOf(Person(1, "Sample Person", false, 40, 0), Person(2, "", false, 6, 0), Person(3, "Another Name", false, 3, 0))) {}
                PhotoActions(photo(1), onSend = {})
            }
        }
    }

    // ---- Settings ----

    private fun settings(dark: Boolean) = shot("settings_new", dark) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            VideoSettings(
                audioLang = "ta", subLang = "", subSize = 1, gestures = true, seekStep = 10, autoRotate = true, backgroundAudio = false, ffmpeg = true,
                onAudio = {}, onSub = {}, onSubSize = {}, onStep = {},
            )
            PhotoSearchSettings(on = true, line = "1,240 of 8,512 photos read.", onToggle = {}, onDelete = {})
        }
    }

    // ---- The home-screen widget (drawn as Android draws a widget) ----

    private fun widget(dark: Boolean) {
        val base = ApplicationProvider.getApplicationContext<Application>()
        val conf = Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        }
        val ctx = base.createConfigurationContext(conf)
        val parent = FrameLayout(ctx)
        val v = runCatching { Widgets.views(ctx, 1, picture(), "On this day", "3 years ago · Family", null).apply(ctx, parent) }.getOrElse {
            // Where the test sandbox can't run RemoteViews, the same layout is filled in by hand.
            android.view.LayoutInflater.from(ctx).inflate(com.cvlvky.cloudroll.R.layout.widget_on_this_day, parent, false).also { w ->
                w.findViewById<android.widget.ImageView>(com.cvlvky.cloudroll.R.id.widget_photo).setImageBitmap(picture())
                w.findViewById<android.widget.TextView>(com.cvlvky.cloudroll.R.id.widget_title).text = "On this day"
                w.findViewById<android.widget.TextView>(com.cvlvky.cloudroll.R.id.widget_subtitle).text = "3 years ago · Family"
            }
        }
        val px = (180 * ctx.resources.displayMetrics.density).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, px, px)
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(if (dark) 0xFF101318.toInt() else 0xFFF8F9FF.toInt())
        v.draw(canvas)
        java.io.File("build/outputs/roborazzi").mkdirs()
        FileOutputStream("build/outputs/roborazzi/widget_on_this_day_${if (dark) "dark" else "light"}.png").use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun soundLight() = equalizer(false)

    @Test fun soundDark() = equalizer(true)

    @Test fun queueLight() = queue(false)

    @Test fun queueDark() = queue(true)

    @Test fun artistsLight() = artists(false)

    @Test fun artistsDark() = artists(true)

    @Test fun albumsLight() = albums(false)

    @Test fun albumsDark() = albums(true)

    @Test fun playlistsLight() = playlists(false)

    @Test fun playlistsDark() = playlists(true)

    @Test fun nowPlayingLight() = nowPlaying(false)

    @Test fun nowPlayingDark() = nowPlaying(true)

    @Test fun tracksLight() = tracks(false)

    @Test fun tracksDark() = tracks(true)

    @Test fun overlaysLight() = overlays(false)

    @Test fun overlaysDark() = overlays(true)

    @Test fun castLight() = cast(false)

    @Test fun castDark() = cast(true)

    @Test fun editorCropLight() = editor(false, adjust = false)

    @Test fun editorCropDark() = editor(true, adjust = false)

    @Test fun editorAdjustLight() = editor(false, adjust = true)

    @Test fun editorAdjustDark() = editor(true, adjust = true)

    @Test fun sendLight() = sendSheet(false)

    @Test fun sendDark() = sendSheet(true)

    @Test fun photoBarLight() = photoBar(false)

    @Test fun photoBarDark() = photoBar(true)

    @Test fun settingsLight() = settings(false)

    @Test fun settingsDark() = settings(true)

    @Test fun widgetLight() = widget(false)

    @Test fun widgetDark() = widget(true)
}
