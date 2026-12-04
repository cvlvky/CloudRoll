package com.cvlvky.cloudroll.photos

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Words read in photos, searched, with made-up text. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class TextDbTest {
    @Before
    fun setUp() {
        TextDb.reopen(ApplicationProvider.getApplicationContext())
        TextDb.clear()
        TextDb.save(1, 1, 100, PhotoWords("SAMPLE CAFE\nReceipt No. 42\nTotal 18.50", listOf("Food", "Table")))
        TextDb.save(1, 2, 200, PhotoWords("Site office - Block B", listOf("Building")))
        TextDb.save(2, 3, 300, PhotoWords("", listOf("Car", "Vehicle")))
        TextDb.save(2, 4, 400, null)
    }

    @Test
    fun findsWordsInsideText() {
        assertEquals(listOf("1:1"), TextDb.search("receipt"))
        assertEquals(listOf("1:1"), TextDb.search("sample cafe"))
        assertEquals(listOf("1:2"), TextDb.search("block b"))
    }

    @Test
    fun findsThingsByTheStartOfAWord() {
        assertEquals(listOf("2:3"), TextDb.search("car"))
        assertEquals(listOf("2:3"), TextDb.search("veh"))
        assertEquals(listOf("1:2"), TextDb.search("building"))
    }

    @Test
    fun everyWordMustMatchAndNewestComesFirst() {
        assertTrue(TextDb.search("receipt building").isEmpty())
        TextDb.save(3, 5, 500, PhotoWords("another receipt", emptyList()))
        assertEquals(listOf("3:5", "1:1"), TextDb.search("receipt"))
    }

    @Test
    fun remembersWhatWasRead() {
        assertEquals(setOf(1L to 1L, 2L to 4L), TextDb.scannedOf(listOf(1L to 1L, 2L to 4L, 9L to 9L)))
        assertEquals(4, TextDb.count())
        assertEquals(3, TextDb.withWords())
        TextDb.removeMessages(1, longArrayOf(1, 2))
        assertEquals(2, TextDb.count())
    }

    @Test
    fun oddCharactersAreSafe() {
        assertTrue(TextDb.search("100%").isEmpty())
        assertTrue(TextDb.search("a").isEmpty())
    }
}
