package com.cvlvky.cloudroll.faces

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** People's arithmetic with made-up face numbers (no real faces). */
class FaceMathTest {
    private fun vec(vararg head: Float): FloatArray = FloatArray(FaceMath.DIM).also { head.copyInto(it) }

    @Test
    fun comparingFaces() {
        val a = vec(3f, 4f)
        val n = FaceMath.normalize(a)
        assertEquals(1f, sqrt(FaceMath.dot(n, n)), 1e-5f)
        assertEquals(0.6f, n[0], 1e-5f)
        assertEquals(1f, FaceMath.similarity(vec(1f, 1f), vec(5f, 5f)), 1e-5f)
        assertEquals(0f, FaceMath.similarity(vec(1f, 0f), vec(0f, 1f)), 1e-5f)
        // All zeros stays all zeros instead of dividing by nothing.
        assertEquals(0f, FaceMath.normalize(vec()).sum(), 0f)
    }

    @Test
    fun aFaceJoinsTheMostAlikePersonOnlyWhenAlikeEnough() {
        val people = listOf(FaceMath.normalize(vec(1f, 0f)), FaceMath.normalize(vec(0f, 1f)))
        assertEquals(0, FaceMath.assign(FaceMath.normalize(vec(0.95f, 0.3f)), people))
        assertEquals(1, FaceMath.assign(FaceMath.normalize(vec(0.2f, 0.98f)), people))
        // Far from both people: someone new.
        assertEquals(-1, FaceMath.assign(FaceMath.normalize(vec(0.5f, 0.5f, 1f)), people))
        assertEquals(-1, FaceMath.assign(vec(1f), emptyList()))
        assertEquals(-1 to -2f, FaceMath.nearest(vec(1f), emptyList()))
    }

    @Test
    fun runningSums() {
        val sum = vec()
        FaceMath.add(sum, vec(1f, 2f))
        FaceMath.add(sum, vec(3f, 4f))
        assertArrayEquals(floatArrayOf(4f, 6f), sum.copyOf(2), 0f)
        FaceMath.subtract(sum, vec(1f, 2f))
        assertArrayEquals(floatArrayOf(3f, 4f), sum.copyOf(2), 0f)
        val back = FaceMath.fromBytes(FaceMath.toBytes(sum))
        assertArrayEquals(sum, back, 0f)
    }

    @Test
    fun levellingAndChoosingFaces() {
        assertEquals(0f, FaceMath.rollDegrees(10f, 20f, 50f, 20f), 1e-4f)
        assertEquals(45f, FaceMath.rollDegrees(10f, 10f, 20f, 20f), 1e-4f)
        // The eyes can come in either order.
        assertEquals(45f, FaceMath.rollDegrees(20f, 20f, 10f, 10f), 1e-4f)
        assertTrue(FaceMath.usable(80, 90, 10f, -5f))
        assertFalse(FaceMath.usable(40, 90, 0f, 0f))
        assertFalse(FaceMath.usable(120, 120, 55f, 0f))
        assertTrue(FaceMath.quality(300, 0f, 0f) > FaceMath.quality(100, 0f, 0f))
        assertTrue(FaceMath.quality(200, 0f, 0f) > FaceMath.quality(200, 35f, 0f))
        assertEquals(115f, FaceMath.cropSide(100f, 80f), 1e-4f)
    }

    @Test
    fun peopleFoundApartAreJoinedCarefully() {
        val people = listOf(
            1L to vec(1f, 0.01f),
            2L to vec(1f, 0.02f),
            3L to vec(1f, 0.03f),
            4L to vec(0f, 1f),
            5L to vec(0.01f, 1f),
        )
        // Most alike first, each person once per pass; 4 and 5 are both named, so they stay apart.
        val pairs = FaceMath.mergePairs(people, named = setOf(4L, 5L))
        assertEquals(1, pairs.size)
        assertTrue(pairs[0] == (2L to 3L) || pairs[0] == (1L to 2L))
        // A named person keeps the name: they are the one kept.
        assertEquals(listOf(5L to 1L), FaceMath.mergePairs(listOf(1L to vec(0.01f, 1f), 5L to vec(0f, 1f)), named = setOf(5L)))
        // "Not this person" groups are never joined by themselves.
        assertTrue(FaceMath.mergePairs(listOf(1L to vec(1f), 2L to vec(1f)), named = emptySet(), locked = setOf(2L)).isEmpty())
        // Only pairs with someone who changed since the last pass are looked at.
        val alike = listOf(1L to vec(1f), 2L to vec(1f), 3L to vec(0f, 1f), 4L to vec(0f, 1f))
        assertEquals(listOf(3L to 4L), FaceMath.mergePairs(alike, named = emptySet(), only = setOf(4L)))
        assertTrue(FaceMath.mergePairs(alike, named = emptySet(), only = emptySet()).isEmpty())
    }
}
