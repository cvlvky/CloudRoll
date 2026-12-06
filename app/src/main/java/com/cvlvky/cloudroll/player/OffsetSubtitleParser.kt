package com.cvlvky.cloudroll.player

import androidx.annotation.OptIn
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.common.Format

/**
 * Shifts every subtitle cue by the delay the viewer chose, without touching the video.
 *
 * Media3 parses subtitles into timed groups before they reach the renderer, so the offset is applied
 * here, once, for both embedded tracks and subtitle files picked from a chat. A positive delay makes
 * the text appear later, which is what "the subtitles are ahead of the voices" needs.
 */
@OptIn(UnstableApi::class)
class OffsetSubtitleParser(
    private val delegate: SubtitleParser,
    private val delayMs: () -> Long,
) : SubtitleParser {

    override fun getCueReplacementBehavior(): Int = delegate.cueReplacementBehavior

    override fun reset() = delegate.reset()

    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>,
    ) {
        val shiftUs = delayMs() * 1000L
        if (shiftUs == 0L) {
            delegate.parse(data, offset, length, outputOptions, output)
            return
        }
        // Ask for the cues that are still needed once shifted, so a positive delay does not lose them.
        val start = (outputOptions.startTimeUs - shiftUs).coerceAtLeast(0L)
        val options = SubtitleParser.OutputOptions.cuesAfterThenRemainingCuesBefore(start)
        delegate.parse(data, offset, length, options) { cues ->
            val moved = (cues.startTimeUs + shiftUs).coerceAtLeast(0L)
            output.accept(CuesWithTiming(cues.cues, moved, cues.durationUs))
        }
    }
}

/** Hands out [OffsetSubtitleParser]s for every subtitle format Media3 knows, with the current delay. */
@OptIn(UnstableApi::class)
class OffsetSubtitleParserFactory(private val delayMs: () -> Long) : SubtitleParser.Factory {
    private val delegate = DefaultSubtitleParserFactory()

    override fun supportsFormat(format: Format): Boolean = delegate.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int = delegate.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser = OffsetSubtitleParser(delegate.create(format), delayMs)
}
