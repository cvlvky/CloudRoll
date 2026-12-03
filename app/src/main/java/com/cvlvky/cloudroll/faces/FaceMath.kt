package com.cvlvky.cloudroll.faces

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The arithmetic behind People, kept apart from Android so it can be tested: comparing faces,
 * keeping a running average per person, and where to cut a face out of a photo.
 *
 * A face is a list of 192 numbers (MobileFaceNet). Two faces of one person point the same way;
 * how alike they are is the cosine of the angle between them, from -1 to 1.
 */
object FaceMath {
    const val DIM = 192

    /** A face joins the most alike person when at least this alike to them. */
    const val JOIN = 0.60f

    /** Two people found apart become one when at least this alike. */
    const val MERGE = 0.72f

    /** Faces smaller than this many pixels across are too blurry to tell apart. */
    const val MIN_FACE_PX = 56

    /** Faces turned further than this (degrees) are skipped. */
    const val MAX_TURN = 40f

    fun normalize(v: FloatArray): FloatArray {
        var n = 0.0
        for (x in v) n += (x * x).toDouble()
        val len = sqrt(n).toFloat().takeIf { it > 1e-10f } ?: return v.copyOf()
        return FloatArray(v.size) { v[it] / len }
    }

    fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in 0 until minOf(a.size, b.size)) s += a[i] * b[i]
        return s
    }

    /** How alike two faces are (cosine), whatever their lengths. */
    fun similarity(a: FloatArray, b: FloatArray): Float = dot(normalize(a), normalize(b))

    /** Adds a (normalized) face to a person's running sum, in place. */
    fun add(sum: FloatArray, v: FloatArray) {
        for (i in sum.indices) sum[i] += v[i]
    }

    /** Takes a face out of a person's running sum, in place. */
    fun subtract(sum: FloatArray, v: FloatArray) {
        for (i in sum.indices) sum[i] -= v[i]
    }

    /** The person (index into [centres]) most like [v], and how alike; -1 when there is none. */
    fun nearest(v: FloatArray, centres: List<FloatArray>): Pair<Int, Float> {
        var best = -1
        var bestSim = -2f
        for ((i, c) in centres.withIndex()) {
            val s = dot(v, c)
            if (s > bestSim) {
                bestSim = s
                best = i
            }
        }
        return best to bestSim
    }

    /** Which person a new face belongs to: the index of the most alike when alike enough, else -1 (someone new). */
    fun assign(v: FloatArray, centres: List<FloatArray>, join: Float = JOIN): Int {
        val (i, s) = nearest(v, centres)
        return if (i >= 0 && s >= join) i else -1
    }

    /** The tilt of the line between the eyes, in degrees (0 when level). */
    fun rollDegrees(leftX: Float, leftY: Float, rightX: Float, rightY: Float): Float {
        // The eye on the left of the picture is the person's right eye; either order gives the same line.
        val (ax, ay, bx, by) = if (leftX <= rightX) listOf(leftX, leftY, rightX, rightY) else listOf(rightX, rightY, leftX, leftY)
        return Math.toDegrees(atan2((by - ay).toDouble(), (bx - ax).toDouble())).toFloat()
    }

    /** True when a face is big and frontal enough to compare. */
    fun usable(widthPx: Int, heightPx: Int, yaw: Float, pitch: Float): Boolean =
        minOf(widthPx, heightPx) >= MIN_FACE_PX && abs(yaw) <= MAX_TURN && abs(pitch) <= MAX_TURN

    /** How good a face is for a person's picture: bigger and more frontal is better. */
    fun quality(sizePx: Int, yaw: Float, pitch: Float): Float {
        val frontal = (1f - (abs(yaw) + abs(pitch)) / (2 * 90f)).coerceIn(0f, 1f)
        return minOf(sizePx, 400) / 400f * 0.6f + frontal * 0.4f
    }

    /** The side of the square cut around a face box, a little larger than the box. */
    fun cropSide(boxWidth: Float, boxHeight: Float, margin: Float = 1.15f): Float = max(boxWidth, boxHeight) * margin

    fun toBytes(v: FloatArray): ByteArray {
        val b = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        v.forEach { b.putFloat(it) }
        return b.array()
    }

    fun fromBytes(bytes: ByteArray): FloatArray {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { b.getFloat() }
    }

    /**
     * Which people to join, most alike first: each pair at least [threshold] alike, never two people
     * you named, never a [locked] one, and each person in one join at most per pass. The second of
     * each pair goes into the first; a named person is always the one kept. With [only], just pairs
     * where at least one of them is in it (the people who changed since the last pass).
     */
    fun mergePairs(
        people: List<Pair<Long, FloatArray>>,
        named: Set<Long>,
        locked: Set<Long> = emptySet(),
        threshold: Float = MERGE,
        only: Set<Long>? = null,
    ): List<Pair<Long, Long>> {
        val centres = people.filter { it.first !in locked }.map { it.first to normalize(it.second) }
        val candidates = ArrayList<Triple<Long, Long, Float>>()
        for (i in centres.indices) {
            for (j in i + 1 until centres.size) {
                val (a, va) = centres[i]
                val (b, vb) = centres[j]
                if (only != null && a !in only && b !in only) continue
                if (a in named && b in named) continue
                val s = dot(va, vb)
                if (s >= threshold) candidates += Triple(a, b, s)
            }
        }
        val used = HashSet<Long>()
        val out = ArrayList<Pair<Long, Long>>()
        for ((a, b, _) in candidates.sortedByDescending { it.third }) {
            if (a in used || b in used) continue
            used += a
            used += b
            out += if (b in named) b to a else a to b
        }
        return out
    }
}
