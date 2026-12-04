package com.cvlvky.cloudroll.movies

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Movies library from made-up long videos (names in lower case, as the index keeps them). */
class FilmLibraryTest {
    private val gb = 1L shl 30
    private val mb = 1L shl 20

    private val rows = listOf(
        FilmRow(-1001, 1, 100, 2 * gb, 8_000, "orbit.city.2023.1080p.web-dl.mkv"),
        FilmRow(-1002, 2, 200, 900 * mb, 7_900, "orbit city (2023) 720p.mp4"),
        FilmRow(-1003, 3, 300, 1_400 * mb, 0, "orbit city 1080p hevc.mkv"),
        FilmRow(-1004, 4, 50, 700 * mb, 6_000, "harbor lights 2019 720p.mkv"),
        FilmRow(-1004, 5, 400, 1_100 * mb, 6_500, "harbor lights 2024 1080p.mkv"),
        FilmRow(-1005, 6, 150, 40 * mb, 300, "short.clip.mp4"),
        FilmRow(-1006, 7, 500, 350 * mb, 2_700, "river.town.s01e02.720p.mkv"),
        FilmRow(-1006, 8, 600, 380 * mb, 2_600, "river town s01e03 1080p.mp4"),
        FilmRow(-1006, 9, 700, 90 * mb, 600, "river town s01e04.mkv"),
    )

    @Test
    fun filmsAreGroupedByTitleAndYear() {
        val (films, shows) = FilmLibrary.build(rows)
        assertEquals(listOf("Harbor Lights" to 2024, "Orbit City" to 2023, "Harbor Lights" to 2019), films.map { it.title to it.year })
        val orbit = films.first { it.title == "Orbit City" }
        // The copy without a year joins the year the others have; best quality, then biggest, first.
        assertEquals(listOf(1L, 3L, 2L), orbit.copies.map { it.msgId })
        assertEquals("1080p", orbit.quality)
        assertEquals(300, orbit.latest)
        assertEquals("orbit city|2023", orbit.key)
        assertEquals(1, shows.size)
        assertEquals("River Town", shows[0].title)
        // A ten-minute part is too short for an episode.
        assertEquals(listOf(8L, 7L), shows[0].episodes.map { it.msgId })
        assertEquals(1, shows[0].seasons)
        assertEquals(1 to 3, shows[0].episodes.first().let { it.season to it.episode })
    }

    @Test
    fun lengthDecidesWhatIsAFilm() {
        assertTrue(FilmLibrary.filmLength(40 * 60, 0))
        assertTrue(!FilmLibrary.filmLength(39 * 60, 5 * gb))
        assertTrue(FilmLibrary.filmLength(0, 300 * mb))
        assertTrue(!FilmLibrary.filmLength(0, 200 * mb))
    }

    @Test
    fun sortingSearchAndTmdb() {
        val (films, _) = FilmLibrary.build(rows)
        assertEquals(listOf(2024, 2023, 2019), FilmLibrary.sort(films, FilmSort.YEAR).map { it.year })
        assertEquals(listOf("Harbor Lights", "Harbor Lights", "Orbit City"), FilmLibrary.sort(films, FilmSort.TITLE).map { it.title })
        assertEquals(listOf("Orbit City"), FilmLibrary.search(films, "ORBIT").map { it.title })
        assertEquals(2, FilmLibrary.search(films, "harbor").size)
        assertEquals(3, FilmLibrary.search(films, "  ").size)
        val orbit = films.first { it.title == "Orbit City" }
        val matched = FilmLibrary.withMatch(orbit, 77, "Orbit City: Rise", 2023, "/poster.jpg")
        assertEquals(77, matched.tmdbId)
        assertEquals("Orbit City: Rise", matched.title)
        assertEquals("/poster.jpg", matched.poster)
        assertNull(FilmLibrary.withMatch(orbit, 77, "", 0, "").poster)
        assertEquals("Orbit City", FilmLibrary.withMatch(orbit, 77, "", 0, "").title)
        // Two spellings TMDB says are one film become one, with every copy.
        val other = orbit.copy(key = "orbit city part|2023", copies = listOf(orbit.copies[2].copy(msgId = 99)), tmdbId = 77, latest = 999)
        val merged = FilmLibrary.mergeSame(listOf(matched, other, films[0]))
        assertEquals(2, merged.size)
        assertEquals(4, merged.first { it.tmdbId == 77 }.copies.size)
        assertEquals(999, merged.first { it.tmdbId == 77 }.latest)
    }

    @Test
    fun phoneFileNamesAreSkipped() {
        assertEquals("orbit city 2023", FilmLibrary.cleanText("vid_20231012_123456.mp4 orbit city 2023"))
        assertEquals("z", FilmLibrary.cleanText("whatsapp video 2023-10-12 at 10.10.10.mp4 z"))
        assertEquals("y", FilmLibrary.cleanText("videoplayback.mp4 y"))
        // A film can be called "2018", and a real name stays as it is.
        assertEquals("2018.mkv", FilmLibrary.cleanText("2018.mkv"))
        assertEquals("orbit.city.2023.1080p.mkv", FilmLibrary.cleanText("orbit.city.2023.1080p.mkv"))
        val (films, _) = FilmLibrary.build(
            listOf(
                FilmRow(-1, 1, 10, gb, 7_000, "vid_20231012_123456.mp4 harbor lights (2019) 720p\njoin @samplechannel"),
                FilmRow(-1, 2, 20, gb, 5_000, "1.mp4"),
            ),
        )
        assertEquals(listOf("Harbor Lights" to 2019), films.map { it.title to it.year })
    }

    @Test
    fun eachEpisodeOnceInItsBestCopy() {
        val show = FilmLibrary.build(
            listOf(
                FilmRow(-1, 1, 100, 350 * mb, 2_700, "river town s01e01 720p.mkv"),
                FilmRow(-1, 2, 200, 900 * mb, 2_700, "river.town.s01e01.1080p.mkv"),
                // The same episode in another chat (another language) stays.
                FilmRow(-2, 6, 150, 400 * mb, 2_700, "river town s01e01 telugu 720p.mkv"),
                FilmRow(-1, 3, 300, 360 * mb, 2_700, "river town s01e02 720p.mkv"),
                // No episode number: each file stays.
                FilmRow(-1, 4, 400, 370 * mb, 2_700, "river town season 2 720p.mkv"),
                FilmRow(-1, 5, 500, 380 * mb, 2_700, "river town season 2 part b 720p.mkv"),
            ),
        ).second.single()
        assertEquals(listOf(5L, 4L, 3L, 2L, 6L), show.episodes.map { it.msgId })
        assertEquals(500, show.latest)
        assertEquals(2, show.seasons)
    }

    @Test
    fun titlesGetCapitals() {
        assertEquals("The Dark Knight", FilmLibrary.titleCase("the dark knight"))
        assertEquals("Rocky II", FilmLibrary.titleCase("rocky ii"))
        assertEquals("Leo", FilmLibrary.titleCase("leo"))
    }
}
