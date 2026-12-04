package com.cvlvky.cloudroll.music

/** One line of lyrics and when it starts. [atMs] is 0 for lyrics that carry no timings. */
data class LyricLine(val atMs: Long, val text: String)

/**
 * The words of a song, as the player shows them: timed lines from an LRC file (so the line being
 * sung can be lit up and scrolled to), or plain lines when the source has no timings.
 *
 * The format is the one the open-source players Gramophone and Auxio read: LRC stamps like
 * "[01:23.45] words", several stamps on one line for a repeated chorus, an "[offset:-500]" line that
 * shifts everything, and "<01:23.45>" word timings inside a line, which are dropped.
 */
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {

    val isEmpty: Boolean get() = lines.isEmpty()

    /**
     * The line to light up at [ms]: the last one that has started by then, or -1 before the first
     * line or when the lyrics have no timings.
     */
    fun lineAt(ms: Long): Int {
        if (!synced || lines.isEmpty()) return -1
        var low = 0
        var high = lines.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) / 2
            if (lines[mid].atMs <= ms) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    companion object {
        /** "[01:23.45]", "[1:23]" and "[01:23:45]" (some files use hundredths with a colon). */
        private val stamp = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

        /** The "[offset:-500]" line, in milliseconds. */
        private val offset = Regex("""^\[offset:\s*([+-]?\d+)]$""", RegexOption.IGNORE_CASE)

        /** Word timings inside a line, as enhanced LRC adds them. */
        private val wordStamp = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

        /** The names of the ID3 and LRC tags that describe the file rather than sing anything. */
        private val metaTag = Regex("""^\[(ar|ti|al|by|au|re|ve|length|tool|encoding|offset|kana):.*]$""", RegexOption.IGNORE_CASE)

        /**
         * Reads LRC or plain lyrics. Null when there is nothing worth showing: empty text, or only
         * the file's own tags.
         */
        fun parse(raw: String): Lyrics? {
            val text = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
            if (text.isEmpty()) return null
            var shift = 0L
            val timed = ArrayList<LyricLine>()
            val plain = ArrayList<LyricLine>()
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                val shiftTag = offset.matchEntire(line)
                if (shiftTag != null) {
                    shift = shiftTag.groupValues[1].toLongOrNull() ?: 0L
                    continue
                }
                if (metaTag.matches(line)) continue
                val stamps = stamp.findAll(line).toList()
                if (stamps.isEmpty()) {
                    plain += LyricLine(0L, wordStamp.replace(line, "").trim())
                    continue
                }
                val body = wordStamp.replace(line.substring(stamps.last().range.last + 1), "").trim()
                // A stamp with no words is a gap, not a line to show.
                if (body.isEmpty()) continue
                for (s in stamps) {
                    val minutes = s.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = s.groupValues[2].toLongOrNull() ?: 0L
                    val fraction = when (s.groupValues[3].length) {
                        0 -> 0L
                        1 -> s.groupValues[3].toLongOrNull()?.times(100) ?: 0L
                        2 -> s.groupValues[3].toLongOrNull()?.times(10) ?: 0L
                        else -> s.groupValues[3].take(3).toLongOrNull() ?: 0L
                    }
                    timed += LyricLine(minutes * 60_000 + seconds * 1_000 + fraction - shift, body)
                }
            }
            return when {
                timed.isNotEmpty() -> Lyrics(timed.map { it.copy(atMs = it.atMs.coerceAtLeast(0L)) }.sortedBy { it.atMs }, true)
                plain.isNotEmpty() -> Lyrics(plain, false)
                else -> null
            }
        }
    }
}
