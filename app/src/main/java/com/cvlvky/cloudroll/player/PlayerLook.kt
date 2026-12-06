package com.cvlvky.cloudroll.player

/**
 * The numbers behind the player's subtitles and gestures, kept free of Android so they can be
 * tested. VideoPage turns these into CaptionStyleCompat values and swipe factors.
 */
object PlayerLook {

    /** How much bigger or smaller subtitle text is, for the four sizes in Settings. */
    fun subtitleScale(size: Int): Float = when (size) {
        0 -> 0.8f
        2 -> 1.3f
        3 -> 1.6f
        else -> 1f
    }

    /** The box behind subtitle text, from an opacity in per cent. Zero is fully transparent. */
    fun subtitleBackground(opacityPercent: Int): Int {
        val alpha = (opacityPercent.coerceIn(0, 100) * 255 + 50) / 100
        return alpha shl 24
    }

    /**
     * How high the subtitles sit, as the fraction of the picture left clear underneath.
     * 0.08 is where Media3 puts them by itself.
     */
    fun subtitleBottom(position: Int): Float = when (position) {
        0 -> 0.02f
        2 -> 0.22f
        else -> 0.08f
    }

    /** How far one swipe moves brightness, volume or the seek bar: 0 slow, 1 normal, 2 fast. */
    fun gestureGain(sensitivity: Int): Float = when (sensitivity) {
        0 -> 0.55f
        2 -> 1.8f
        else -> 1f
    }

    /** A subtitle delay people need is small, so a slip of the finger cannot send it far. */
    fun clampDelay(ms: Int): Int = ms.coerceIn(-30_000, 30_000)

    /** "-1.5 s", "+0.5 s", "in step". */
    fun delayLabel(ms: Int): String = when {
        ms == 0 -> "in step"
        ms > 0 -> "+${tenths(ms)} s"
        else -> "\u2212${tenths(ms)} s"
    }

    private fun tenths(ms: Int): String {
        val whole = Math.abs(ms) / 1000
        val tenth = Math.abs(ms) % 1000 / 100
        return if (tenth == 0) "$whole" else "$whole.$tenth"
    }
}
