package com.cvlvky.cloudroll.player

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.cvlvky.cloudroll.MainActivity
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TdDataSource
import com.cvlvky.cloudroll.tg.tdFileUri
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Plays Telegram music and voice messages in the background, with lock-screen controls. A video's
 * sound plays here too when "keep playing in the background" is on (the picture is left out).
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var audioSession = 0

    override fun onCreate() {
        super.onCreate()
        Tg.init(applicationContext)
        val player = ExoPlayer.Builder(this, Players.renderers(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, TdDataSource.Factory())))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // Only sound here: a video handed over for background listening is not decoded as pictures.
        player.trackSelectionParameters = Players.languages(player.trackSelectionParameters)
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .build()
        // A fixed sound session: the equalizer and the phone's own sound effects (Dolby and others) attach to it.
        audioSession = getSystemService(AudioManager::class.java)?.generateAudioSessionId() ?: 0
        if (audioSession > 0) {
            player.audioSessionId = audioSession
            AudioFx.attach(audioSession)
            sendBroadcast(
                Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                    .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSession)
                    .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
                    .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC),
            )
        }
        scope.launch { Prefs.skipSilence.flow.collect { player.skipSilenceEnabled = it } }
        scope.launch { Prefs.replayGain.flow.collect { Music.refreshVolume() } }
        scope.launch {
            combine(Prefs.eqOn.flow, Prefs.eqBands.flow, Prefs.eqPreset.flow, Prefs.bassBoost.flow, Prefs.loudness.flow) { _, _, _, _, _ -> }
                .collect { AudioFx.apply() }
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(open)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> =
                    Futures.immediateFuture(mediaItems.map { withUri(it) }.toMutableList())
            })
            .build()
    }

    /** The media id is "chatId:messageId:fileId"; the file id becomes the address the player reads. */
    private fun withUri(item: MediaItem): MediaItem {
        val fileId = item.mediaId.substringAfterLast(':').toIntOrNull() ?: return item
        val mime = item.mediaMetadata.extras?.getString("mime")?.takeIf { it.startsWith("audio/") || it.startsWith("video/") }
        return item.buildUpon().setUri(tdFileUri(fileId, mime)).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (audioSession > 0) {
            sendBroadcast(
                Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
                    .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSession)
                    .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName),
            )
        }
        AudioFx.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
