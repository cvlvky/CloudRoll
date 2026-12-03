package com.cvlvky.cloudroll.faces

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** faces.db against real SQLite, with made-up faces (plain number lists, no real people). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class FaceDbTest {
    private val box = floatArrayOf(0.1f, 0.1f, 0.4f, 0.5f)

    private fun vec(vararg head: Float): FloatArray = FaceMath.normalize(FloatArray(FaceMath.DIM).also { head.copyInto(it) })

    private fun face(person: Long, quality: Float, vararg head: Float) = FaceDb.NewFace(box, quality, vec(*head), person)

    private var a = 0L
    private var b = 0L

    @Before
    fun setUp() {
        FaceDb.reopen(ApplicationProvider.getApplicationContext())
        FaceDb.clearAll()
        a = FaceDb.newPerson(vec(1f), 1)
        b = FaceDb.newPerson(vec(0f, 1f), 1)
        // a is in photos 1, 2 and 5; b in 1 and 3; nobody in 4.
        FaceDb.savePhoto(-1001, 1, 100, listOf(face(a, 0.9f, 1f), face(b, 0.3f, 0f, 1f)))
        FaceDb.savePhoto(-1001, 2, 200, listOf(face(a, 0.5f, 1f, 0.1f)))
        FaceDb.savePhoto(-1002, 3, 300, listOf(face(b, 0.4f, 0.1f, 1f)))
        FaceDb.savePhoto(-1002, 4, 400, emptyList())
        FaceDb.savePhoto(-1003, 5, 500, listOf(face(a, 0.6f, 1f, 0.05f)))
        FaceDb.saveSum(a, vec(3f, 0.15f), 3)
        FaceDb.saveSum(b, vec(0.1f, 2f), 2)
    }

    @Test
    fun photosLookedAtAreRemembered() {
        assertEquals(5, FaceDb.scannedCount())
        assertEquals(5, FaceDb.faceCount())
        assertEquals(setOf(-1001L to 1L, -1002L to 4L), FaceDb.scannedOf(listOf(-1001L to 1L, -1002L to 4L, -1003L to 9L)))
        assertTrue(FaceDb.scannedOf(emptyList()).isEmpty())
        // Looking at a photo again replaces nothing it already had.
        FaceDb.savePhoto(-1002, 4, 400, emptyList())
        assertEquals(5, FaceDb.scannedCount())
    }

    @Test
    fun peopleWithMostPhotosFirstAndNamedOnTop() {
        assertEquals(listOf(a to 3, b to 2), FaceDb.people().map { it.id to it.photos })
        FaceDb.rename(b, "  Friend B  ")
        assertEquals(listOf(b, a), FaceDb.people().map { it.id })
        assertEquals("Friend B", FaceDb.person(b)?.name)
        FaceDb.setHidden(a, true)
        assertEquals(listOf(b), FaceDb.people().filterNot { it.hidden }.map { it.id })
        assertEquals(2, FaceDb.people(includeHidden = true).size)
        assertEquals(listOf(5L, 2L, 1L), FaceDb.photosOf(a).map { it.second })
        // Someone in a single photo is not listed until they are in two.
        val c = FaceDb.newPerson(vec(0f, 0f, 1f), 1)
        FaceDb.savePhoto(-1004, 6, 600, listOf(face(c, 0.5f, 0f, 0f, 1f)))
        assertEquals(2, FaceDb.people().size)
        assertEquals(1, FaceDb.person(c)?.photos)
        val sums = FaceDb.sums().associateBy { it.id }
        assertEquals(3, sums.getValue(a).count)
        assertTrue(sums.getValue(b).named)
    }

    @Test
    fun joiningTwoPeopleKeepsTheBetterPicture() {
        val faceA = FaceDb.facesOf(a).maxBy { it.quality }.id
        val faceB = FaceDb.facesOf(b).maxBy { it.quality }.id
        FaceDb.setCover(a, faceA, 0.9f)
        FaceDb.setCover(b, faceB, 0.4f)
        FaceDb.merge(into = b, from = a)
        val people = FaceDb.people(minPhotos = 1)
        assertEquals(listOf(b), people.map { it.id })
        // Photos 1, 2, 3 and 5: photo 1 once, though both faces in it are now b's.
        assertEquals(4, people[0].photos)
        assertEquals(faceA, people[0].cover)
        assertEquals(5, FaceDb.sums().single().count)
        assertNull(FaceDb.person(a))
        FaceDb.merge(into = b, from = b)
        assertEquals(1, FaceDb.people(minPhotos = 1).size)
    }

    @Test
    fun notThisPersonMovesThePhotoOut() {
        val inPhoto1 = FaceDb.facesOf(a).first { it.msgId == 1L }
        val inPhoto5 = FaceDb.facesOf(a).first { it.msgId == 5L }
        FaceDb.markCrop(inPhoto1.id)
        FaceDb.markCrop(inPhoto5.id)
        FaceDb.setCover(a, inPhoto1.id, inPhoto1.quality)
        assertEquals(2, FaceDb.cropCount(a))

        val fresh = FaceDb.removeFromPhoto(a, -1001, 1)
        assertNotEquals(0L, fresh)
        assertEquals(listOf(5L, 2L), FaceDb.photosOf(a).map { it.second })
        assertEquals(listOf(1L), FaceDb.photosOf(fresh).map { it.second })
        // Each side keeps a picture of its own face, and the new one takes no faces by itself.
        assertEquals(inPhoto5.id, FaceDb.person(a)?.cover)
        assertEquals(inPhoto1.id, FaceDb.person(fresh)?.cover)
        val sums = FaceDb.sums().associateBy { it.id }
        assertEquals(2, sums.getValue(a).count)
        assertTrue(sums.getValue(fresh).locked)
        // Nothing of a's in photo 3: nothing moves.
        assertEquals(0L, FaceDb.removeFromPhoto(a, -1002, 3))
    }

    @Test
    fun settingsAndClearing() {
        FaceDb.setMeta("owner", "42")
        assertEquals("42", FaceDb.meta("owner"))
        FaceDb.setMeta("owner", null)
        assertNull(FaceDb.meta("owner"))
        FaceDb.clearAll()
        assertTrue(FaceDb.people(minPhotos = 1).isEmpty())
        assertEquals(0, FaceDb.scannedCount())
        assertEquals(0, FaceDb.faceCount())
        assertTrue(FaceDb.sums().isEmpty())
    }
}
