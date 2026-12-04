package com.cvlvky.cloudroll.player

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import com.cvlvky.cloudroll.data.Prefs

/**
 * The music player's sound settings: an equalizer with the phone's presets, bass boost and extra
 * loudness. They are Android's own audio effects, fixed to the music player's sound, so they never
 * change other apps.
 */
object AudioFx {
    private const val TAG = "AudioFx"

    /** What the phone's equalizer offers. */
    data class Layout(
        val bands: Int,
        /** Centre of each band, in Hz. */
        val centres: List<Int>,
        val minLevel: Int,
        val maxLevel: Int,
        val presets: List<String>,
    )

    @Volatile
    var session = 0
        private set
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var loud: LoudnessEnhancer? = null
    private var layout: Layout? = null

    /** The music player got its sound session: effects follow it. */
    @Synchronized
    fun attach(sessionId: Int) {
        if (sessionId == session && eq != null) return
        release()
        session = sessionId
        apply()
    }

    /** Applies the saved settings (also when they change in the Equalizer screen). */
    @Synchronized
    fun apply() {
        val s = session
        if (s == 0) return
        val on = Prefs.eqOn.value
        try {
            val e = eq ?: Equalizer(0, s).also { eq = it }
            if (layout == null) layout = layoutOf(e)
            if (on) {
                val preset = Prefs.eqPreset.value
                if (preset in 0 until e.numberOfPresets) {
                    e.usePreset(preset.toShort())
                } else {
                    val levels = levelsOf(Prefs.eqBands.value, e.numberOfBands.toInt())
                    val range = e.bandLevelRange
                    levels.forEachIndexed { i, mb -> e.setBandLevel(i.toShort(), mb.coerceIn(range[0].toInt(), range[1].toInt()).toShort()) }
                }
            }
            e.enabled = on
        } catch (t: Throwable) {
            Log.w(TAG, "Equalizer not available", t)
        }
        try {
            val strength = Prefs.bassBoost.value.coerceIn(0, 1000)
            val b = bass ?: BassBoost(0, s).also { bass = it }
            if (b.strengthSupported) b.setStrength(strength.toShort())
            b.enabled = on && strength > 0
        } catch (t: Throwable) {
            Log.w(TAG, "Bass boost not available", t)
        }
        try {
            val gain = Prefs.loudness.value.coerceIn(0, 1500)
            val l = loud ?: LoudnessEnhancer(s).also { loud = it }
            l.setTargetGain(gain)
            l.enabled = on && gain > 0
        } catch (t: Throwable) {
            Log.w(TAG, "Loudness not available", t)
        }
    }

    @Synchronized
    fun release() {
        runCatching { eq?.release() }
        runCatching { bass?.release() }
        runCatching { loud?.release() }
        eq = null
        bass = null
        loud = null
        session = 0
    }

    /** The equalizer's bands and presets, read from the phone even before music plays. */
    @Synchronized
    fun layout(ctx: Context): Layout? {
        layout?.let { return it }
        eq?.let { e -> return runCatching { layoutOf(e) }.getOrNull()?.also { layout = it } }
        // No music yet: ask a short-lived equalizer on a fresh session what the phone offers.
        return try {
            val id = ctx.getSystemService(AudioManager::class.java)?.generateAudioSessionId() ?: return null
            val temp = Equalizer(0, id)
            try {
                layoutOf(temp).also { layout = it }
            } finally {
                temp.release()
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** A preset's levels, to show its curve. */
    @Synchronized
    fun presetLevels(preset: Int): List<Int>? {
        val e = eq ?: return null
        return try {
            val keep = (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()).toInt() }
            e.usePreset(preset.toShort())
            val levels = (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()).toInt() }
            // Back to what was set, until the choice is saved.
            keep.forEachIndexed { i, mb -> e.setBandLevel(i.toShort(), mb.toShort()) }
            levels
        } catch (t: Throwable) {
            null
        }
    }

    private fun layoutOf(e: Equalizer): Layout {
        val n = e.numberOfBands.toInt()
        val range = e.bandLevelRange
        return Layout(
            bands = n,
            centres = (0 until n).map { e.getCenterFreq(it.toShort()) / 1000 },
            minLevel = range[0].toInt(),
            maxLevel = range[1].toInt(),
            presets = (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) },
        )
    }

    /** "300,0,-200" as levels for [bands] bands (missing ones are flat). */
    fun levelsOf(saved: String, bands: Int): List<Int> {
        val parts = saved.split(',').mapNotNull { it.trim().toIntOrNull() }
        return List(bands) { parts.getOrElse(it) { 0 } }
    }

    fun saveLevels(levels: List<Int>) {
        Prefs.eqBands.value = levels.joinToString(",")
        Prefs.eqPreset.value = -1
        apply()
    }
}
