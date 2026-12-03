package com.cvlvky.cloudroll.ui

import com.cvlvky.cloudroll.gallery.KindCount
import com.cvlvky.cloudroll.movies.FilmLibrary
import com.cvlvky.cloudroll.movies.FilmRow
import com.cvlvky.cloudroll.tg.ChatInfo
import com.cvlvky.cloudroll.tg.ChatKind
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * How long the new lists take with many made-up chats and videos. The chooser's list is built while
 * drawing (main thread), so it must stay well under 100 ms; the Movies library is built in the
 * background whenever new videos are indexed. The times go to media-timing.txt.
 */
class MediaTabsTimingTest {
    private fun timed(block: () -> Unit): Long {
        block()
        val t0 = System.nanoTime()
        block()
        return (System.nanoTime() - t0) / 1_000_000
    }

    @Test
    fun manyChatsAndFilms() {
        val chats = (1..3_000L).map { id ->
            ChatInfo(id, "Sample chat $id", if (id % 3 == 0L) ChatKind.CHANNEL else ChatKind.GROUP, 0, null, null, if (id % 10 == 0L) 0 else id * 7, false, 0, if (id % 10 == 0L) id else 0)
        }
        val counts = chats.filter { it.id % 2 == 0L }.associate { it.id to KindCount((it.id % 500).toInt(), 1) }
        val hidden = (1..3_000L step 50).toSet()
        var picks = 0
        val chooser = timed { picks = kindPicks(chats, 1L, counts, hidden) { "Sample chat $it" }.size }

        val words = listOf("orbit city", "harbor lights", "the quiet valley", "monsoon letters", "paper kites", "night bus", "salt and pepper", "signal fire")
        val qualities = listOf("1080p", "720p", "2160p", "480p")
        val rows = (1..20_000L).map { i ->
            val name = words[(i % words.size).toInt()] + " " + (i % 997)
            val text = when (i % 4L) {
                0L -> "$name ${1990 + i % 35} ${qualities[(i % 4).toInt()]} web-dl.mkv"
                1L -> "vid_2023${i}_1200.mp4 $name (${1990 + i % 35})\njoin @samplechannel"
                2L -> "$name s0${i % 5 + 1}e${i % 20 + 1} 720p.mkv"
                else -> "@samplechannel - $name ${qualities[(i % 3).toInt()]}.mp4"
            }
            FilmRow(-1000 - i % 40, i, 1_700_000_000 + i.toInt(), (i % 4 + 1) shl 30, if (i % 4 == 2L) 2_700 else 7_200, text)
        }
        var films = 0
        val library = timed { films = FilmLibrary.build(rows).first.size }
        runCatching {
            File("build/outputs/roborazzi").mkdirs()
            File("build/outputs/roborazzi/media-timing.txt").writeText(
                "Chooser for Music or Video songs, 3,000 chats: $chooser ms. Movies library from 20,000 long videos: $library ms ($films films).\n",
            )
        }
        assertTrue(picks > 2_900)
        assertTrue(films > 1_000)
        assertTrue("chooser took $chooser ms", chooser < 100)
        assertTrue("library took $library ms", library < 3_000)
    }
}
