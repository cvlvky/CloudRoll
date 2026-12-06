package com.cvlvky.cloudroll.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.TdDataSource

/**
 * How CloudRoll's players are made, the same way for videos and music:
 * - the phone's own decoders first, then Media3's FFmpeg decoder for sound the phone can't play
 *   (AC-3, E-AC-3, DTS, TrueHD in many films), when CI could build it;
 * - another decoder is tried when the first one fails to start;
 * - films start in the sound and subtitle languages chosen in Settings.
 */
@OptIn(UnstableApi::class)
object Players {

    /** True when the FFmpeg sound decoder is in this build and loads on this phone. */
    fun ffmpegReady(): Boolean = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)

    fun renderers(ctx: Context): DefaultRenderersFactory =
        DefaultRenderersFactory(ctx)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

    /** A player for one video in the viewer. */
    fun video(ctx: Context): ExoPlayer {
        val p = ExoPlayer.Builder(ctx, renderers(ctx))
            // Subtitles are shifted as Media3 parses them, which covers the film's own tracks and
            // a subtitle file picked from a chat alike. The delay is read per parse, so a change
            // in the player reaches the next parse without rebuilding the player.
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, TdDataSource.Factory()))
                    .setSubtitleParserFactory(OffsetSubtitleParserFactory { Prefs.subDelay.value.toLong() }),
            )
            .setSeekBackIncrementMs(Prefs.seekStep.value * 1000L)
            .setSeekForwardIncrementMs(Prefs.seekStep.value * 1000L)
            .build()
        p.trackSelectionParameters = languages(p.trackSelectionParameters)
        return p
    }

    /** The chosen sound and subtitle languages, on top of [base]. */
    fun languages(base: TrackSelectionParameters): TrackSelectionParameters {
        val b = base.buildUpon()
        val audio = Prefs.audioLang.value
        if (audio.isNotBlank()) b.setPreferredAudioLanguages(audio)
        val sub = Prefs.subLang.value
        if (sub.isNotBlank()) {
            b.setPreferredTextLanguages(sub)
            b.setIgnoredTextSelectionFlags(0)
        } else {
            // Only subtitles the file marks as forced or default come on by themselves.
            b.setIgnoredTextSelectionFlags(C.SELECTION_FLAG_AUTOSELECT)
        }
        return b.build()
    }
}
