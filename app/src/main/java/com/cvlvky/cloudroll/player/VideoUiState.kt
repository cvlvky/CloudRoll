package com.cvlvky.cloudroll.player

import androidx.compose.runtime.Immutable

/**
 * How the picture sits in the screen. The names match what people look for in a video player;
 * each one maps to a real resize mode of the surface underneath, none of them is decorative.
 */
enum class Aspect(val label: String, val detail: String) {
    FIT("Fit", "The whole picture, with black bars"),
    FILL("Fill", "Stretched to every edge"),
    ZOOM("Crop", "Fills the screen, edges cropped"),
    WIDE("16:9", "Forced widescreen"),
    ;

    companion object {
        fun of(index: Int): Aspect = entries.getOrElse(index) { FIT }
    }
}

/** One audio or subtitle track offered by the file. */
@Immutable
data class TrackChoice(
    val id: String,
    val label: String,
    val detail: String = "",
    val selected: Boolean = false,
    val supported: Boolean = true,
)

/** Everything the player controls draw. Produced by [VideoPlayback], read by Compose only. */
@Immutable
data class VideoUiState(
    val title: String = "",
    val chat: String = "",
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0L,
    /** 0 when the file has not said how long it is yet. */
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val speed: Float = 1f,
    val aspect: Aspect = Aspect.FIT,
    val locked: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val hasPrev: Boolean = false,
    val hasNext: Boolean = false,
    val audioTracks: List<TrackChoice> = emptyList(),
    val textTracks: List<TrackChoice> = emptyList(),
    /** The external subtitle file in use, when one was picked from the chat. */
    val externalSubtitle: String? = null,
    val error: String? = null,
    val canRetry: Boolean = false,
    /** True while the file is being re-opened after a failure. */
    val recovering: Boolean = false,
) {
    val hasDuration: Boolean get() = durationMs > 0
    val remainingMs: Long get() = (durationMs - positionMs).coerceAtLeast(0L)
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedProgress: Float
        get() = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val hasTextTracks: Boolean get() = textTracks.isNotEmpty()
    val hasAudioChoices: Boolean get() = audioTracks.size > 1
    val subtitleOn: Boolean get() = textTracks.any { it.selected }
}

/**
 * The arithmetic behind the seek gestures, kept free of Android so it can be tested on the JVM.
 * A full-width horizontal drag covers [windowMs]; the sensitivity setting scales that window.
 */
object SeekMath {
    /** How much of the film a drag across the whole screen covers. */
    fun windowMs(durationMs: Long, sensitivity: Int): Long {
        val base = if (durationMs in 1..120_000L) durationMs else 90_000L
        val scale = when (sensitivity) {
            0 -> 1.6f
            2 -> 0.55f
            else -> 1f
        }
        val window = (base * scale).toLong().coerceAtLeast(10_000L)
        return if (durationMs > 0) window.coerceAtMost(durationMs) else window
    }

    /** Where a drag of [dxPx] from [startMs] lands, clamped to the film. */
    fun fromDrag(startMs: Long, dxPx: Float, widthPx: Int, windowMs: Long, durationMs: Long): Long {
        if (widthPx <= 0) return startMs
        val delta = (dxPx / widthPx) * windowMs
        return clamp(startMs + delta.toLong(), durationMs)
    }

    /** One double-tap step forward or back. */
    fun stepped(startMs: Long, forward: Boolean, stepMs: Long, durationMs: Long): Long =
        clamp(if (forward) startMs + stepMs else startMs - stepMs, durationMs)

    fun clamp(ms: Long, durationMs: Long): Long {
        val low = ms.coerceAtLeast(0L)
        return if (durationMs > 0) low.coerceAtMost(durationMs) else low
    }
}
