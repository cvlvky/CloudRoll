package com.cvlvky.cloudroll.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import androidx.media3.exoplayer.ExoPlayer
import com.cvlvky.cloudroll.data.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** The sound settings, as the listener left them. */
data class FxState(
    val enabled: Boolean = false,
    /** A preset built into the phone's audio effects, or -1 when the bands are hand-set. */
    val presetIndex: Int = -1,
    val bands: List<Int> = emptyList(),
    /** 0 to 1000, the range Android's BassBoost uses. */
    val bass: Int = 0,
    /** Target gain in millibels for the loudness enhancer. */
    val loudness: Int = 0,
)

/** What this phone's audio effects can actually do, discovered when the player starts. */
data class FxSupport(
    val equalizer: Boolean = false,
    val bassBoost: Boolean = false,
    val loudness: Boolean = false,
    val bands: Int = 0,
    val bandFrequencies: List<Int> = emptyList(),
    val minLevel: Int = -1500,
    val maxLevel: Int = 1500,
    val presets: List<String> = emptyList(),
    /** Why the effects are unavailable, when they are. */
    val reason: String? = null,
)

/**
 * The equalizer, bass boost and loudness enhancer, attached to the session the music player uses.
 *
 * Every call into Android's audio effects is wrapped: a phone without the effect, a session that is
 * already owned by another app, or a vendor build that throws on an unusual band all end in
 * "that control is not available", never in a crash. Settings live in [Prefs] so they survive a
 * restart, and the same object is shared by the service (which owns the effects) and the UI.
 */
object AudioFx {
    private var player: ExoPlayer? = null
    private var sessionId: Int = 0
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var loudness: LoudnessEnhancer? = null

    private val _state = MutableStateFlow(load())
    val state: StateFlow<FxState> = _state

    private val _support = MutableStateFlow(FxSupport())
    val support: StateFlow<FxSupport> = _support

    private val _customPresets = MutableStateFlow(loadCustomPresets())
    val customPresets: StateFlow<Map<String, FxState>> = _customPresets

    // ---- Attaching to the player ----

    /** Called by the playback service once it has a player. */
    fun attach(exo: ExoPlayer) {
        player = exo
        create(exo.audioSessionId)
    }

    /** Called when the audio session becomes known or changes. */
    fun onSessionId(id: Int) {
        if (id <= 0 || id == sessionId) return
        sessionId = id
        create(id)
    }

    fun detach() {
        release()
        player = null
        sessionId = 0
        _support.value = FxSupport()
    }

    private fun create(id: Int) {
        if (id <= 0) {
            _support.value = FxSupport(reason = "The audio session is not ready yet.")
            return
        }
        release()

        var equalizerOk = false
        var bassOk = false
        var loudnessOk = false
        var bands = 0
        var freqs = emptyList<Int>()
        var min = -1500
        var max = 1500
        var presets = emptyList<String>()
        var reason: String? = null

        runCatching {
            val e = Equalizer(0, id)
            eq = e
            e.enabled = false
            equalizerOk = true
            bands = e.numberOfBands.toInt()
            freqs = (0 until bands).mapNotNull { i ->
                runCatching { (e.getCenterFreq(i.toShort()) / 1000) }.getOrNull()
            }
            runCatching { e.bandLevelRange }.getOrNull()?.let { range ->
                min = range[0].toInt()
                max = range[1].toInt()
            }
            presets = (0 until e.numberOfPresets.toInt()).mapNotNull { i ->
                runCatching { e.getPresetName(i.toShort()) }.getOrNull()
            }
        }.onFailure { reason = it.message ?: "The equalizer is not available on this phone." }

        runCatching {
            val b = BassBoost(0, id)
            bass = b
            b.enabled = false
            bassOk = true
        }.onFailure { if (reason == null) reason = "Bass boost is not available on this phone." }

        runCatching {
            val l = LoudnessEnhancer(id)
            loudness = l
            l.enabled = false
            loudnessOk = true
        }.onFailure { if (reason == null) reason = "Loudness control is not available on this phone." }

        _support.value = FxSupport(
            equalizer = equalizerOk,
            bassBoost = bassOk,
            loudness = loudnessOk,
            bands = bands,
            bandFrequencies = freqs,
            minLevel = min,
            maxLevel = max,
            presets = presets,
            reason = reason,
        )

        // A saved state may predate this phone: fit it to the bands that exist here.
        val current = _state.value
        if (equalizerOk && current.bands.size != bands) {
            _state.value = current.copy(bands = fitBands(current.bands, bands), presetIndex = if (current.presetIndex < presets.size) current.presetIndex else -1)
        }
        apply()
    }

    private fun fitBands(saved: List<Int>, count: Int): List<Int> = when {
        saved.isEmpty() -> List(count) { 0 }
        saved.size == count -> saved
        saved.size > count -> saved.take(count)
        else -> saved + List(count - saved.size) { 0 }
    }

    // ---- Changes ----

    fun toggle() = set(_state.value.copy(enabled = !_state.value.enabled))

    fun usePreset(index: Int) {
        val s = _state.value
        val next = s.copy(enabled = true, presetIndex = index)
        // Mirror the preset's band levels into the state so leaving the preset keeps the shape.
        val levels = eq?.let { e -> (0 until _support.value.bands).map { i ->
            runCatching { e.getBandLevel(i.toShort()).toInt() }.getOrDefault(0)
        } } ?: s.bands
        set(next.copy(bands = levels.ifEmpty { s.bands }))
    }

    fun setBand(index: Int, millibels: Int) {
        val s = _state.value
        if (index !in s.bands.indices) return
        val bands = s.bands.toMutableList()
        bands[index] = millibels.coerceIn(_support.value.minLevel, _support.value.maxLevel)
        set(s.copy(bands = bands, presetIndex = -1, enabled = true))
    }

    fun setBass(value: Int) = set(_state.value.copy(bass = value.coerceIn(0, 1000), enabled = true))

    fun setLoudness(value: Int) = set(_state.value.copy(loudness = value.coerceIn(0, 1200), enabled = true))

    fun reset() = set(FxState(enabled = false, bands = List(_support.value.bands) { 0 }))

    private fun set(next: FxState) {
        _state.value = next
        save(next)
        apply()
    }

    private fun apply() {
        val s = _state.value
        eq?.let { e ->
            runCatching {
                e.enabled = s.enabled && _support.value.equalizer
                if (s.enabled) {
                    if (s.presetIndex >= 0 && s.presetIndex < _support.value.presets.size) {
                        e.usePreset(s.presetIndex.toShort())
                    } else {
                        s.bands.forEachIndexed { i, mb ->
                            if (i < e.numberOfBands) e.setBandLevel(i.toShort(), mb.coerceIn(_support.value.minLevel, _support.value.maxLevel).toShort())
                        }
                    }
                }
            }
        }
        bass?.let { b ->
            runCatching {
                b.enabled = s.enabled && _support.value.bassBoost && s.bass > 0
                if (b.enabled) b.setStrength(s.bass.toShort())
            }
        }
        loudness?.let { l ->
            runCatching {
                l.enabled = s.enabled && _support.value.loudness && s.loudness > 0
                if (l.enabled) l.setTargetGain(s.loudness)
            }
        }
    }

    // ---- Custom presets ----

    fun savePreset(name: String) {
        val clean = name.trim().ifBlank { "My preset" }.take(40)
        val map = _customPresets.value.toMutableMap()
        map[clean] = _state.value.copy(enabled = true, presetIndex = -1)
        _customPresets.value = map
        saveCustomPresets(map)
    }

    fun applyCustom(name: String) {
        _customPresets.value[name]?.let { set(it.copy(presetIndex = -1)) }
    }

    fun deleteCustom(name: String) {
        val map = _customPresets.value.toMutableMap()
        map.remove(name)
        _customPresets.value = map
        saveCustomPresets(map)
    }

    // ---- Storage ----

    private fun release() {
        runCatching { eq?.release() }
        runCatching { bass?.release() }
        runCatching { loudness?.release() }
        eq = null
        bass = null
        loudness = null
    }

    private fun save(s: FxState) {
        val json = JSONObject().apply {
            put("enabled", s.enabled)
            put("preset", s.presetIndex)
            put("bands", JSONArray(s.bands))
            put("bass", s.bass)
            put("loudness", s.loudness)
        }
        Prefs.fxState.value = json.toString()
    }

    private fun load(): FxState = runCatching {
        val raw = Prefs.fxState.value
        if (raw.isBlank()) return FxState()
        val o = JSONObject(raw)
        val arr = o.optJSONArray("bands") ?: JSONArray()
        FxState(
            enabled = o.optBoolean("enabled", false),
            presetIndex = o.optInt("preset", -1),
            bands = (0 until arr.length()).map { arr.optInt(it, 0) },
            bass = o.optInt("bass", 0),
            loudness = o.optInt("loudness", 0),
        )
    }.getOrDefault(FxState())

    private fun saveCustomPresets(map: Map<String, FxState>) {
        val o = JSONObject()
        map.forEach { (name, s) ->
            o.put(
                name,
                JSONObject().apply {
                    put("bands", JSONArray(s.bands))
                    put("bass", s.bass)
                    put("loudness", s.loudness)
                },
            )
        }
        Prefs.fxPresets.value = o.toString()
    }

    private fun loadCustomPresets(): Map<String, FxState> = runCatching {
        val raw = Prefs.fxPresets.value
        if (raw.isBlank()) return emptyMap()
        val o = JSONObject(raw)
        val out = LinkedHashMap<String, FxState>()
        o.keys().forEach { name ->
            val p = o.optJSONObject(name) ?: return@forEach
            val arr = p.optJSONArray("bands") ?: JSONArray()
            out[name] = FxState(
                enabled = true,
                presetIndex = -1,
                bands = (0 until arr.length()).map { arr.optInt(it, 0) },
                bass = p.optInt("bass", 0),
                loudness = p.optInt("loudness", 0),
            )
        }
        out
    }.getOrDefault(emptyMap())
}
