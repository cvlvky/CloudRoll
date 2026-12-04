package com.cvlvky.cloudroll.ui

import android.app.Application
import androidx.media3.common.C
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.media3.common.Format
import com.cvlvky.cloudroll.movies.FilmCopy
import com.cvlvky.cloudroll.movies.Show
import com.cvlvky.cloudroll.movies.TgMovies
import com.cvlvky.cloudroll.player.AudioFx
import com.cvlvky.cloudroll.update.UpdateMirror
import com.cvlvky.cloudroll.widget.Widgets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** The small rules behind the new video, music, photo and update features, with made-up values. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class NewFeaturesLogicTest {

    @Test
    fun languageAndTrackNames() {
        assertEquals("Tamil", languageName("ta"))
        assertEquals("Malayalam", languageName("mal"))
        assertEquals("", languageName("und"))
        assertEquals("", languageName(null))
        assertEquals("5.1", channelsName(6))
        assertEquals("Stereo", channelsName(2))
        assertEquals("", channelsName(Format.NO_VALUE))
        val tamil = Format.Builder().setLanguage("ta").setChannelCount(6).setSampleMimeType("audio/ac3").build()
        assertEquals("Tamil · 5.1 · Dolby Digital", trackLabel(tamil, 1, audio = true))
        val bare = Format.Builder().setSampleMimeType("audio/mp4a-latm").setChannelCount(2).build()
        assertEquals("Track 2 · Stereo · AAC", trackLabel(bare, 2, audio = true))
        val forced = Format.Builder().setLanguage("en").setSampleMimeType("application/x-subrip").setSelectionFlags(C.SELECTION_FLAG_FORCED).build()
        assertEquals("English · SRT · forced", trackLabel(forced, 1, audio = false))
        assertEquals("DTS", codecName("audio/vnd.dts"))
    }

    @Test
    fun equalizerLabelsAndSavedLevels() {
        assertEquals("60 Hz", hzLabel(60))
        assertEquals("1 kHz", hzLabel(1000))
        assertEquals("3.6 kHz", hzLabel(3600))
        assertEquals(listOf(300, 0, -200, 0, 0), AudioFx.levelsOf("300, 0,-200", 5))
        assertEquals(listOf(0, 0), AudioFx.levelsOf("", 2))
    }

    @Test
    fun cropBoxesForRatios() {
        // A 4:3 photo cropped square keeps the middle three quarters of its width.
        val sq = CropBox.ofRatio(1f, 4f / 3f)
        assertEquals(0.125f, sq.l, 0.001f)
        assertEquals(0.875f, sq.r, 0.001f)
        assertEquals(0f, sq.t, 0.001f)
        // A 4:3 photo cropped 16:9 keeps the full width and less height.
        val wide = CropBox.ofRatio(16f / 9f, 4f / 3f)
        assertEquals(0f, wide.l, 0.001f)
        assertEquals(0.75f, wide.h, 0.001f)
        assertEquals(CropBox(), CropBox.ofRatio(0f, 1.5f))
    }

    @Test
    fun noColourChangeIsTheIdentity() {
        val m = colourMatrix(Edits())
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f), m, 0.0001f)
        val brighter = colourMatrix(Edits(brightness = 1f))
        assertEquals(80f, brighter[4], 0.001f)
    }

    @Test
    fun updateCopiesByFileName() {
        assertEquals(26, UpdateMirror.buildOf("CloudRoll-1.0.26.apk"))
        assertEquals(130, UpdateMirror.buildOf("cloudroll-1.0.130.APK"))
        assertNull(UpdateMirror.buildOf("CloudRoll-1.0.26.apk.zip"))
        assertNull(UpdateMirror.buildOf("other.apk"))
    }

    @Test
    fun widgetYearsAgo() {
        val today = LocalDate.of(2026, 12, 4)
        fun at(y: Int) = LocalDate.of(y, 12, 4).atStartOfDay(ZoneId.systemDefault()).plusHours(12).toEpochSecond().toInt()
        assertEquals("3 years ago", Widgets.yearsAgo(at(2023), today))
        assertEquals("1 year ago", Widgets.yearsAgo(at(2025), today))
        assertEquals("This year", Widgets.yearsAgo(at(2026), today))
    }

    private fun ep(chat: Long, msg: Long, s: Int?, e: Int?) = FilmCopy(chat, msg, msg.toInt(), 1L shl 30, 2_700, "1080p", s, e)

    @Test
    fun upNextIsTheNextEpisodeInTheSameChat() {
        val show = Show(
            "river town", "River Town",
            listOf(ep(1, 1, 1, 1), ep(1, 2, 1, 2), ep(1, 3, 1, 3), ep(2, 9, 1, 2), ep(1, 4, 2, 1)),
            4,
        )
        assertEquals("1:2", TgMovies.nextEpisode(show, show.episodes[0], emptySet())?.key)
        // Episode 2 already watched: on to 3.
        assertEquals("1:3", TgMovies.nextEpisode(show, show.episodes[0], setOf("1:2"))?.key)
        // The end of season 1 goes on to season 2.
        assertEquals("1:4", TgMovies.nextEpisode(show, show.episodes[2], emptySet())?.key)
        assertNull(TgMovies.nextEpisode(show, show.episodes[4], emptySet()))
        // Another chat's copy (another language) stays separate.
        assertNull(TgMovies.nextEpisode(show, show.episodes[3], emptySet()))
        assertEquals("S2 E1", TgMovies.episodeLabel(show.episodes[4]))
    }
}
