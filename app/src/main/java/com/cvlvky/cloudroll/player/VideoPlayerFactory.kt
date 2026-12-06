package com.cvlvky.cloudroll.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.Kind
import com.cvlvky.cloudroll.tg.TdDataSource
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.tg.guessMime
import com.cvlvky.cloudroll.tg.tdFileUri

/** The container type for the player, from Telegram's MIME type or the file name. */
fun videoMime(m: TgMedia): String? {
    val t = if (m.mime.isBlank() || m.mime == "application/octet-stream") guessMime(m.fileName) else m.mime
    return t.takeIf { it.startsWith("video/") || it.startsWith("audio/") }
}

/** The address the player reads: the Telegram file itself, streamed while it downloads. */
fun videoUri(m: TgMedia): Uri = tdFileUri(m.file.id, videoMime(m))

/** Builds a MediaItem for a Telegram video, with any subtitle file already chosen for it. */
@OptIn(UnstableApi::class)
fun videoItem(m: TgMedia, subtitles: List<MediaItem.SubtitleConfiguration>): MediaItem {
    val meta = androidx.media3.common.MediaMetadata.Builder()
        .setTitle(m.displayName)
        .setArtist(com.cvlvky.cloudroll.tg.Tg.chatTitle(m.chatId))
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .build()
    return MediaItem.Builder()
        .setUri(videoUri(m))
        .setMediaMetadata(meta)
        .setSubtitleConfigurations(subtitles)
        .build()
}

/**
 * One place that decides how the video player is built.
 *
 * The tuning here is deliberate and matches how CloudRoll streams: TDLib keeps a window of the file
 * on the phone, so a large player-side buffer only duplicates it and pulls data far ahead of what is
 * being watched. Everything else (audio focus, headphones, decoder fallback, subtitle offset) is
 * applied here so a video opened from anywhere behaves the same.
 */
@OptIn(UnstableApi::class)
object VideoPlayerFactory {

    class Built(val player: ExoPlayer, val selector: DefaultTrackSelector)

    fun build(ctx: Context): Built {
        val renderers = DefaultRenderersFactory(ctx)
            // A phone that cannot decode one profile still gets a second decoder before failing.
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val selector = DefaultTrackSelector(ctx).apply {
            setParameters(
                buildUponParameters()
                    .setPreferredAudioLanguage(Prefs.audioLang.value.ifBlank { null })
                    .setPreferredTextLanguage(Prefs.textLang.value.ifBlank { null })
                    .setSelectUndeterminedTextLanguage(true)
                    .setForceHighestSupportedBitrate(false)
                    .setExceedRendererCapabilitiesIfNecessary(false),
            )
        }

        val loadControl = DefaultLoadControl.Builder()
            // 15 s minimum, 30 s ahead, 1 s to start, 2 s after a rebuffer. Never a 50 s read-ahead.
            .setBufferDurationsMs(15_000, 30_000, 1_000, 2_000)
            .setBackBuffer(0, false)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val sources = DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, TdDataSource.Factory()))
            .setSubtitleParserFactory(OffsetSubtitleParserFactory { Prefs.subDelayMs.value.toLong() })
            // A dropped connection should be retried by the player before the viewer sees an error.
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(3))

        val player = ExoPlayer.Builder(ctx, renderers)
            .setMediaSourceFactory(sources)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .setSeekParameters(SeekParameters.CLOSEST_SYNC)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        return Built(player, selector)
    }

    /** The repeat behaviour a file wants: GIFs loop, everything else stops at the end. */
    fun repeatModeFor(m: TgMedia): Int = if (m.kind == Kind.GIF) androidx.media3.common.Player.REPEAT_MODE_ONE else androidx.media3.common.Player.REPEAT_MODE_OFF
}
